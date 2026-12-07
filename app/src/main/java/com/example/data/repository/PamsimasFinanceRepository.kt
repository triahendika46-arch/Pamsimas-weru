package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.firebase.FirestoreClientProvider
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.firebase.unwrapFirestoreException
import com.example.data.model.ActivityLog
import com.example.data.model.Announcement
import com.example.data.model.AppSettings
import com.example.data.model.CashExpense
import com.example.data.model.CashIncome
import com.example.data.model.TariffTier
import com.example.data.model.WriteResultStatus
import com.example.domain.TariffCalculator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class PamsimasFinanceRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth
) {
  constructor(context: Context) : this(
    db = FirestoreClientProvider.getDatabase(context),
    auth = Firebase.auth
  )

  private fun requireUserId(): String =
    auth.currentUser?.uid ?: throw IllegalStateException("Pengguna harus masuk terlebih dahulu.")

  private suspend fun <T> executeWrite(
    op: OperationType,
    path: String,
    allowOfflineQueue: Boolean = true,
    taskProvider: () -> com.google.android.gms.tasks.Task<T>
  ): WriteResultStatus {
    return try {
      val task = taskProvider()
      if (allowOfflineQueue) {
        val done = withTimeoutOrNull(750L) {
          task.await()
          true
        }
        if (done == true) WriteResultStatus.SYNCED_ONLINE else WriteResultStatus.QUEUED_OFFLINE
      } else {
        task.await()
        WriteResultStatus.SYNCED_ONLINE
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, op, path)
      throw e
    }
  }

  // --- SETTINGS & TARIFF ---

  fun observeSettings(): Flow<AppSettings> = flow {
    requireUserId()
    val settingsRef = db.collection("settings").document("pamsimas")
    emitAll(
      settingsRef.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          if (snap.exists()) {
            snap.toObject(AppSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              ?: AppSettings()
          } else {
            AppSettings()
          }
        }
        .catch { err ->
          handleStreamError(err, OperationType.GET, settingsRef.path)
          emit(AppSettings())
        }
    )
  }

  suspend fun ensureInitialSettings() {
    val ref = db.collection("settings").document("pamsimas")
    try {
      val snap = withTimeoutOrNull(2500L) { ref.get().await() }
      if (snap == null || !snap.exists()) {
        val legacySnap = withTimeoutOrNull(1500L) {
          db.collection("app_config").document("pamsimas").get().await()
        }
        val legacy = legacySnap?.toObject(AppSettings::class.java)
        val defaultTiers = TariffCalculator.defaultTiers()
        val effectiveStart = "2026-01-01"
        val initial = AppSettings(
          namaAplikasi = "PAMSIMAS WERU MAJU",
          namaPengelola = "HENDIKA WP",
          tarifPerM3 = TariffCalculator.DEFAULT_TARIF_PER_M3,
          biayaTambahan = TariffCalculator.DEFAULT_BIAYA_TAMBAHAN,
          biayaTambahanNolM3 = 0L,
          tariffTiers = defaultTiers,
          tanggalMulaiBerlakuTarif = effectiveStart,
          terapkanBiayaTambahanSemua = false,
          modeBiayaTambahan = "bertingkat",
          batasPemakaianBeban = TariffCalculator.DEFAULT_BATAS_BEBAN_M3,
          periodeMulaiBerlaku = "2026-01",
          riwayatTarif = listOf(
            TariffCalculator.encodeTieredHistoryEntry(
              effectiveDate = effectiveStart,
              biayaNolM3 = 0L,
              tiers = defaultTiers,
              actorNama = "Sistem Awal"
            )
          ),
          tanggalJatuhTempo = TariffCalculator.DEFAULT_JATUH_TEMPO_TANGGAL,
          namaBank = legacy?.namaBank?.ifBlank { "Bank BRI" } ?: "Bank BRI",
          nomorRekening = legacy?.nomorRekening?.ifBlank { "Belum diatur oleh Admin Super" } ?: "Belum diatur oleh Admin Super",
          atasNama = legacy?.atasNama?.ifBlank { "PAMSIMAS WERU MAJU (HENDIKA WP)" } ?: "PAMSIMAS WERU MAJU (HENDIKA WP)",
          kontakAdmin = legacy?.kontakAdmin ?: "-",
          catatanPembayaran = legacy?.catatanPembayaran ?: "Sertakan nomor pelanggan pada berita transfer."
        )
        withTimeoutOrNull(2500L) { ref.set(settingsPayload(initial)).await() }
      } else if (!snap.contains("tariffTiers")) {
        val existing = snap.toObject(AppSettings::class.java) ?: AppSettings()
        val defaultTiers = TariffCalculator.defaultTiers()
        val effectiveStart = existing.tanggalMulaiBerlakuTarif.ifBlank { "2026-01-01" }
        val initialHistory = TariffCalculator.encodeTieredHistoryEntry(
          effectiveDate = effectiveStart,
          biayaNolM3 = 0L,
          tiers = defaultTiers,
          actorNama = "Migrasi Tarif Bertingkat"
        )
        val upgraded = existing.copy(
          tarifPerM3 = TariffCalculator.DEFAULT_TARIF_PER_M3,
          biayaTambahan = TariffCalculator.DEFAULT_BIAYA_TAMBAHAN,
          biayaTambahanNolM3 = 0L,
          tariffTiers = defaultTiers,
          tanggalMulaiBerlakuTarif = effectiveStart,
          terapkanBiayaTambahanSemua = false,
          modeBiayaTambahan = "bertingkat",
          batasPemakaianBeban = TariffCalculator.DEFAULT_BATAS_BEBAN_M3,
          riwayatTarif = (listOf(initialHistory) + existing.riwayatTarif).distinct().take(35)
        )
        withTimeoutOrNull(2500L) { ref.set(settingsPayload(upgraded)).await() }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Non-super admin or offline skips creation gracefully
    }
  }

  suspend fun saveTariffSettings(
    current: AppSettings,
    tiers: List<TariffTier>,
    biayaTambahanNolM3: Long,
    tanggalMulaiBerlakuTarif: String,
    tiersBerikutnya: List<TariffTier>,
    biayaTambahanNolM3Berikutnya: Long,
    tanggalBerikutnyaMulaiBerlaku: String,
    actorNama: String,
    allowOfflineQueue: Boolean = true
  ): WriteResultStatus {
    requireUserId()
    val sortedTiers = tiers.sortedBy { it.minM3 }
    TariffCalculator.validateTiers(sortedTiers)?.let { err ->
      throw IllegalArgumentException(err)
    }
    require(biayaTambahanNolM3 >= 0L) { "Biaya tambahan 0 m³ tidak boleh negatif" }
    val cleanEffectiveDate = tanggalMulaiBerlakuTarif.trim().ifBlank { TariffCalculator.currentIsoDate() }
    val cleanPeriode = if (cleanEffectiveDate.length >= 7) cleanEffectiveDate.take(7) else TariffCalculator.currentPeriode()

    val sortedScheduled = tiersBerikutnya.sortedBy { it.minM3 }
    val cleanScheduledDate = tanggalBerikutnyaMulaiBerlaku.trim()
    if (sortedScheduled.isNotEmpty() && cleanScheduledDate.isNotBlank()) {
      TariffCalculator.validateTiers(sortedScheduled)?.let { err ->
        throw IllegalArgumentException("Jadwal tarif berikutnya: $err")
      }
      require(biayaTambahanNolM3Berikutnya >= 0L) { "Biaya tambahan 0 m³ terjadwal tidak boleh negatif" }
    }

    val newEntry = TariffCalculator.encodeTieredHistoryEntry(
      effectiveDate = cleanEffectiveDate,
      biayaNolM3 = biayaTambahanNolM3,
      tiers = sortedTiers,
      actorNama = actorNama
    )

    val existingActiveSnapshot = if (current.tariffTiers.isNotEmpty()) {
      val prevDate = current.tanggalMulaiBerlakuTarif.ifBlank {
        current.periodeMulaiBerlaku.takeIf { it.length >= 7 }?.let { "$it-01" } ?: "2026-01-01"
      }
      val hasPrev = current.riwayatTarif.any { line ->
        TariffCalculator.parseTariffHistoryLine(line)?.periodeMulai == prevDate
      }
      if (!hasPrev && prevDate != cleanEffectiveDate) {
        TariffCalculator.encodeTieredHistoryEntry(
          effectiveDate = prevDate,
          biayaNolM3 = current.biayaTambahanNolM3,
          tiers = current.tariffTiers,
          actorNama = "Arsip Sebelumnya",
          savedOnDate = prevDate
        )
      } else null
    } else null

    val updatedHistory = (listOfNotNull(newEntry, existingActiveSnapshot) + current.riwayatTarif)
      .distinct()
      .take(35)

    val primary = sortedTiers.first()
    val secondMin = sortedTiers.getOrNull(1)?.minM3 ?: ((primary.maxM3 ?: 7L) + 1L)
    val nextPrimary = sortedScheduled.firstOrNull()
    val nextSettings = current.copy(
      tarifPerM3 = primary.tarifPerM3,
      biayaTambahan = primary.biayaTambahan,
      biayaTambahanNolM3 = biayaTambahanNolM3,
      tariffTiers = sortedTiers,
      tanggalMulaiBerlakuTarif = cleanEffectiveDate,
      tariffTiersBerikutnya = if (cleanScheduledDate.isNotBlank()) sortedScheduled else emptyList(),
      biayaTambahanNolM3Berikutnya = if (cleanScheduledDate.isNotBlank()) biayaTambahanNolM3Berikutnya.coerceAtLeast(0L) else 0L,
      tanggalBerikutnyaMulaiBerlaku = cleanScheduledDate,
      terapkanBiayaTambahanSemua = false,
      modeBiayaTambahan = "bertingkat",
      batasPemakaianBeban = secondMin,
      periodeMulaiBerlaku = cleanPeriode,
      tarifBerikutnyaPerM3 = if (cleanScheduledDate.isNotBlank()) (nextPrimary?.tarifPerM3 ?: 0L) else 0L,
      biayaTambahanBerikutnya = if (cleanScheduledDate.isNotBlank()) (nextPrimary?.biayaTambahan ?: 0L) else 0L,
      modeBiayaTambahanBerikutnya = if (cleanScheduledDate.isNotBlank() && sortedScheduled.isNotEmpty()) "bertingkat" else "",
      periodeBerikutnyaMulaiBerlaku = if (cleanScheduledDate.length >= 7) cleanScheduledDate.take(7) else "",
      riwayatTarif = updatedHistory
    )

    val payload = settingsPayload(nextSettings)
    val ref = db.collection("settings").document("pamsimas")
    val legacyRef = db.collection("app_config").document("pamsimas")
    val batch = db.batch()
    batch.set(ref, payload)
    batch.set(legacyRef, payload)

    val status = executeWrite(OperationType.WRITE, ref.path, allowOfflineQueue) {
      batch.commit()
    }
    val tierSummary = sortedTiers.joinToString("; ") { t ->
      "${TariffCalculator.formatTierRangeLabel(t)}: ${TariffCalculator.formatRupiah(t.tarifPerM3)}/m³ + ${TariffCalculator.formatRupiah(t.biayaTambahan)}"
    }
    logActivity(
      actorNama = actorNama,
      actorRole = "admin_super",
      aksi = "UBAH_TARIF_AIR",
      targetCollection = "settings",
      targetId = "pamsimas",
      detail = "Mulai=$cleanEffectiveDate, 0m3=${TariffCalculator.formatRupiah(biayaTambahanNolM3)}, $tierSummary"
    )
    return status
  }

  suspend fun saveGeneralSettings(
    current: AppSettings,
    namaBank: String,
    nomorRekening: String,
    atasNama: String,
    kontakAdmin: String,
    catatanPembayaran: String,
    tanggalJatuhTempo: Int,
    saldoAwal: Long,
    actorNama: String,
    allowOfflineQueue: Boolean = true
  ): WriteResultStatus {
    requireUserId()
    val nextSettings = current.copy(
      namaBank = namaBank.trim(),
      nomorRekening = nomorRekening.trim(),
      atasNama = atasNama.trim(),
      kontakAdmin = kontakAdmin.trim(),
      catatanPembayaran = catatanPembayaran.trim(),
      tanggalJatuhTempo = tanggalJatuhTempo.coerceIn(1, 28),
      saldoAwal = saldoAwal
    )
    val payload = settingsPayload(nextSettings)
    val ref = db.collection("settings").document("pamsimas")
    val legacyRef = db.collection("app_config").document("pamsimas")
    val batch = db.batch()
    batch.set(ref, payload)
    batch.set(legacyRef, payload)
    val status = executeWrite(OperationType.WRITE, ref.path, allowOfflineQueue) {
      batch.commit()
    }
    logActivity(
      actorNama = actorNama,
      actorRole = "admin_super",
      aksi = "UBAH_PENGATURAN_UMUM",
      targetCollection = "settings",
      targetId = "pamsimas",
      detail = "Bank=$namaBank, JatuhTempo=Tgl ${nextSettings.tanggalJatuhTempo}, SaldoAwal=$saldoAwal"
    )
    return status
  }

  private fun tierToMap(tier: TariffTier): Map<String, Any?> = mapOf(
    "namaGolongan" to tier.namaGolongan.trim().take(40).ifBlank { "Golongan" },
    "minM3" to tier.minM3,
    "maxM3" to tier.maxM3,
    "tarifPerM3" to tier.tarifPerM3,
    "biayaTambahan" to tier.biayaTambahan
  )

  private fun settingsPayload(s: AppSettings): Map<String, Any> {
    val activeTiers = s.tariffTiers.ifEmpty { TariffCalculator.defaultTiers() }
    return mapOf(
      "namaAplikasi" to s.namaAplikasi.ifBlank { "PAMSIMAS WERU MAJU" },
      "namaPengelola" to s.namaPengelola.ifBlank { "HENDIKA WP" },
      "tarifPerM3" to s.tarifPerM3,
      "biayaTambahan" to s.biayaTambahan,
      "biayaTambahanNolM3" to s.biayaTambahanNolM3.coerceAtLeast(0L),
      "tariffTiers" to activeTiers.take(15).map { tierToMap(it) },
      "tanggalMulaiBerlakuTarif" to s.tanggalMulaiBerlakuTarif.ifBlank { "2026-01-01" },
      "tariffTiersBerikutnya" to s.tariffTiersBerikutnya.take(15).map { tierToMap(it) },
      "biayaTambahanNolM3Berikutnya" to s.biayaTambahanNolM3Berikutnya.coerceAtLeast(0L),
      "tanggalBerikutnyaMulaiBerlaku" to s.tanggalBerikutnyaMulaiBerlaku,
      "terapkanBiayaTambahanSemua" to s.terapkanBiayaTambahanSemua,
      "modeBiayaTambahan" to s.modeBiayaTambahan.ifBlank { "bertingkat" },
      "golonganTargetBiaya" to s.golonganTargetBiaya,
      "batasPemakaianBeban" to s.batasPemakaianBeban,
      "periodeMulaiBerlaku" to s.periodeMulaiBerlaku,
      "tarifBerikutnyaPerM3" to s.tarifBerikutnyaPerM3,
      "biayaTambahanBerikutnya" to s.biayaTambahanBerikutnya,
      "modeBiayaTambahanBerikutnya" to s.modeBiayaTambahanBerikutnya,
      "golonganTargetBerikutnya" to s.golonganTargetBerikutnya,
      "periodeBerikutnyaMulaiBerlaku" to s.periodeBerikutnyaMulaiBerlaku,
      "riwayatTarif" to s.riwayatTarif.take(40).map { it.take(590) },
      "tanggalJatuhTempo" to s.tanggalJatuhTempo.coerceIn(1, 28),
      "saldoAwal" to s.saldoAwal,
      "namaBank" to s.namaBank,
      "nomorRekening" to s.nomorRekening,
      "atasNama" to s.atasNama,
      "kontakAdmin" to s.kontakAdmin,
      "catatanPembayaran" to s.catatanPembayaran,
      "lastBackupInfo" to s.lastBackupInfo,
      "updatedAt" to FieldValue.serverTimestamp()
    )
  }

  // --- INCOMES & EXPENSES (KEUANGAN) ---

  fun observeIncomes(): Flow<List<CashIncome>> = flow {
    requireUserId()
    val path = "incomes"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(CashIncome::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { err ->
          handleStreamError(err, OperationType.LIST, path)
          throw err
        }
    )
  }

  fun observeExpenses(): Flow<List<CashExpense>> = flow {
    requireUserId()
    val path = "expenses"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(CashExpense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { err ->
          handleStreamError(err, OperationType.LIST, path)
          throw err
        }
    )
  }

  suspend fun addManualIncome(
    nominal: Long,
    tanggal: String,
    keterangan: String,
    actorNama: String,
    allowOfflineQueue: Boolean = true
  ): WriteResultStatus {
    val uid = requireUserId()
    require(nominal > 0L) { "Nominal pemasukan harus > 0" }
    require(keterangan.isNotBlank()) { "Keterangan wajib diisi" }
    val cleanDate = tanggal.trim().ifBlank { TariffCalculator.currentIsoDate() }
    val periode = if (cleanDate.length >= 7 && cleanDate[4] == '-') cleanDate.take(7) else TariffCalculator.currentPeriode()
    val ref = db.collection("incomes").document()
    val payload = mapOf(
      "sumber" to "lainnya",
      "paymentId" to "",
      "billId" to "",
      "customerId" to "",
      "customerNama" to "",
      "nominal" to nominal,
      "tanggal" to cleanDate,
      "periode" to periode,
      "keterangan" to keterangan.trim().take(240),
      "dicatatOlehUid" to uid,
      "dicatatOlehNama" to actorNama.trim().ifBlank { "Admin Super" },
      "createdAt" to FieldValue.serverTimestamp(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val status = executeWrite(OperationType.CREATE, ref.path, allowOfflineQueue) { ref.set(payload) }
    logActivity(
      actorNama = actorNama,
      actorRole = "admin_super",
      aksi = "TAMBAH_PEMASUKAN",
      targetCollection = "incomes",
      targetId = ref.id,
      detail = "${TariffCalculator.formatRupiah(nominal)} - $keterangan"
    )
    return status
  }

  suspend fun deleteIncome(incomeId: String, actorNama: String): WriteResultStatus {
    requireUserId()
    val ref = db.collection("incomes").document(incomeId)
    val status = executeWrite(OperationType.DELETE, ref.path, true) { ref.delete() }
    logActivity(actorNama, "admin_super", "HAPUS_PEMASUKAN", "incomes", incomeId, "Hapus pemasukan ID $incomeId")
    return status
  }

  suspend fun addExpense(
    kategori: String,
    nominal: Long,
    tanggal: String,
    keterangan: String,
    buktiBase64: String,
    actorNama: String,
    allowOfflineQueue: Boolean = true
  ): WriteResultStatus {
    val uid = requireUserId()
    require(nominal > 0L) { "Nominal pengeluaran harus > 0" }
    require(keterangan.isNotBlank()) { "Keterangan pengeluaran wajib diisi" }
    val cleanDate = tanggal.trim().ifBlank { TariffCalculator.currentIsoDate() }
    val periode = if (cleanDate.length >= 7 && cleanDate[4] == '-') cleanDate.take(7) else TariffCalculator.currentPeriode()
    val ref = db.collection("expenses").document()
    val payload = mapOf(
      "kategori" to kategori,
      "nominal" to nominal,
      "tanggal" to cleanDate,
      "periode" to periode,
      "keterangan" to keterangan.trim().take(240),
      "buktiBase64" to buktiBase64.take(340000),
      "dicatatOlehUid" to uid,
      "dicatatOlehNama" to actorNama.trim().ifBlank { "Admin Super" },
      "createdAt" to FieldValue.serverTimestamp(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    val status = executeWrite(OperationType.CREATE, ref.path, allowOfflineQueue) { ref.set(payload) }
    logActivity(
      actorNama = actorNama,
      actorRole = "admin_super",
      aksi = "TAMBAH_PENGELUARAN",
      targetCollection = "expenses",
      targetId = ref.id,
      detail = "[$kategori] ${TariffCalculator.formatRupiah(nominal)} - $keterangan"
    )
    return status
  }

  suspend fun deleteExpense(expenseId: String, actorNama: String): WriteResultStatus {
    requireUserId()
    val ref = db.collection("expenses").document(expenseId)
    val status = executeWrite(OperationType.DELETE, ref.path, true) { ref.delete() }
    logActivity(actorNama, "admin_super", "HAPUS_PENGELUARAN", "expenses", expenseId, "Hapus pengeluaran ID $expenseId")
    return status
  }

  // --- ANNOUNCEMENTS ---

  fun observeAnnouncements(): Flow<List<Announcement>> = flow {
    requireUserId()
    val path = "announcements"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(Announcement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { err ->
          handleStreamError(err, OperationType.LIST, path)
          emit(emptyList())
        }
    )
  }

  suspend fun saveAnnouncement(
    judul: String,
    isi: String,
    prioritas: String,
    actorNama: String
  ): WriteResultStatus {
    val uid = requireUserId()
    require(judul.trim().length >= 2 && isi.trim().length >= 2) { "Judul dan isi pengumuman wajib diisi" }
    val ref = db.collection("announcements").document()
    val payload = mapOf(
      "judul" to judul.trim().take(95),
      "isi" to isi.trim().take(590),
      "prioritas" to prioritas,
      "aktif" to true,
      "tanggal" to TariffCalculator.currentDateId(),
      "dibuatOlehUid" to uid,
      "dibuatOlehNama" to actorNama.trim().ifBlank { "Admin PAMSIMAS" },
      "createdAt" to FieldValue.serverTimestamp(),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    return executeWrite(OperationType.CREATE, ref.path, true) { ref.set(payload) }
  }

  suspend fun toggleAnnouncementActive(item: Announcement, aktif: Boolean): WriteResultStatus {
    requireUserId()
    val ref = db.collection("announcements").document(item.id)
    val payload = mapOf(
      "judul" to item.judul,
      "isi" to item.isi,
      "prioritas" to item.prioritas,
      "aktif" to aktif,
      "tanggal" to item.tanggal,
      "dibuatOlehUid" to item.dibuatOlehUid,
      "dibuatOlehNama" to item.dibuatOlehNama,
      "createdAt" to (item.createdAt ?: FieldValue.serverTimestamp()),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    return executeWrite(OperationType.UPDATE, ref.path, true) { ref.set(payload) }
  }

  suspend fun deleteAnnouncement(id: String): WriteResultStatus {
    requireUserId()
    val ref = db.collection("announcements").document(id)
    return executeWrite(OperationType.DELETE, ref.path, true) { ref.delete() }
  }

  // --- ACTIVITY LOGS ---

  fun observeActivityLogs(): Flow<List<ActivityLog>> = flow {
    requireUserId()
    val path = "activity_logs"
    emitAll(
      db.collection(path)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(ActivityLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        .catch { err ->
          handleStreamError(err, OperationType.LIST, path)
          emit(emptyList())
        }
    )
  }

  suspend fun logActivity(
    actorNama: String,
    actorRole: String,
    aksi: String,
    targetCollection: String,
    targetId: String,
    detail: String
  ) {
    val user = auth.currentUser ?: return
    val ref = db.collection("activity_logs").document()
    val payload = mapOf(
      "actorUid" to user.uid,
      "actorEmail" to (user.email ?: ""),
      "actorNama" to actorNama.trim().take(75).ifBlank { "Admin" },
      "actorRole" to actorRole.take(28),
      "aksi" to aksi.take(75),
      "targetCollection" to targetCollection.take(45),
      "targetId" to targetId.take(120),
      "detail" to detail.take(380),
      "createdAt" to FieldValue.serverTimestamp()
    )
    try {
      withTimeoutOrNull(800L) { ref.set(payload).await() }
    } catch (_: Exception) {
      // Activity logging must never break primary transaction
    }
  }

  // --- BACKUP & RESTORE JSON ---

  suspend fun buildBackupJson(settings: AppSettings): String {
    requireUserId()
    val collections = listOf("customers", "meter_readings", "bills", "payments", "incomes", "expenses", "announcements")
    val root = JSONObject()
    root.put("application", settings.namaAplikasi)
    root.put("exportedAt", TariffCalculator.currentDateId())
    root.put("exportedAtMillis", System.currentTimeMillis())
    root.put(
      "settings",
      JSONObject().apply {
        put("tarifPerM3", settings.tarifPerM3)
        put("biayaTambahan", settings.biayaTambahan)
        put("modeBiayaTambahan", settings.modeBiayaTambahan)
        put("tanggalJatuhTempo", settings.tanggalJatuhTempo)
        put("saldoAwal", settings.saldoAwal)
        put("namaBank", settings.namaBank)
        put("nomorRekening", settings.nomorRekening)
        put("atasNama", settings.atasNama)
        put("kontakAdmin", settings.kontakAdmin)
      }
    )
    for (col in collections) {
      val snap = try {
        withTimeoutOrNull(4000L) { db.collection(col).get().await() }
      } catch (_: Exception) {
        null
      }
      val arr = JSONArray()
      snap?.documents?.forEach { doc ->
        val obj = JSONObject()
        obj.put("_id", doc.id)
        doc.data?.forEach { (k, v) ->
          when (v) {
            is com.google.firebase.Timestamp -> obj.put(k, v.seconds)
            is List<*> -> obj.put(k, JSONArray(v))
            else -> obj.put(k, v)
          }
        }
        arr.put(obj)
      }
      root.put(col, arr)
    }
    return root.toString(2)
  }

  private fun handleStreamError(error: Throwable, op: OperationType, path: String) {
    val fsErr = error.unwrapFirestoreException()
    if (fsErr == null && error is CancellationException) return
    val toLog = fsErr ?: error
    if (auth.currentUser != null) {
      Log.w("FinanceRepo", "Stream error on $path", toLog)
      handleFirestoreError(toLog, op, path)
    }
  }
}
