package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.firebase.FirestoreClientProvider
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.firebase.unwrapFirestoreException
import com.example.data.model.AdminUser
import com.example.data.model.AppConfig
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.Customer
import com.example.data.model.CustomerImportRow
import com.example.data.model.CustomerRequest
import com.example.data.model.ImportReport
import com.example.data.model.MeterReading
import com.example.data.model.Payment
import com.example.data.model.SnapshotData
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.WriteResultStatus
import com.example.data.offline.OfflineSyncStore
import com.example.domain.TariffCalculator
import com.example.util.ExcelUtils
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class ResolvedSessionAccess(
  val role: UserRole,
  val adminProfile: AdminUser? = null,
  val isDeactivatedAdmin: Boolean = false,
  val isDeactivatedCustomer: Boolean = false,
  val isPendingCustomerApproval: Boolean = false,
  val isRejectedCustomerRequest: Boolean = false,
  val rejectionReason: String = "",
  val hasLinkedCustomerAccount: Boolean = false
)

class PamsimasRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth,
  private val offlineSyncStore: OfflineSyncStore? = null
) {
  constructor(context: Context) : this(
    db = FirestoreClientProvider.getDatabase(context),
    auth = Firebase.auth,
    offlineSyncStore = OfflineSyncStore(context)
  )

  private fun requireUserId(): String =
    auth.currentUser?.uid ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")

  private fun sanitizeDocIdSegment(raw: String): String {
    return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
      .trim('_')
      .ifBlank { "id" }
      .take(40)
  }

  private suspend fun <T> executeWrite(
    operationType: OperationType,
    path: String,
    allowOfflineQueue: Boolean,
    taskProvider: () -> Task<T>
  ): WriteResultStatus {
    return try {
      val task = taskProvider()
      if (allowOfflineQueue) {
        val completed = withTimeoutOrNull(OFFLINE_WRITE_WAIT_MS) {
          task.await()
          true
        }
        if (completed == true) WriteResultStatus.SYNCED_ONLINE else WriteResultStatus.QUEUED_OFFLINE
      } else {
        task.await()
        WriteResultStatus.SYNCED_ONLINE
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, operationType, path)
      throw e
    }
  }

  // --- ROLE & USER PROFILE RESOLUTION ---

  suspend fun resolveCurrentUserAccess(): ResolvedSessionAccess {
    val user = auth.currentUser ?: return ResolvedSessionAccess(UserRole.PELANGGAN)
    val directEmail = (user.email ?: user.providerData.firstNotNullOfOrNull { it.email })
      ?.lowercase()?.trim()

    val needsTokenCheck = directEmail.isNullOrBlank() ||
      (!user.isEmailVerified && user.providerData.none { it.providerId == "google.com" })

    val tokenResult = if (needsTokenCheck || directEmail in BOOTSTRAP_ADMIN_EMAILS) {
      try {
        withTimeoutOrNull(2500L) { user.getIdToken(false).await() }
      } catch (e: Exception) {
        Log.w("AdminAuth", "Failed to read ID token claims: ${e.message}")
        null
      }
    } else null

    val resolvedEmail = directEmail
      ?: (tokenResult?.claims?.get("email") as? String)?.lowercase()?.trim()
    val isVerified = user.isEmailVerified ||
      user.providerData.any { it.providerId == "google.com" } ||
      tokenResult?.claims?.get("email_verified") == true

    if (isVerified && resolvedEmail != null && resolvedEmail in BOOTSTRAP_ADMIN_EMAILS) {
      val bootstrapProfile = ensureBootstrapSuperAdminDocument(user.uid, resolvedEmail, user.displayName)
      syncUserProfileBestEffort(
        uid = user.uid,
        email = resolvedEmail,
        nama = bootstrapProfile.nama,
        role = "admin_super",
        username = bootstrapProfile.username
      )
      return ResolvedSessionAccess(UserRole.ADMIN_SUPER, bootstrapProfile)
    }

    return try {
      val docRef = db.collection("admins").document(user.uid)
      val snap = withTimeoutOrNull(2500L) { docRef.get().await() }
        ?: try {
          docRef.get(Source.CACHE).await()
        } catch (_: Exception) {
          null
        }
      if (snap != null && snap.exists()) {
        val adminObj = snap.toObject(AdminUser::class.java)
          ?: AdminUser(uid = user.uid, email = resolvedEmail ?: "", nama = user.displayName ?: "Admin")
        if (!adminObj.aktif) {
          return ResolvedSessionAccess(UserRole.PELANGGAN, adminObj, isDeactivatedAdmin = true)
        }
        val role = if (adminObj.isSuper) UserRole.ADMIN_SUPER else UserRole.ADMIN
        syncUserProfileBestEffort(
          uid = user.uid,
          email = resolvedEmail ?: adminObj.email,
          nama = adminObj.nama,
          role = role.key,
          username = adminObj.username,
          aktifOverride = true
        )
        ResolvedSessionAccess(role, adminObj)
      } else {
        // Check users/{uid} active status first
        val userRef = db.collection("users").document(user.uid)
        val userSnap = withTimeoutOrNull(2000L) { userRef.get().await() }
          ?: try { userRef.get(Source.CACHE).await() } catch (_: Exception) { null }
        if (userSnap != null && userSnap.exists() && userSnap.getBoolean("aktif") == false) {
          return ResolvedSessionAccess(UserRole.PELANGGAN, isDeactivatedCustomer = true)
        }

        // Check linked customers by ownerUid or verified Google email
        val matchedCustomers = mutableListOf<Customer>()
        try {
          val byUidSnap = withTimeoutOrNull(2500L) {
            db.collection("customers").whereEqualTo("ownerUid", user.uid).get().await()
          } ?: try {
            db.collection("customers").whereEqualTo("ownerUid", user.uid).get(Source.CACHE).await()
          } catch (_: Exception) {
            null
          }
          if (byUidSnap != null) {
            matchedCustomers.addAll(byUidSnap.toObjects(Customer::class.java))
          }
          if (matchedCustomers.isEmpty() && isVerified && !resolvedEmail.isNullOrBlank()) {
            val byEmailSnap = withTimeoutOrNull(2500L) {
              db.collection("customers").whereEqualTo("emailPelanggan", resolvedEmail).get().await()
            } ?: try {
              db.collection("customers").whereEqualTo("emailPelanggan", resolvedEmail).get(Source.CACHE).await()
            } catch (_: Exception) {
              null
            }
            if (byEmailSnap != null) {
              matchedCustomers.addAll(byEmailSnap.toObjects(Customer::class.java))
            }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w("AdminAuth", "Customer link check warning for ${user.uid}: ${e.message}")
        }

        val activeCustomer = matchedCustomers.firstOrNull { it.aktif }
        if (matchedCustomers.isNotEmpty() && activeCustomer == null) {
          return ResolvedSessionAccess(UserRole.PELANGGAN, isDeactivatedCustomer = true)
        }

        if (activeCustomer != null) {
          syncUserProfileBestEffort(
            uid = user.uid,
            email = resolvedEmail ?: activeCustomer.emailPelanggan,
            nama = activeCustomer.nama.ifBlank { user.displayName ?: "Pelanggan" },
            role = "customer",
            username = activeCustomer.username.ifBlank { activeCustomer.noMeter.lowercase() },
            customerId = activeCustomer.id,
            noPelanggan = activeCustomer.noMeter,
            aktifOverride = true
          )
          return ResolvedSessionAccess(UserRole.PELANGGAN, hasLinkedCustomerAccount = true)
        }

        syncUserProfileBestEffort(
          uid = user.uid,
          email = resolvedEmail ?: "",
          nama = user.displayName ?: "Pelanggan",
          role = "customer"
        )

        // Not yet linked to a customer -> check customer_requests/{uid}
        val reqSnap = withTimeoutOrNull(2500L) {
          db.collection("customer_requests").document(user.uid).get().await()
        } ?: try {
          db.collection("customer_requests").document(user.uid).get(Source.CACHE).await()
        } catch (_: Exception) {
          null
        }
        val reqStatus = reqSnap?.getString("status") ?: ""
        when (reqStatus) {
          "menunggu" -> ResolvedSessionAccess(UserRole.PELANGGAN, isPendingCustomerApproval = true)
          "ditolak" -> ResolvedSessionAccess(
            role = UserRole.PELANGGAN,
            isRejectedCustomerRequest = true,
            rejectionReason = reqSnap?.getString("catatanAdmin") ?: "Data tidak sesuai"
          )
          else -> ResolvedSessionAccess(UserRole.PELANGGAN, hasLinkedCustomerAccount = false)
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e("AdminAuth", "Error resolving access for ${user.uid}", e)
      ResolvedSessionAccess(UserRole.PELANGGAN)
    }
  }

  fun observeMyActiveAccountStatus(
    uid: String,
    isAdmin: Boolean,
    isBootstrapSuperAdmin: Boolean
  ): Flow<Boolean> = flow {
    if (isBootstrapSuperAdmin) {
      emit(true)
      return@flow
    }
    if (isAdmin) {
      emitAll(
        db.collection("admins").document(uid)
          .snapshots()
          .map { snap -> !snap.exists() || snap.getBoolean("aktif") != false }
          .catch { emit(true) }
      )
    } else {
      val userStatusFlow = db.collection("users").document(uid)
        .snapshots()
        .map { snap -> !snap.exists() || snap.getBoolean("aktif") != false }
        .catch { emit(true) }

      val customerStatusFlow = db.collection("customers")
        .whereEqualTo("ownerUid", uid)
        .snapshots()
        .map { snap ->
          val list = snap.documents
          if (list.isEmpty()) true else list.any { it.getBoolean("aktif") != false }
        }
        .catch { emit(true) }

      emitAll(
        combine(userStatusFlow, customerStatusFlow) { userActive, custActive ->
          userActive && custActive
        }
      )
    }
  }

  suspend fun isCurrentUserAdmin(): Boolean {
    return resolveCurrentUserAccess().let { it.role == UserRole.ADMIN_SUPER || it.role == UserRole.ADMIN }
  }

  private suspend fun ensureBootstrapSuperAdminDocument(
    uid: String,
    email: String,
    displayName: String?
  ): AdminUser {
    val cleanName = displayName?.trim()?.takeIf { it.length >= 2 } ?: "Hendika WP"
    val defaultUsername = if (email.equals(BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)) "admin" else {
      email.substringBefore("@").lowercase().replace(Regex("[^a-z0-9._-]"), "").ifBlank { "superadmin" }
    }
    val fullProfile = AdminUser(
      id = uid,
      uid = uid,
      username = defaultUsername,
      email = email,
      nama = cleanName,
      role = "admin_super",
      aktif = true,
      izinKelolaPelanggan = true,
      izinEditPelanggan = true,
      izinHapusPelanggan = true,
      izinCatatMeter = true,
      izinBuatTagihan = true,
      izinInputPembayaran = true,
      izinLaporan = true,
      izinKeuangan = true
    )
    if (uid.isBlank() || !uid.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) return fullProfile
    val docRef = db.collection("admins").document(uid)
    try {
      val existing = withTimeoutOrNull(2000L) { docRef.get().await() }
      val createdTs = existing?.get("createdAt") ?: FieldValue.serverTimestamp()
      val existingRole = existing?.getString("role")
      if (existing == null || !existing.exists() || (existingRole != "admin_super" && existingRole != "super_admin")) {
        val payload = mapOf(
          "uid" to uid,
          "username" to (existing?.getString("username")?.takeIf { it.isNotBlank() } ?: defaultUsername),
          "email" to email,
          "nama" to cleanName,
          "noHp" to (existing?.getString("noHp") ?: ""),
          "alamat" to (existing?.getString("alamat") ?: ""),
          "role" to "admin_super",
          "aktif" to true,
          "izinKelolaPelanggan" to true,
          "izinEditPelanggan" to true,
          "izinHapusPelanggan" to true,
          "izinCatatMeter" to true,
          "izinBuatTagihan" to true,
          "izinInputPembayaran" to true,
          "izinLaporan" to true,
          "izinKeuangan" to true,
          "createdAt" to createdTs,
          "updatedAt" to FieldValue.serverTimestamp()
        )
        withTimeoutOrNull(2000L) { docRef.set(payload).await() }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Bootstrap Super Admin retains offline portal access
    }
    return fullProfile
  }

  private suspend fun syncUserProfileBestEffort(
    uid: String,
    email: String,
    nama: String,
    role: String,
    username: String = "",
    customerId: String? = null,
    noPelanggan: String? = null,
    aktifOverride: Boolean? = null
  ) {
    if (uid.isBlank() || !uid.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) return
    val ref = db.collection("users").document(uid)
    try {
      val existing = withTimeoutOrNull(1500L) { ref.get().await() }
      if (existing == null || !existing.exists()) {
        val payload = mapOf(
          "uid" to uid,
          "username" to normalizeUsername(username),
          "email" to email.lowercase(),
          "nama" to nama.ifBlank { "Pengguna" }.take(80),
          "role" to role,
          "customerId" to (customerId ?: ""),
          "noPelanggan" to (noPelanggan ?: ""),
          "aktif" to (aktifOverride ?: true),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        withTimeoutOrNull(1500L) { ref.set(payload).await() }
      } else {
        val updates = mutableMapOf<String, Any>(
          "email" to email.lowercase(),
          "nama" to nama.ifBlank { existing.getString("nama") ?: "Pengguna" }.take(80),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        val cleanUser = normalizeUsername(username)
        if (cleanUser.isNotBlank()) updates["username"] = cleanUser
        if (customerId != null) updates["customerId"] = customerId
        if (noPelanggan != null) updates["noPelanggan"] = noPelanggan
        if (aktifOverride != null) updates["aktif"] = aktifOverride
        withTimeoutOrNull(1500L) { ref.update(updates).await() }
      }
    } catch (_: Exception) {
      // Best-effort profile sync
    }
  }

  fun observeAllUserProfiles(): Flow<List<UserProfile>> = flow {
    requireUserId()
    val path = "users"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedBy { it.nama.lowercase() }
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          emit(emptyList())
        }
    )
  }

  fun normalizeUsername(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), "").take(40)

  private suspend fun assertUsernameUnique(
    username: String,
    ignoreAdminUid: String? = null,
    ignoreCustomerId: String? = null
  ) {
    val clean = normalizeUsername(username)
    if (clean.isBlank()) return
    require(clean.matches(Regex("^[a-z0-9._\\-]{3,40}$"))) {
      "Username '$clean' harus 3–40 karakter (huruf kecil, angka, titik, garis bawah, atau tanda hubung)."
    }
    try {
      val adminSnap = withTimeoutOrNull(2000L) {
        db.collection("admins").whereEqualTo("username", clean).get().await()
      }
      val adminConflict = adminSnap?.documents?.firstOrNull { it.id != ignoreAdminUid }
      if (adminConflict != null) {
        throw IllegalArgumentException("Username '$clean' sudah dipakai oleh Admin ${adminConflict.getString("nama") ?: adminConflict.id}.")
      }
      val custSnap = withTimeoutOrNull(2000L) {
        db.collection("customers").whereEqualTo("username", clean).get().await()
      }
      val custConflict = custSnap?.documents?.firstOrNull { it.id != ignoreCustomerId }
      if (custConflict != null) {
        throw IllegalArgumentException("Username '$clean' sudah dipakai oleh Pelanggan ${custConflict.getString("noMeter") ?: custConflict.id}.")
      }
    } catch (e: IllegalArgumentException) {
      throw e
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Skip remote duplicate lookup while offline
    }
  }

  private suspend fun assertOneAccountPerCustomer(
    emailPelanggan: String,
    ownerUid: String,
    ignoreCustomerId: String? = null
  ) {
    val cleanEmail = emailPelanggan.trim().lowercase()
    val cleanUid = ownerUid.trim()
    try {
      if (cleanUid.isNotBlank()) {
        val uidSnap = withTimeoutOrNull(2000L) {
          db.collection("customers").whereEqualTo("ownerUid", cleanUid).get().await()
        }
        val conflict = uidSnap?.documents?.firstOrNull { it.id != ignoreCustomerId }
        if (conflict != null) {
          throw IllegalArgumentException(
            "Akun Google tersebut sudah tertaut ke pelanggan ${conflict.getString("noMeter") ?: conflict.id} (${conflict.getString("nama") ?: ""}). 1 akun hanya boleh terhubung ke 1 pelanggan."
          )
        }
      }
      if (cleanEmail.isNotBlank()) {
        val emailSnap = withTimeoutOrNull(2000L) {
          db.collection("customers").whereEqualTo("emailPelanggan", cleanEmail).get().await()
        }
        val conflict = emailSnap?.documents?.firstOrNull { it.id != ignoreCustomerId }
        if (conflict != null) {
          throw IllegalArgumentException(
            "Email $cleanEmail sudah tertaut ke pelanggan ${conflict.getString("noMeter") ?: conflict.id} (${conflict.getString("nama") ?: ""}). 1 akun hanya boleh terhubung ke 1 pelanggan."
          )
        }
      }
    } catch (e: IllegalArgumentException) {
      throw e
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Skip remote lookup while offline
    }
  }

  // --- ADMIN MANAGEMENT (ADMIN SUPER ONLY) ---

  fun observeAdmins(): Flow<List<AdminUser>> = flow {
    requireUserId()
    val path = "admins"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(AdminUser::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedWith(compareByDescending<AdminUser> { it.isSuper }.thenBy { it.nama.lowercase() })
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  suspend fun saveAdminUser(
    uid: String,
    email: String,
    nama: String,
    username: String = "",
    noHp: String = "",
    alamat: String = "",
    role: String = "admin",
    aktif: Boolean = true,
    izinKelolaPelanggan: Boolean = true,
    izinEditPelanggan: Boolean = true,
    izinHapusPelanggan: Boolean = false,
    izinCatatMeter: Boolean = true,
    izinBuatTagihan: Boolean = true,
    izinInputPembayaran: Boolean = true,
    izinLaporan: Boolean = true,
    izinKeuangan: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    val cleanUid = uid.trim()
    require(cleanUid.isNotBlank() && cleanUid.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) {
      "UID Google tidak valid"
    }
    require(role in listOf("admin", "admin_super", "super_admin")) { "Role admin tidak valid" }
    val normalizedRole = if (role == "super_admin") "admin_super" else role
    val cleanUsername = normalizeUsername(username).ifBlank {
      normalizeUsername(email.substringBefore("@"))
    }
    assertUsernameUnique(cleanUsername, ignoreAdminUid = cleanUid)

    val docRef = db.collection("admins").document(cleanUid)
    val existing = withTimeoutOrNull(2000L) { docRef.get().await() }
    val cleanEmail = email.trim().lowercase()
    val cleanNama = nama.trim().take(80)
    val payload = mapOf(
      "uid" to cleanUid,
      "username" to cleanUsername,
      "email" to cleanEmail,
      "nama" to cleanNama,
      "noHp" to noHp.trim().take(25),
      "alamat" to alamat.trim().take(200),
      "role" to normalizedRole,
      "aktif" to aktif,
      "izinKelolaPelanggan" to izinKelolaPelanggan,
      "izinEditPelanggan" to izinEditPelanggan,
      "izinHapusPelanggan" to izinHapusPelanggan,
      "izinCatatMeter" to izinCatatMeter,
      "izinBuatTagihan" to izinBuatTagihan,
      "izinInputPembayaran" to izinInputPembayaran,
      "izinLaporan" to izinLaporan,
      "izinKeuangan" to izinKeuangan,
      "createdAt" to (existing?.get("createdAt") ?: FieldValue.serverTimestamp()),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val status = executeWrite(OperationType.WRITE, docRef.path, allowOfflineQueue = false) {
      docRef.set(payload)
    }
    syncUserProfileBestEffort(
      uid = cleanUid,
      email = cleanEmail,
      nama = cleanNama,
      role = normalizedRole,
      username = cleanUsername,
      aktifOverride = aktif
    )
    return status
  }

  suspend fun addAdmin(uid: String, email: String, nama: String): WriteResultStatus =
    saveAdminUser(uid = uid, email = email, nama = nama, role = "admin")

  suspend fun deleteAdminUser(targetUid: String): WriteResultStatus {
    val myUid = requireUserId()
    require(targetUid != myUid) { "Admin Super tidak boleh menghapus akunnya sendiri." }
    val docRef = db.collection("admins").document(targetUid)
    return executeWrite(OperationType.DELETE, docRef.path, allowOfflineQueue = false) {
      docRef.delete()
    }
  }

  // --- CUSTOMERS & BATCH EXCEL/JSON IMPORT ---

  fun observeAllCustomers(): Flow<SnapshotData<List<Customer>>> = flow {
    requireUserId()
    val path = "customers"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(Customer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              .sortedWith(compareBy({ naturalOrderKey(it.noMeter) }, { it.nama.lowercase() })),
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  private fun naturalOrderKey(code: String): String {
    val match = Regex("^([A-Za-z]*)(\\d+)(.*)$").find(code.trim().uppercase())
    return if (match != null) {
      val prefix = match.groupValues[1]
      val num = match.groupValues[2].padStart(6, '0')
      val suffix = match.groupValues[3]
      "$prefix$num$suffix"
    } else code.trim().uppercase()
  }

  private suspend fun isCurrentEmailVerifiedOrGoogle(): Boolean {
    val user = auth.currentUser ?: return false
    if (user.isEmailVerified || user.providerData.any { it.providerId == "google.com" }) return true
    return try {
      withTimeoutOrNull(2000L) { user.getIdToken(false).await() }?.claims?.get("email_verified") == true
    } catch (_: Exception) {
      false
    }
  }

  private fun resolveCurrentUserEmail(preferredEmail: String?): String? {
    val explicit = preferredEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
    if (explicit != null) return explicit
    val user = auth.currentUser ?: return null
    return (user.email ?: user.providerData.firstNotNullOfOrNull { it.email })
      ?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
  }

  fun observeMyCustomerProfile(uid: String, verifiedEmail: String?): Flow<SnapshotData<Customer?>> = flow {
    requireUserId()
    val byUidFlow = db.collection("customers")
      .whereEqualTo("ownerUid", uid)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        SnapshotData(
          data = snap.toObjects(Customer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE).firstOrNull(),
          isFromCache = snap.metadata.isFromCache,
          hasPendingWrites = snap.metadata.hasPendingWrites()
        )
      }
      .catch { error ->
        handleStreamError(error, OperationType.LIST, "customers?ownerUid=$uid")
        throw error
      }

    val normalizedEmail = resolveCurrentUserEmail(verifiedEmail)
    if (normalizedEmail != null && isCurrentEmailVerifiedOrGoogle()) {
      val byEmailFlow = db.collection("customers")
        .whereEqualTo("emailPelanggan", normalizedEmail)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(Customer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE).firstOrNull(),
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, "customers?emailPelanggan=$normalizedEmail")
          throw error
        }

      emitAll(
        combine(byUidFlow, byEmailFlow) { uidRes, emailRes ->
          SnapshotData(
            data = uidRes.data ?: emailRes.data,
            isFromCache = uidRes.isFromCache || emailRes.isFromCache,
            hasPendingWrites = uidRes.hasPendingWrites || emailRes.hasPendingWrites
          )
        }
      )
    } else {
      emitAll(byUidFlow)
    }
  }

  suspend fun createCustomer(
    nama: String,
    noMeter: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    emailPelanggan: String,
    ownerUid: String = "",
    meterAwal: Long = 0L,
    golongan: String = "rumah_tangga",
    username: String = "",
    allowOfflineQueue: Boolean = false
  ): Pair<String, WriteResultStatus> {
    requireUserId()
    val cleanNoMeter = noMeter.trim().uppercase()
    require(cleanNoMeter.length >= 2) { "Nomor pelanggan wajib minimal 2 karakter" }
    val cleanUsername = normalizeUsername(username).ifBlank { cleanNoMeter.lowercase() }
    val cleanEmail = emailPelanggan.trim().lowercase().take(120)
    val cleanOwnerUid = ownerUid.trim().take(128)
    val docId = sanitizeDocIdSegment(cleanNoMeter)
    val docRef = db.collection("customers").document(docId)
    val existing = withTimeoutOrNull(2000L) { docRef.get().await() }
    require(existing == null || !existing.exists()) {
      "Nomor pelanggan $cleanNoMeter sudah terdaftar. Gunakan menu Buat Akun Pelanggan atau Edit untuk menautkan akun."
    }
    assertUsernameUnique(cleanUsername)
    assertOneAccountPerCustomer(cleanEmail, cleanOwnerUid)

    val cleanNama = nama.trim().take(80)
    val payload = mapOf(
      "nama" to cleanNama,
      "noMeter" to cleanNoMeter.take(30),
      "username" to cleanUsername,
      "alamat" to alamat.trim().take(200),
      "rtRw" to rtRw.trim().ifBlank { ExcelUtils.extractRtRwFromAddress(alamat) }.take(30),
      "golongan" to golongan.ifBlank { "rumah_tangga" },
      "noHp" to noHp.trim().take(25),
      "emailPelanggan" to cleanEmail,
      "ownerUid" to cleanOwnerUid,
      "aktif" to true,
      "meterTerakhir" to meterAwal.coerceAtLeast(0L),
      "createdAt" to FieldValue.serverTimestamp(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val status = executeWrite(OperationType.CREATE, docRef.path, allowOfflineQueue) {
      docRef.set(payload)
    }
    if (cleanOwnerUid.isNotBlank()) {
      syncUserProfileBestEffort(
        uid = cleanOwnerUid,
        email = cleanEmail,
        nama = cleanNama,
        role = "customer",
        username = cleanUsername,
        customerId = docRef.id,
        noPelanggan = cleanNoMeter,
        aktifOverride = true
      )
    }
    return docRef.id to status
  }

  suspend fun linkOrCreateCustomerAccount(
    noMeter: String,
    nama: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    username: String,
    emailPelanggan: String,
    ownerUid: String = "",
    golongan: String = "rumah_tangga",
    existingCustomers: List<Customer> = emptyList(),
    allowOfflineQueue: Boolean = true
  ): Triple<String, WriteResultStatus, Boolean> {
    requireUserId()
    val cleanNoMeter = noMeter.trim().uppercase()
    require(cleanNoMeter.length >= 2) { "Nomor pelanggan wajib minimal 2 karakter" }
    val cleanNama = nama.trim().take(80)
    require(cleanNama.length >= 2) { "Nama pelanggan minimal 2 karakter" }
    val cleanUsername = normalizeUsername(username)
      .ifBlank { TariffCalculator.defaultCustomerUsername(cleanNoMeter) }
    val cleanEmail = emailPelanggan.trim().lowercase().take(120)
    val cleanOwnerUid = ownerUid.trim().take(128)
    if (cleanEmail.isNotBlank()) {
      require(!cleanEmail.contains(" ") && cleanEmail.contains("@") && cleanEmail.substringAfter("@").contains(".")) {
        "Format Email Google tidak valid."
      }
    }

    val localMatch = existingCustomers.firstOrNull { it.noMeter.equals(cleanNoMeter, ignoreCase = true) }
    val existing: Customer? = localMatch ?: run {
      val docSnap = withTimeoutOrNull(2000L) {
        db.collection("customers").document(sanitizeDocIdSegment(cleanNoMeter)).get().await()
      }
      if (docSnap != null && docSnap.exists()) {
        docSnap.toObject(Customer::class.java)
      } else null
    }

    if (existing != null) {
      val alreadyHasOtherUid = existing.ownerUid.isNotBlank() &&
        cleanOwnerUid.isNotBlank() &&
        existing.ownerUid != cleanOwnerUid
      val alreadyHasOtherEmail = existing.emailPelanggan.isNotBlank() &&
        cleanEmail.isNotBlank() &&
        !existing.emailPelanggan.equals(cleanEmail, ignoreCase = true)
      if (alreadyHasOtherUid || alreadyHasOtherEmail) {
        throw IllegalArgumentException(
          "Pelanggan ${existing.noMeter} (${existing.nama}) sudah memiliki akun (${existing.emailPelanggan.ifBlank { existing.ownerUid }}). 1 nomor pelanggan hanya boleh 1 akun."
        )
      }
      assertUsernameUnique(cleanUsername, ignoreCustomerId = existing.id)
      assertOneAccountPerCustomer(cleanEmail, cleanOwnerUid, ignoreCustomerId = existing.id)

      val status = updateCustomer(
        customer = existing,
        nama = cleanNama.ifBlank { existing.nama },
        noMeter = existing.noMeter,
        alamat = alamat.trim().ifBlank { existing.alamat },
        rtRw = rtRw.trim().ifBlank { existing.rtRw },
        noHp = noHp.trim().ifBlank { existing.noHp },
        emailPelanggan = cleanEmail.ifBlank { existing.emailPelanggan },
        ownerUid = cleanOwnerUid.ifBlank { existing.ownerUid },
        aktif = true,
        golongan = existing.golongan,
        username = cleanUsername,
        allowOfflineQueue = allowOfflineQueue
      )
      return Triple(existing.id, status, true)
    } else {
      val (newId, status) = createCustomer(
        nama = cleanNama,
        noMeter = cleanNoMeter,
        alamat = alamat.ifBlank { "Dusun Weru" },
        rtRw = rtRw,
        noHp = noHp,
        emailPelanggan = cleanEmail,
        ownerUid = cleanOwnerUid,
        meterAwal = 0L,
        golongan = golongan,
        username = cleanUsername,
        allowOfflineQueue = allowOfflineQueue
      )
      return Triple(newId, status, false)
    }
  }

  suspend fun importCustomersBatch(
    rows: List<CustomerImportRow>,
    existingCustomers: List<Customer>,
    allowOfflineQueue: Boolean = true
  ): ImportReport {
    requireUserId()
    val existingCodes = existingCustomers
      .map { it.noMeter.trim().uppercase() }
      .filter { it.isNotBlank() }
      .toMutableSet()

    var imported = 0
    var skipped = 0
    var failed = 0
    val details = mutableListOf<String>()
    val pendingCreates = mutableListOf<Pair<DocumentReference, Map<String, Any>>>()

    for (row in rows) {
      val code = row.noPelanggan.trim().uppercase()
      if (row.statusValidasi == "ERROR" || code.length < 2 || row.nama.trim().length < 2) {
        failed++
        details.add("Baris ${row.rowNumber} ($code): ${row.pesanError.ifBlank { "Data tidak valid" }}")
        continue
      }
      if (row.statusValidasi != "OK" || code in existingCodes) {
        skipped++
        continue
      }
      existingCodes.add(code)
      val docId = sanitizeDocIdSegment(code)
      val ref = db.collection("customers").document(docId)
      val payload = mapOf(
        "nama" to row.nama.trim().take(80),
        "noMeter" to code.take(30),
        "username" to code.lowercase(),
        "alamat" to row.alamat.trim().ifBlank { "Dusun Weru" }.take(200),
        "rtRw" to ExcelUtils.extractRtRwFromAddress(row.alamat).take(30),
        "golongan" to "rumah_tangga",
        "noHp" to "",
        "emailPelanggan" to "",
        "ownerUid" to "",
        "aktif" to true,
        "meterTerakhir" to 0L,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      pendingCreates.add(ref to payload)
    }

    for (chunk in pendingCreates.chunked(350)) {
      val batch = db.batch()
      chunk.forEach { (ref, data) -> batch.set(ref, data) }
      executeWrite(OperationType.WRITE, "customers_import", allowOfflineQueue) {
        batch.commit()
      }
      imported += chunk.size
    }

    if (imported > 0) {
      details.add(0, "Berhasil mengimpor $imported pelanggan unik ke Firebase Firestore (tersedia juga offline).")
    }
    if (skipped > 0) {
      details.add("$skipped pelanggan dilewati karena nomor pelanggan sudah ada di database.")
    }

    return ImportReport(
      totalRows = rows.size,
      validRows = rows.count { it.statusValidasi == "OK" },
      importedCount = imported,
      skippedDuplicateCount = skipped,
      failedCount = failed,
      details = details.take(40)
    )
  }

  suspend fun ensureBundled170CustomersImported(
    context: Context,
    currentCustomers: List<Customer>
  ): ImportReport? {
    requireUserId()
    val preview = ExcelUtils.parseBundled170Customers(context, currentCustomers)
    if (preview.validCount == 0) {
      return null
    }
    // Check live server docs briefly so offline/startup race doesn't duplicate or fail if already seeded
    val liveCodes = try {
      val snap = withTimeoutOrNull(3000L) { db.collection("customers").get().await() }
      snap?.documents?.mapNotNull { it.getString("noMeter")?.trim()?.uppercase() }?.toSet()
    } catch (_: Exception) {
      null
    }
    val mergedExisting = if (liveCodes != null) {
      preview.rows.map { row ->
        if (row.noPelanggan.uppercase() in liveCodes) {
          row.copy(statusValidasi = "SUDAH_ADA", pesanError = "Sudah ada di Firebase")
        } else {
          row
        }
      }
    } else {
      preview.rows
    }
    if (mergedExisting.none { it.statusValidasi == "OK" }) {
      return ImportReport(
        totalRows = preview.rows.size,
        validRows = 0,
        importedCount = 0,
        skippedDuplicateCount = preview.rows.size,
        failedCount = 0,
        details = listOf("Seluruh 170 pelanggan resmi (P01–P170) sudah tersinkron di Firebase Firestore.")
      )
    }
    return importCustomersBatch(
      rows = mergedExisting,
      existingCustomers = currentCustomers,
      allowOfflineQueue = true
    )
  }

  suspend fun updateCustomer(
    customer: Customer,
    nama: String,
    noMeter: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    emailPelanggan: String,
    ownerUid: String,
    aktif: Boolean,
    golongan: String = customer.golongan,
    username: String = customer.username,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    require(customer.id.isNotBlank()) { "ID pelanggan kosong" }
    val cleanNama = nama.trim().take(80)
    val cleanMeter = noMeter.trim().uppercase().take(30)
    val cleanEmail = emailPelanggan.trim().lowercase().take(120)
    val cleanOwnerUid = ownerUid.trim().take(128)
    val cleanUsername = normalizeUsername(username).ifBlank { cleanMeter.lowercase() }
    assertUsernameUnique(cleanUsername, ignoreCustomerId = customer.id)
    assertOneAccountPerCustomer(cleanEmail, cleanOwnerUid, ignoreCustomerId = customer.id)

    val docRef = db.collection("customers").document(customer.id)
    val updates = mapOf(
      "nama" to cleanNama,
      "noMeter" to cleanMeter,
      "username" to cleanUsername,
      "alamat" to alamat.trim().take(200),
      "rtRw" to rtRw.trim().take(30),
      "golongan" to golongan.ifBlank { "rumah_tangga" },
      "noHp" to noHp.trim().take(25),
      "emailPelanggan" to cleanEmail,
      "ownerUid" to cleanOwnerUid,
      "aktif" to aktif,
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val status = executeWrite(OperationType.UPDATE, docRef.path, allowOfflineQueue) {
      docRef.update(updates)
    }
    if (cleanOwnerUid.isNotBlank()) {
      syncUserProfileBestEffort(
        uid = cleanOwnerUid,
        email = cleanEmail,
        nama = cleanNama,
        role = "customer",
        username = cleanUsername,
        customerId = customer.id,
        noPelanggan = cleanMeter,
        aktifOverride = aktif
      )
    }
    if (cleanNama != customer.nama || cleanMeter != customer.noMeter ||
      cleanEmail != customer.emailPelanggan || cleanOwnerUid != customer.ownerUid
    ) {
      propagateCustomerLinkToRecords(customer.id, cleanNama, cleanMeter, cleanOwnerUid, cleanEmail, allowOfflineQueue)
    }
    return status
  }

  private suspend fun propagateCustomerLinkToRecords(
    customerId: String,
    customerNama: String,
    noMeter: String,
    ownerUid: String,
    email: String,
    allowOfflineQueue: Boolean
  ) {
    val readingRefs = fetchCustomerDocRefs("meter_readings", customerId, isOnline = true)
    val billRefs = fetchCustomerDocRefs("bills", customerId, isOnline = true)
    val paymentRefs = fetchCustomerDocRefs("payments", customerId, isOnline = true)
    val allRefs = (readingRefs + billRefs + paymentRefs).distinct()
    if (allRefs.isEmpty()) return

    val linkUpdates = mapOf(
      "customerNama" to customerNama,
      "noMeter" to noMeter,
      "customerOwnerUid" to ownerUid,
      "customerEmail" to email,
      "updatedAt" to FieldValue.serverTimestamp()
    )
    for (chunk in allRefs.chunked(450)) {
      val batch = db.batch()
      chunk.forEach { ref -> batch.update(ref, linkUpdates) }
      try {
        executeWrite(OperationType.WRITE, "customers/$customerId", allowOfflineQueue) { batch.commit() }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        // Best effort propagation
      }
    }
  }

  private suspend fun fetchCustomerDocRefs(
    collectionPath: String,
    customerId: String,
    isOnline: Boolean
  ): List<DocumentReference> {
    val query = db.collection(collectionPath).whereEqualTo("customerId", customerId)
    val snap = if (!isOnline) {
      try {
        query.get(Source.CACHE).await()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        null
      }
    } else {
      try {
        withTimeoutOrNull(3000L) { query.get().await() } ?: query.get(Source.CACHE).await()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        try {
          query.get(Source.CACHE).await()
        } catch (e2: CancellationException) {
          throw e2
        } catch (_: Exception) {
          null
        }
      }
    }
    return snap?.documents?.map { it.reference }.orEmpty()
  }

  suspend fun deleteCustomer(
    customerId: String,
    ownerUid: String = "",
    isOnline: Boolean = true,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    require(customerId.isNotBlank()) { "ID pelanggan kosong" }

    val refsToDelete = LinkedHashSet<DocumentReference>()
    refsToDelete.addAll(fetchCustomerDocRefs("meter_readings", customerId, isOnline))
    refsToDelete.addAll(fetchCustomerDocRefs("bills", customerId, isOnline))
    refsToDelete.addAll(fetchCustomerDocRefs("payments", customerId, isOnline))

    val cleanOwnerUid = ownerUid.trim()
    if (cleanOwnerUid.isNotBlank() && cleanOwnerUid.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) {
      refsToDelete.add(db.collection("customer_requests").document(cleanOwnerUid))
    }

    val customerDocRef = db.collection("customers").document(customerId)
    refsToDelete.add(customerDocRef)

    val effectiveOfflineQueue = allowOfflineQueue || !isOnline
    var finalStatus = WriteResultStatus.SYNCED_ONLINE
    for (chunk in refsToDelete.toList().chunked(450)) {
      val batch = db.batch()
      chunk.forEach { ref -> batch.delete(ref) }
      val status = executeWrite(OperationType.DELETE, customerDocRef.path, effectiveOfflineQueue) {
        batch.commit()
      }
      if (status == WriteResultStatus.QUEUED_OFFLINE) finalStatus = WriteResultStatus.QUEUED_OFFLINE
    }
    return finalStatus
  }

  suspend fun claimOrUpdateMyProfile(
    customer: Customer,
    noHp: String,
    alamat: String,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    val uid = requireUserId()
    require(customer.id.isNotBlank()) { "ID pelanggan kosong" }
    val docRef = db.collection("customers").document(customer.id)
    val updates = mutableMapOf<String, Any>(
      "noHp" to noHp.trim(),
      "alamat" to alamat.trim(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    if (customer.ownerUid.isBlank()) updates["ownerUid"] = uid
    return executeWrite(OperationType.UPDATE, docRef.path, allowOfflineQueue) { docRef.update(updates) }
  }

  // --- CUSTOMER ACTIVATION REQUESTS ---

  fun observeAllCustomerRequests(): Flow<List<CustomerRequest>> = flow {
    requireUserId()
    val path = "customer_requests"
    emitAll(
      db.collection(path).snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(CustomerRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  fun observeMyCustomerRequest(uid: String): Flow<CustomerRequest?> = flow {
    requireUserId()
    val path = "customer_requests/$uid"
    emitAll(
      db.collection("customer_requests").whereEqualTo("uid", uid).snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(CustomerRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE).firstOrNull()
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  suspend fun submitCustomerRequest(
    nama: String,
    noMeter: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    username: String = "",
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    val uid = requireUserId()
    val email = resolveCurrentUserEmail(null) ?: ""
    val cleanMeter = noMeter.trim().uppercase().take(30)
    val cleanUsername = normalizeUsername(username).ifBlank {
      cleanMeter.takeIf { it.isNotBlank() }?.lowercase() ?: normalizeUsername(email.substringBefore("@"))
    }
    val docRef = db.collection("customer_requests").document(uid)
    val existing = try { withTimeoutOrNull(2000L) { docRef.get().await() } } catch (_: Exception) { null }
    return if (existing != null && existing.exists()) {
      executeWrite(OperationType.UPDATE, docRef.path, allowOfflineQueue) {
        docRef.update(
          mapOf(
            "nama" to nama.trim().take(80),
            "noMeter" to cleanMeter,
            "username" to cleanUsername,
            "alamat" to alamat.trim().take(200),
            "rtRw" to rtRw.trim().take(30),
            "noHp" to noHp.trim().take(25),
            "status" to "menunggu",
            "updatedAt" to FieldValue.serverTimestamp()
          )
        )
      }
    } else {
      executeWrite(OperationType.CREATE, docRef.path, allowOfflineQueue) {
        docRef.set(
          mapOf(
            "uid" to uid,
            "email" to email,
            "nama" to nama.trim().take(80),
            "noMeter" to cleanMeter,
            "username" to cleanUsername,
            "alamat" to alamat.trim().take(200),
            "rtRw" to rtRw.trim().take(30),
            "noHp" to noHp.trim().take(25),
            "status" to "menunggu",
            "catatanAdmin" to "",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
          )
        )
      }
    }
  }

  suspend fun approveRequestAndLinkCustomer(
    request: CustomerRequest,
    existingCustomer: Customer?,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    val cleanEmail = request.email.trim().lowercase()
    val cleanReqMeter = request.noMeter.trim().uppercase()

    // Prevent duplicating existing P01-P170 customers even if UI passed existingCustomer = null
    val resolvedExisting: Customer? = existingCustomer ?: if (cleanReqMeter.isNotBlank()) {
      val docSnap = withTimeoutOrNull(2000L) {
        db.collection("customers").document(sanitizeDocIdSegment(cleanReqMeter)).get().await()
      }
      if (docSnap != null && docSnap.exists()) docSnap.toObject(Customer::class.java) else null
    } else null

    if (resolvedExisting != null) {
      if (resolvedExisting.ownerUid.isNotBlank() && resolvedExisting.ownerUid != request.uid) {
        throw IllegalArgumentException(
          "Pelanggan ${resolvedExisting.noMeter} (${resolvedExisting.nama}) sudah tertaut ke akun lain. 1 nomor pelanggan hanya boleh memiliki 1 akun."
        )
      }
      if (resolvedExisting.emailPelanggan.isNotBlank() && cleanEmail.isNotBlank() &&
        !resolvedExisting.emailPelanggan.equals(cleanEmail, ignoreCase = true)
      ) {
        throw IllegalArgumentException(
          "Pelanggan ${resolvedExisting.noMeter} sudah terdaftar dengan email ${resolvedExisting.emailPelanggan}."
        )
      }
    }

    val cleanUsername = normalizeUsername(request.username)
      .ifBlank { resolvedExisting?.username?.takeIf { it.isNotBlank() } ?: cleanReqMeter.lowercase() }
    assertUsernameUnique(cleanUsername, ignoreCustomerId = resolvedExisting?.id)
    assertOneAccountPerCustomer(cleanEmail, request.uid, ignoreCustomerId = resolvedExisting?.id)

    val batch = db.batch()
    val reqRef = db.collection("customer_requests").document(request.uid)
    batch.update(
      reqRef,
      mapOf(
        "status" to "disetujui",
        "catatanAdmin" to "Akun berhasil ditautkan",
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    val targetCustomerId: String
    val targetNoMeter: String
    val targetNama: String
    if (resolvedExisting != null) {
      targetCustomerId = resolvedExisting.id
      targetNoMeter = resolvedExisting.noMeter
      targetNama = resolvedExisting.nama
      val custRef = db.collection("customers").document(resolvedExisting.id)
      val custUpdates = mutableMapOf<String, Any>(
        "ownerUid" to request.uid,
        "emailPelanggan" to cleanEmail,
        "aktif" to true,
        "updatedAt" to FieldValue.serverTimestamp()
      )
      if (cleanUsername.isNotBlank()) custUpdates["username"] = cleanUsername
      if (resolvedExisting.noHp.isBlank() && request.noHp.isNotBlank()) {
        custUpdates["noHp"] = request.noHp.trim().take(25)
      }
      batch.update(custRef, custUpdates)
    } else {
      val meterCode = cleanReqMeter.ifBlank {
        "P-${(System.currentTimeMillis() % 10000).toString().padStart(4, '0')}"
      }
      val docId = sanitizeDocIdSegment(meterCode)
      targetCustomerId = docId
      targetNoMeter = meterCode
      targetNama = request.nama.trim()
      val custRef = db.collection("customers").document(docId)
      batch.set(
        custRef,
        mapOf(
          "nama" to targetNama,
          "noMeter" to meterCode,
          "username" to cleanUsername.ifBlank { meterCode.lowercase() },
          "alamat" to request.alamat.trim().ifBlank { "Dusun Weru" },
          "rtRw" to request.rtRw.trim(),
          "golongan" to "rumah_tangga",
          "noHp" to request.noHp.trim(),
          "emailPelanggan" to cleanEmail,
          "ownerUid" to request.uid,
          "aktif" to true,
          "meterTerakhir" to 0L,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
      )
    }
    val status = executeWrite(OperationType.WRITE, "customer_requests/${request.uid}", allowOfflineQueue) {
      batch.commit()
    }
    syncUserProfileBestEffort(
      uid = request.uid,
      email = cleanEmail,
      nama = targetNama,
      role = "customer",
      username = cleanUsername.ifBlank { targetNoMeter.lowercase() },
      customerId = targetCustomerId,
      noPelanggan = targetNoMeter,
      aktifOverride = true
    )
    if (resolvedExisting != null) {
      propagateCustomerLinkToRecords(
        resolvedExisting.id,
        resolvedExisting.nama,
        resolvedExisting.noMeter,
        request.uid,
        cleanEmail,
        allowOfflineQueue
      )
    }
    return status
  }

  suspend fun rejectCustomerRequest(
    request: CustomerRequest,
    reason: String,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    val reqRef = db.collection("customer_requests").document(request.uid)
    return executeWrite(OperationType.UPDATE, reqRef.path, allowOfflineQueue) {
      reqRef.update(
        mapOf(
          "status" to "ditolak",
          "catatanAdmin" to reason.trim(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
      )
    }
  }

  // --- METER READINGS & BILLS ---

  fun observeAllReadings(): Flow<SnapshotData<List<MeterReading>>> = flow {
    requireUserId()
    val path = "meter_readings"
    emitAll(
      db.collection(path).snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(MeterReading::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              .sortedWith(compareByDescending<MeterReading> { it.periode }.thenBy { naturalOrderKey(it.noMeter) }),
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  fun observeCustomerReadings(uid: String, verifiedEmail: String?): Flow<SnapshotData<List<MeterReading>>> =
    observeCustomerScopedList("meter_readings", uid, verifiedEmail, MeterReading::class.java) { list ->
      list.sortedByDescending { it.periode }
    }

  suspend fun recordMeterAndCreateBill(
    customer: Customer,
    periode: String,
    meterAwal: Long,
    meterAkhir: Long,
    catatan: String,
    settings: AppSettings = AppSettings(),
    namaPetugas: String = "",
    tanggalCatat: String = TariffCalculator.currentIsoDate(),
    isKoreksi: Boolean = false,
    catatanAudit: String = "",
    allowOfflineQueue: Boolean = false
  ): Pair<String, WriteResultStatus> {
    val adminUid = requireUserId()
    require(customer.id.isNotBlank()) { "Pelanggan harus dipilih" }
    require(periode.matches(Regex("^\\d{4}-\\d{2}$"))) { "Format periode harus YYYY-MM" }
    if (isKoreksi && meterAkhir < meterAwal) {
      require(catatanAudit.trim().length >= 5) {
        "Koreksi meter turun membutuhkan alasan audit minimal 5 karakter"
      }
    }
    val calc = TariffCalculator.calculate(
      meterAwal = meterAwal,
      meterAkhir = meterAkhir,
      settings = settings,
      periode = periode,
      tanggalCatat = tanggalCatat,
      customerGolongan = customer.golongan,
      allowCorrectionDecrease = isKoreksi
    )

    val parts = periode.split("-")
    val tahun = parts[0].toInt()
    val bulan = parts[1].toInt()
    val docId = "${sanitizeDocIdSegment(customer.id)}_${sanitizeDocIdSegment(periode)}"
    val readingRef = db.collection("meter_readings").document(docId)
    val billRef = db.collection("bills").document(docId)
    val customerRef = db.collection("customers").document(customer.id)

    val existingBillSnap = try { withTimeoutOrNull(1800L) { billRef.get().await() } } catch (_: Exception) { null }
    if (existingBillSnap != null && existingBillSnap.exists()) {
      val status = existingBillSnap.getString("status")
      require(status != "lunas") {
        "Tagihan periode ${TariffCalculator.formatPeriode(periode)} untuk ${customer.nama} sudah lunas."
      }
    }

    val existingReadingSnap = try { withTimeoutOrNull(1800L) { readingRef.get().await() } } catch (_: Exception) { null }
    val batch = db.batch()

    val readingPayload = mapOf(
      "customerId" to customer.id,
      "customerNama" to customer.nama,
      "noMeter" to customer.noMeter,
      "customerOwnerUid" to customer.ownerUid,
      "customerEmail" to customer.emailPelanggan.lowercase(),
      "periode" to periode,
      "bulan" to bulan,
      "tahun" to tahun,
      "meterAwal" to calc.meterAwal,
      "meterAkhir" to calc.meterAkhir,
      "pemakaian" to calc.pemakaian,
      "tanggalCatat" to tanggalCatat.ifBlank { TariffCalculator.currentIsoDate() },
      "namaPetugas" to namaPetugas.trim().ifBlank { "Petugas PAMSIMAS" },
      "catatan" to catatan.trim(),
      "isKoreksi" to isKoreksi,
      "catatanAudit" to catatanAudit.trim(),
      "dicatatOlehUid" to adminUid,
      "createdAt" to (existingReadingSnap?.get("createdAt") ?: FieldValue.serverTimestamp()),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    batch.set(readingRef, readingPayload)

    val dueDate = TariffCalculator.dueDateString(periode, settings.tanggalJatuhTempo)
    val existingPaid = (existingBillSnap?.getLong("jumlahDibayar") ?: 0L).coerceAtMost(calc.totalTagihan)
    val sisa = (calc.totalTagihan - existingPaid).coerceAtLeast(0L)
    val billPayload = mapOf(
      "customerId" to customer.id,
      "customerNama" to customer.nama,
      "noMeter" to customer.noMeter,
      "rtRw" to customer.rtRw,
      "alamat" to customer.alamat,
      "customerOwnerUid" to customer.ownerUid,
      "customerEmail" to customer.emailPelanggan.lowercase(),
      "readingId" to docId,
      "periode" to periode,
      "bulan" to bulan,
      "tahun" to tahun,
      "meterAwal" to calc.meterAwal,
      "meterAkhir" to calc.meterAkhir,
      "pemakaian" to calc.pemakaian,
      "tarifPerM3" to calc.tarifPerM3,
      "biayaPemakaian" to calc.biayaPemakaian,
      "biayaBeban" to calc.biayaTambahan,
      "biayaTambahan" to calc.biayaTambahan,
      "namaGolonganTarif" to calc.namaGolonganTarif,
      "totalTagihan" to calc.totalTagihan,
      "jumlahDibayar" to existingPaid,
      "sisaTagihan" to sisa,
      "jatuhTempo" to dueDate,
      "status" to (existingBillSnap?.getString("status") ?: "belum_bayar"),
      "metodePembayaran" to (existingBillSnap?.getString("metodePembayaran") ?: ""),
      "namaPengirimTransfer" to (existingBillSnap?.getString("namaPengirimTransfer") ?: ""),
      "bankPengirim" to (existingBillSnap?.getString("bankPengirim") ?: ""),
      "catatanTransfer" to (existingBillSnap?.getString("catatanTransfer") ?: ""),
      "proofImageBase64" to (existingBillSnap?.getString("proofImageBase64") ?: ""),
      "alasanPenolakan" to (existingBillSnap?.getString("alasanPenolakan") ?: ""),
      "nomorKuitansi" to (existingBillSnap?.getString("nomorKuitansi") ?: ""),
      "diverifikasiOleh" to (existingBillSnap?.getString("diverifikasiOleh") ?: ""),
      "createdAt" to (existingBillSnap?.get("createdAt") ?: FieldValue.serverTimestamp()),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    batch.set(billRef, billPayload)

    batch.update(
      customerRef,
      mapOf(
        "meterTerakhir" to calc.meterAkhir,
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    val writeStatus = executeWrite(OperationType.WRITE, billRef.path, allowOfflineQueue) {
      batch.commit()
    }
    return docId to writeStatus
  }

  suspend fun generateBatchMonthlyBillsFromReadings(
    customers: List<Customer>,
    readings: List<MeterReading>,
    existingBills: List<Bill>,
    periode: String,
    settings: AppSettings
  ): Pair<Int, Int> {
    requireUserId()
    val existingBillKeys = existingBills.filter { it.periode == periode }.map { it.customerId }.toSet()
    val readingsInPeriod = readings.filter { it.periode == periode }.associateBy { it.customerId }
    val activeCustomers = customers.filter { it.aktif }
    var createdCount = 0
    var skippedCount = 0

    val pendingWrites = mutableListOf<Pair<DocumentReference, Map<String, Any>>>()
    val parts = periode.split("-")
    val tahun = parts[0].toIntOrNull() ?: 2026
    val bulan = parts[1].toIntOrNull() ?: 1
    val dueDate = TariffCalculator.dueDateString(periode, settings.tanggalJatuhTempo)

    for (cust in activeCustomers) {
      if (cust.id in existingBillKeys) {
        skippedCount++
        continue
      }
      val reading = readingsInPeriod[cust.id]
      if (reading == null) {
        // Strictly do not fabricate meter readings; only generate bills from recorded meter readings
        skippedCount++
        continue
      }
      val calc = TariffCalculator.calculate(
        meterAwal = reading.meterAwal,
        meterAkhir = reading.meterAkhir,
        settings = settings,
        periode = periode,
        tanggalCatat = reading.tanggalCatat.ifBlank { null },
        customerGolongan = cust.golongan,
        allowCorrectionDecrease = reading.isKoreksi
      )
      val docId = "${sanitizeDocIdSegment(cust.id)}_${sanitizeDocIdSegment(periode)}"
      val billRef = db.collection("bills").document(docId)
      val billPayload = mapOf(
        "customerId" to cust.id,
        "customerNama" to cust.nama,
        "noMeter" to cust.noMeter,
        "rtRw" to cust.rtRw,
        "alamat" to cust.alamat,
        "customerOwnerUid" to cust.ownerUid,
        "customerEmail" to cust.emailPelanggan.lowercase(),
        "readingId" to reading.id.ifBlank { docId },
        "periode" to periode,
        "bulan" to bulan,
        "tahun" to tahun,
        "meterAwal" to calc.meterAwal,
        "meterAkhir" to calc.meterAkhir,
        "pemakaian" to calc.pemakaian,
        "tarifPerM3" to calc.tarifPerM3,
        "biayaPemakaian" to calc.biayaPemakaian,
        "biayaBeban" to calc.biayaTambahan,
        "biayaTambahan" to calc.biayaTambahan,
        "namaGolonganTarif" to calc.namaGolonganTarif,
        "totalTagihan" to calc.totalTagihan,
        "jumlahDibayar" to 0L,
        "sisaTagihan" to calc.totalTagihan,
        "jatuhTempo" to dueDate,
        "status" to "belum_bayar",
        "metodePembayaran" to "",
        "namaPengirimTransfer" to "",
        "bankPengirim" to "",
        "catatanTransfer" to "",
        "proofImageBase64" to "",
        "alasanPenolakan" to "",
        "nomorKuitansi" to "",
        "diverifikasiOleh" to "",
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      pendingWrites.add(billRef to billPayload)
    }

    for (chunk in pendingWrites.chunked(400)) {
      val batch = db.batch()
      chunk.forEach { (ref, payload) -> batch.set(ref, payload) }
      executeWrite(OperationType.WRITE, "bills_batch", true) { batch.commit() }
      createdCount += chunk.size
    }
    return createdCount to skippedCount
  }

  suspend fun editBill(
    bill: Bill,
    meterAwal: Long,
    meterAkhir: Long,
    tarifPerM3: Long,
    biayaTambahan: Long,
    jatuhTempo: String,
    alasanPerubahan: String,
    adminName: String
  ): WriteResultStatus {
    requireUserId()
    require(meterAkhir >= meterAwal) { "Meter akhir harus >= meter awal" }
    val pemakaian = meterAkhir - meterAwal
    val biayaPemakaian = pemakaian * tarifPerM3
    val totalTagihan = biayaPemakaian + biayaTambahan
    val paid = bill.jumlahDibayar.coerceAtMost(totalTagihan)
    val sisa = (totalTagihan - paid).coerceAtLeast(0L)
    val nextStatus = when {
      sisa == 0L && paid > 0L -> "lunas"
      paid > 0L -> "dibayar_sebagian"
      bill.status == "lunas" -> "belum_bayar"
      else -> bill.status
    }
    val logEntry = "${TariffCalculator.currentIsoDate()} | $adminName: Total ${TariffCalculator.formatRupiah(totalTagihan)} (${alasanPerubahan.trim()})".take(190)
    val nextHistory = (listOf(logEntry) + bill.riwayatPerubahan).take(30)

    val ref = db.collection("bills").document(bill.id)
    val updates = mapOf(
      "meterAwal" to meterAwal,
      "meterAkhir" to meterAkhir,
      "pemakaian" to pemakaian,
      "tarifPerM3" to tarifPerM3,
      "biayaPemakaian" to biayaPemakaian,
      "biayaBeban" to biayaTambahan,
      "biayaTambahan" to biayaTambahan,
      "totalTagihan" to totalTagihan,
      "jumlahDibayar" to paid,
      "sisaTagihan" to sisa,
      "jatuhTempo" to jatuhTempo.trim(),
      "status" to nextStatus,
      "riwayatPerubahan" to nextHistory,
      "updatedAt" to FieldValue.serverTimestamp()
    )
    return executeWrite(OperationType.UPDATE, ref.path, allowOfflineQueue = true) {
      ref.update(updates)
    }
  }

  // --- BILLS & PAYMENTS ---

  fun observeAllBills(): Flow<SnapshotData<List<Bill>>> = flow {
    requireUserId()
    val path = "bills"
    emitAll(
      db.collection(path).snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(Bill::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              .sortedWith(compareByDescending<Bill> { it.periode }.thenBy { naturalOrderKey(it.noMeter) }),
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  fun observeCustomerBills(uid: String, verifiedEmail: String?): Flow<SnapshotData<List<Bill>>> =
    observeCustomerScopedList("bills", uid, verifiedEmail, Bill::class.java) { list ->
      list.sortedByDescending { it.periode }
    }

  fun observeAllPayments(): Flow<SnapshotData<List<Payment>>> = flow {
    requireUserId()
    val path = "payments"
    emitAll(
      db.collection(path).snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(Payment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              .sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L },
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, path)
          throw error
        }
    )
  }

  fun observeCustomerPayments(uid: String, verifiedEmail: String?): Flow<SnapshotData<List<Payment>>> =
    observeCustomerScopedList("payments", uid, verifiedEmail, Payment::class.java) { list ->
      list.sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
    }

  suspend fun submitTransferProof(
    bill: Bill,
    namaPengirim: String,
    bankPengirim: String,
    catatan: String,
    proofImageBase64: String,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    require(bill.id.isNotBlank()) { "Tagihan tidak valid" }
    require(bill.status != "lunas") { "Tagihan ini sudah lunas" }
    require(proofImageBase64.length <= 350000) { "Ukuran gambar terlalu besar" }

    val amountToPay = bill.effectiveSisaTagihan.takeIf { it > 0L } ?: bill.totalTagihan
    val billRef = db.collection("bills").document(bill.id)
    val paymentRef = db.collection("payments").document()
    val batch = db.batch()

    batch.update(
      billRef,
      mapOf(
        "status" to "menunggu_verifikasi",
        "metodePembayaran" to "transfer",
        "namaPengirimTransfer" to namaPengirim.trim(),
        "bankPengirim" to bankPengirim.trim(),
        "catatanTransfer" to catatan.trim(),
        "proofImageBase64" to proofImageBase64,
        "alasanPenolakan" to "",
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    batch.set(
      paymentRef,
      mapOf(
        "clientTxId" to (offlineSyncStore?.buildUniqueTxId("TRF") ?: "TRF_${System.currentTimeMillis()}"),
        "billId" to bill.id,
        "customerId" to bill.customerId,
        "customerNama" to bill.customerNama,
        "noMeter" to bill.noMeter,
        "customerOwnerUid" to bill.customerOwnerUid,
        "customerEmail" to bill.customerEmail,
        "periode" to bill.periode,
        "pemakaian" to bill.pemakaian,
        "meterAwal" to bill.meterAwal,
        "meterAkhir" to bill.meterAkhir,
        "biayaPemakaian" to bill.biayaPemakaian,
        "biayaBeban" to bill.effectiveBiayaTambahan,
        "jumlahBayar" to amountToPay,
        "metode" to "transfer",
        "jenisPembayaran" to if (bill.jumlahDibayar > 0L) "sebagian" else "penuh",
        "status" to "menunggu_verifikasi",
        "nomorKuitansi" to "",
        "tanggalBayar" to TariffCalculator.currentIsoDate(),
        "namaPetugas" to "",
        "namaPengirim" to namaPengirim.trim(),
        "bankPengirim" to bankPengirim.trim(),
        "catatan" to catatan.trim(),
        "proofImageBase64" to proofImageBase64,
        "diverifikasiOleh" to "",
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    return executeWrite(OperationType.WRITE, billRef.path, allowOfflineQueue) { batch.commit() }
  }

  suspend fun recordAdminPayment(
    bill: Bill,
    jumlahBayar: Long,
    metode: String,
    jenisPembayaran: String,
    adminName: String,
    catatan: String,
    clientTxId: String = offlineSyncStore?.buildUniqueTxId("PAY") ?: "PAY_${System.currentTimeMillis()}",
    allowOfflineQueue: Boolean = true
  ): Pair<String, WriteResultStatus> {
    val uid = requireUserId()
    require(bill.id.isNotBlank()) { "Tagihan tidak valid" }
    require(jumlahBayar > 0L) { "Jumlah pembayaran harus > Rp0" }
    require(metode in listOf("tunai", "transfer", "lainnya")) { "Metode pembayaran tidak valid" }
    require(jenisPembayaran in listOf("penuh", "sebagian", "tunggakan")) { "Jenis pembayaran tidak valid" }

    // Prevent accidental duplicate submission using unique clientTxId
    val paymentDocId = sanitizeDocIdSegment(clientTxId)
    val paymentRef = db.collection("payments").document(paymentDocId)
    val dupSnap = try { withTimeoutOrNull(1200L) { paymentRef.get().await() } } catch (_: Exception) { null }
    if (dupSnap != null && dupSnap.exists()) {
      return (dupSnap.getString("nomorKuitansi") ?: generateReceiptNumber(bill)) to WriteResultStatus.SYNCED_ONLINE
    }

    val receiptNo = generateReceiptNumber(bill)
    val officer = adminName.trim().ifBlank { "Admin PAMSIMAS Weru" }
    val newPaid = (bill.jumlahDibayar + jumlahBayar).coerceAtMost(bill.totalTagihan)
    val newRemaining = (bill.totalTagihan - newPaid).coerceAtLeast(0L)
    val nextStatus = if (newRemaining == 0L) "lunas" else "dibayar_sebagian"

    val billRef = db.collection("bills").document(bill.id)
    val incomeRef = db.collection("incomes").document("inc_$paymentDocId")
    val batch = db.batch()

    batch.update(
      billRef,
      mapOf(
        "status" to nextStatus,
        "jumlahDibayar" to newPaid,
        "sisaTagihan" to newRemaining,
        "metodePembayaran" to metode,
        "nomorKuitansi" to receiptNo,
        "alasanPenolakan" to "",
        "dibayarPada" to FieldValue.serverTimestamp(),
        "diverifikasiOleh" to officer,
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    batch.set(
      paymentRef,
      mapOf(
        "clientTxId" to clientTxId,
        "billId" to bill.id,
        "customerId" to bill.customerId,
        "customerNama" to bill.customerNama,
        "noMeter" to bill.noMeter,
        "customerOwnerUid" to bill.customerOwnerUid,
        "customerEmail" to bill.customerEmail,
        "periode" to bill.periode,
        "pemakaian" to bill.pemakaian,
        "meterAwal" to bill.meterAwal,
        "meterAkhir" to bill.meterAkhir,
        "biayaPemakaian" to bill.biayaPemakaian,
        "biayaBeban" to bill.effectiveBiayaTambahan,
        "jumlahBayar" to jumlahBayar,
        "metode" to metode,
        "jenisPembayaran" to jenisPembayaran,
        "status" to "lunas",
        "nomorKuitansi" to receiptNo,
        "tanggalBayar" to TariffCalculator.currentIsoDate(),
        "namaPetugas" to officer,
        "namaPengirim" to bill.customerNama,
        "bankPengirim" to when (metode) {
          "tunai" -> "Tunai"
          "transfer" -> "Transfer"
          else -> "Lainnya"
        },
        "catatan" to catatan.trim().take(195),
        "proofImageBase64" to "",
        "diverifikasiOleh" to officer,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    batch.set(
      incomeRef,
      mapOf(
        "sumber" to "tagihan_air",
        "paymentId" to paymentRef.id,
        "billId" to bill.id,
        "customerId" to bill.customerId,
        "customerNama" to bill.customerNama,
        "nominal" to jumlahBayar,
        "tanggal" to TariffCalculator.currentIsoDate(),
        "periode" to bill.periode,
        "keterangan" to "Pembayaran ${bill.noMeter} (${bill.customerNama}) - $receiptNo",
        "dicatatOlehUid" to uid,
        "dicatatOlehNama" to officer,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    val status = executeWrite(OperationType.WRITE, billRef.path, allowOfflineQueue) { batch.commit() }
    return receiptNo to status
  }

  suspend fun recordCashPayment(
    bill: Bill,
    adminName: String,
    catatan: String = "Pembayaran tunai di loket PAMSIMAS Weru Maju",
    allowOfflineQueue: Boolean = false
  ): Pair<String, WriteResultStatus> {
    val payAmount = bill.effectiveSisaTagihan.takeIf { it > 0L } ?: bill.totalTagihan
    return recordAdminPayment(
      bill = bill,
      jumlahBayar = payAmount,
      metode = "tunai",
      jenisPembayaran = if (bill.jumlahDibayar > 0L) "tunggakan" else "penuh",
      adminName = adminName,
      catatan = catatan,
      allowOfflineQueue = allowOfflineQueue
    )
  }

  suspend fun verifyTransferPayment(
    bill: Bill,
    pendingPayment: Payment?,
    adminName: String,
    allowOfflineQueue: Boolean = false
  ): Pair<String, WriteResultStatus> {
    val uid = requireUserId()
    val receiptNo = generateReceiptNumber(bill)
    val verifier = adminName.trim().ifBlank { "Admin PAMSIMAS Weru" }
    val amountPaid = pendingPayment?.jumlahBayar?.takeIf { it > 0L }
      ?: bill.effectiveSisaTagihan.takeIf { it > 0L }
      ?: bill.totalTagihan
    val nextPaid = (bill.jumlahDibayar + amountPaid).coerceAtMost(bill.totalTagihan)
    val nextRemaining = (bill.totalTagihan - nextPaid).coerceAtLeast(0L)
    val nextStatus = if (nextRemaining == 0L) "lunas" else "dibayar_sebagian"

    val billRef = db.collection("bills").document(bill.id)
    val batch = db.batch()

    batch.update(
      billRef,
      mapOf(
        "status" to nextStatus,
        "jumlahDibayar" to nextPaid,
        "sisaTagihan" to nextRemaining,
        "metodePembayaran" to "transfer",
        "nomorKuitansi" to receiptNo,
        "alasanPenolakan" to "",
        "dibayarPada" to FieldValue.serverTimestamp(),
        "diverifikasiOleh" to verifier,
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    val paymentIdForIncome: String
    if (pendingPayment != null && pendingPayment.id.isNotBlank()) {
      paymentIdForIncome = pendingPayment.id
      val payRef = db.collection("payments").document(pendingPayment.id)
      batch.update(
        payRef,
        mapOf(
          "status" to "lunas",
          "nomorKuitansi" to receiptNo,
          "tanggalBayar" to TariffCalculator.currentIsoDate(),
          "namaPetugas" to verifier,
          "diverifikasiOleh" to verifier,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      )
    } else {
      val payRef = db.collection("payments").document()
      paymentIdForIncome = payRef.id
      batch.set(
        payRef,
        mapOf(
          "clientTxId" to "TRF_${System.currentTimeMillis()}",
          "billId" to bill.id,
          "customerId" to bill.customerId,
          "customerNama" to bill.customerNama,
          "noMeter" to bill.noMeter,
          "customerOwnerUid" to bill.customerOwnerUid,
          "customerEmail" to bill.customerEmail,
          "periode" to bill.periode,
          "pemakaian" to bill.pemakaian,
          "meterAwal" to bill.meterAwal,
          "meterAkhir" to bill.meterAkhir,
          "biayaPemakaian" to bill.biayaPemakaian,
          "biayaBeban" to bill.effectiveBiayaTambahan,
          "jumlahBayar" to amountPaid,
          "metode" to "transfer",
          "jenisPembayaran" to if (bill.jumlahDibayar > 0L) "sebagian" else "penuh",
          "status" to "lunas",
          "nomorKuitansi" to receiptNo,
          "tanggalBayar" to TariffCalculator.currentIsoDate(),
          "namaPetugas" to verifier,
          "namaPengirim" to bill.namaPengirimTransfer,
          "bankPengirim" to bill.bankPengirim,
          "catatan" to bill.catatanTransfer,
          "proofImageBase64" to bill.proofImageBase64,
          "diverifikasiOleh" to verifier,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
      )
    }

    val incomeRef = db.collection("incomes").document("inc_${sanitizeDocIdSegment(paymentIdForIncome)}")
    batch.set(
      incomeRef,
      mapOf(
        "sumber" to "tagihan_air",
        "paymentId" to paymentIdForIncome,
        "billId" to bill.id,
        "customerId" to bill.customerId,
        "customerNama" to bill.customerNama,
        "nominal" to amountPaid,
        "tanggal" to TariffCalculator.currentIsoDate(),
        "periode" to bill.periode,
        "keterangan" to "Transfer ${bill.noMeter} (${bill.customerNama}) - $receiptNo",
        "dicatatOlehUid" to uid,
        "dicatatOlehNama" to verifier,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    val status = executeWrite(OperationType.WRITE, billRef.path, allowOfflineQueue) { batch.commit() }
    return receiptNo to status
  }

  suspend fun rejectTransferPayment(
    bill: Bill,
    pendingPayment: Payment?,
    reason: String,
    adminName: String,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    val verifier = adminName.trim().ifBlank { "Admin PAMSIMAS Weru" }
    val billRef = db.collection("bills").document(bill.id)
    val batch = db.batch()

    batch.update(
      billRef,
      mapOf(
        "status" to "ditolak",
        "alasanPenolakan" to reason.trim(),
        "diverifikasiOleh" to verifier,
        "updatedAt" to FieldValue.serverTimestamp()
      )
    )

    if (pendingPayment != null && pendingPayment.id.isNotBlank()) {
      val payRef = db.collection("payments").document(pendingPayment.id)
      batch.update(
        payRef,
        mapOf(
          "status" to "ditolak",
          "catatan" to reason.trim(),
          "diverifikasiOleh" to verifier,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      )
    }

    return executeWrite(OperationType.WRITE, billRef.path, allowOfflineQueue) { batch.commit() }
  }

  // --- APP CONFIG COMPAT (OBSERVE FROM settings/pamsimas) ---

  fun observeAppConfig(): Flow<AppConfig?> = flow {
    requireUserId()
    val docRef = db.collection("settings").document("pamsimas")
    emitAll(
      docRef.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          if (snap.exists()) {
            snap.toObject(AppConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          } else {
            AppConfig()
          }
        }
        .catch { error ->
          handleStreamError(error, OperationType.GET, docRef.path)
          emit(AppConfig())
        }
    )
  }

  suspend fun saveAppConfig(
    namaBank: String,
    nomorRekening: String,
    atasNama: String,
    kontakAdmin: String,
    catatanPembayaran: String,
    allowOfflineQueue: Boolean = false
  ): WriteResultStatus {
    requireUserId()
    val payload = mapOf(
      "namaBank" to namaBank.trim(),
      "nomorRekening" to nomorRekening.trim(),
      "atasNama" to atasNama.trim(),
      "kontakAdmin" to kontakAdmin.trim(),
      "catatanPembayaran" to catatanPembayaran.trim(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val docRef = db.collection("settings").document("pamsimas")
    return executeWrite(OperationType.WRITE, docRef.path, allowOfflineQueue) {
      docRef.set(payload, com.google.firebase.firestore.SetOptions.merge())
    }
  }

  suspend fun syncPendingWrites() {
    requireUserId()
    db.waitForPendingWrites().await()
    offlineSyncStore?.markAllPendingSynced()
  }

  // --- INTERNAL HELPERS ---

  private fun <T> observeCustomerScopedList(
    collectionPath: String,
    uid: String,
    verifiedEmail: String?,
    clazz: Class<T>,
    sorter: (List<T>) -> List<T>
  ): Flow<SnapshotData<List<T>>> = flow {
    requireUserId()
    val byUidFlow = db.collection(collectionPath)
      .whereEqualTo("customerOwnerUid", uid)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        SnapshotData(
          data = snap.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
          isFromCache = snap.metadata.isFromCache,
          hasPendingWrites = snap.metadata.hasPendingWrites()
        )
      }
      .catch { error ->
        handleStreamError(error, OperationType.LIST, "$collectionPath?customerOwnerUid=$uid")
        throw error
      }

    val normalizedEmail = resolveCurrentUserEmail(verifiedEmail)
    if (normalizedEmail != null && isCurrentEmailVerifiedOrGoogle()) {
      val byEmailFlow = db.collection(collectionPath)
        .whereEqualTo("customerEmail", normalizedEmail)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          SnapshotData(
            data = snap.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            isFromCache = snap.metadata.isFromCache,
            hasPendingWrites = snap.metadata.hasPendingWrites()
          )
        }
        .catch { error ->
          handleStreamError(error, OperationType.LIST, "$collectionPath?customerEmail=$normalizedEmail")
          throw error
        }

      emitAll(
        combine(byUidFlow, byEmailFlow) { uidRes, emailRes ->
          val merged = (uidRes.data + emailRes.data).distinct()
          SnapshotData(
            data = sorter(merged),
            isFromCache = uidRes.isFromCache || emailRes.isFromCache,
            hasPendingWrites = uidRes.hasPendingWrites || emailRes.hasPendingWrites
          )
        }
      )
    } else {
      emitAll(byUidFlow.map { res -> res.copy(data = sorter(res.data)) })
    }
  }

  private fun generateReceiptNumber(bill: Bill): String {
    val cleanPeriod = bill.periode.replace("-", "")
    val cleanMeter = bill.noMeter.replace(Regex("[^A-Za-z0-9]"), "").take(6).ifBlank { "WR" }
    val suffix = (System.currentTimeMillis() % 10000).toString().padStart(4, '0')
    return "KW-$cleanPeriod-$cleanMeter-$suffix"
  }

  private fun handleStreamError(error: Throwable, operationType: OperationType, path: String) {
    val firestoreError = error.unwrapFirestoreException()
    if (firestoreError == null && error is CancellationException) return
    val toLog = firestoreError ?: error
    if (auth.currentUser != null) {
      handleFirestoreError(toLog, operationType, path)
    }
  }

  companion object {
    const val BOOTSTRAP_ADMIN_EMAIL = "hendikasachio@gmail.com"
    val BOOTSTRAP_ADMIN_EMAILS = setOf(
      "hendikasachio@gmail.com",
      "tria.hendika46@admin.smp.belajar.id"
    )
    private const val OFFLINE_WRITE_WAIT_MS = 750L
  }
}
