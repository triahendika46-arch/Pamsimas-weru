package com.example

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.FirestoreClientProvider
import com.example.data.model.UserRole
import com.example.data.network.ConnectivityObserver
import com.example.data.offline.OfflineSyncStore
import com.example.data.repository.PamsimasFinanceRepository
import com.example.data.repository.PamsimasRepository
import com.example.data.repository.ResolvedSessionAccess
import com.example.ui.admin.AdminPortalScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthSessionPrefs
import com.example.ui.auth.signOutFromApp
import com.example.ui.pelanggan.PelangganPortalScreen
import com.example.ui.theme.PamsimasWeruTheme
import com.example.ui.viewmodel.AdminViewModel
import com.example.ui.viewmodel.PelangganViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      PamsimasWeruTheme {
        PamsimasAppNavigation()
      }
    }
  }
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
  val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
    trySend(firebaseAuth.currentUser)
  }
  addAuthStateListener(listener)
  awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun PamsimasAppNavigation(auth: FirebaseAuth = Firebase.auth) {
  val context = LocalContext.current
  val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
  val user = currentUser
  var selectedLoginRole by rememberSaveable {
    mutableStateOf(AuthSessionPrefs.getLastLoginRole(context))
  }
  var isSelfRegisteringCustomer by rememberSaveable { mutableStateOf(false) }
  var authFeedbackMessage by rememberSaveable { mutableStateOf<String?>(null) }
  var authSuccessMessage by rememberSaveable { mutableStateOf<String?>(null) }

  if (user == null) {
    AuthScreen(
      externalErrorMessage = authFeedbackMessage,
      externalSuccessMessage = authSuccessMessage,
      onClearExternalError = { authFeedbackMessage = null },
      onClearExternalSuccess = { authSuccessMessage = null },
      onReportExternalError = { msg -> authFeedbackMessage = msg },
      onReportExternalSuccess = { msg -> authSuccessMessage = msg },
      selectedLoginRole = selectedLoginRole,
      onSelectLoginRole = { role ->
        selectedLoginRole = role
        AuthSessionPrefs.setLastLoginRole(context, role)
      },
      onSetSelfRegisteringCustomer = { registering -> isSelfRegisteringCustomer = registering },
      onAuthSuccess = { /* AuthStateListener drives navigation */ }
    )
  } else {
    key(user.uid) {
      val resolvedEmail = user.email?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { it.email?.takeIf { e -> e.isNotBlank() } }
      AuthenticatedRoleRouter(
        userUid = user.uid,
        userEmail = resolvedEmail,
        userName = user.displayName,
        selectedLoginRole = selectedLoginRole,
        isSelfRegisteringCustomer = isSelfRegisteringCustomer,
        onRejectToAuth = { message ->
          authFeedbackMessage = message
        },
        onResetLoginMode = {
          selectedLoginRole = "pelanggan"
          AuthSessionPrefs.setLastLoginRole(context, "pelanggan")
          isSelfRegisteringCustomer = false
        }
      )
    }
  }
}

@Composable
private fun AuthenticatedRoleRouter(
  userUid: String,
  userEmail: String?,
  userName: String?,
  selectedLoginRole: String,
  isSelfRegisteringCustomer: Boolean,
  onRejectToAuth: (String) -> Unit,
  onResetLoginMode: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember { CredentialManager.create(context) }

  var resolvedAccess by remember(userUid) { mutableStateOf<ResolvedSessionAccess?>(null) }
  var previewAsPelanggan by rememberSaveable(userUid) { mutableStateOf(false) }

  LaunchedEffect(userUid, isSelfRegisteringCustomer) {
    if (isSelfRegisteringCustomer || resolvedAccess != null) return@LaunchedEffect
    if (AuthSessionPrefs.isExplicitlyLoggedOut(context)) {
      Log.i("AdminAuth", "Explicit logout flag active; clearing lingering session before AuthScreen")
      signOutFromApp(credentialManager = credentialManager, scope = scope)
      return@LaunchedEffect
    }
    val cleanEmail = userEmail?.trim()?.lowercase()
    Log.i(
      "AdminAuth",
      "AuthenticatedRoleRouter verifying role: uid=$userUid, email=$cleanEmail, selectedLoginRole=$selectedLoginRole"
    )
    val db = FirestoreClientProvider.getDatabase(context)
    val repo = PamsimasRepository(db, Firebase.auth)
    val access = try {
      repo.resolveCurrentUserAccess()
    } catch (e: Exception) {
      Log.e("AdminAuth", "Error resolving access for uid=$userUid, email=$cleanEmail", e)
      val isBootstrap = cleanEmail in PamsimasRepository.BOOTSTRAP_ADMIN_EMAILS
      ResolvedSessionAccess(
        role = if (isBootstrap) UserRole.ADMIN_SUPER else UserRole.PELANGGAN
      )
    }

    fun rejectSession(msg: String) {
      AuthSessionPrefs.setExplicitlyLoggedOut(context, true)
      onRejectToAuth(msg)
      signOutFromApp(credentialManager = credentialManager, scope = scope)
    }

    if (access.isDeactivatedAdmin) {
      val msg = "Akun Admin ${cleanEmail ?: userUid} sedang dinonaktifkan oleh Admin Super."
      Log.w("AdminAuth", msg)
      Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
      rejectSession(msg)
      return@LaunchedEffect
    }

    val isSuper = access.role == UserRole.ADMIN_SUPER
    val isAdminRole = isSuper || access.role == UserRole.ADMIN

    when (selectedLoginRole) {
      "admin_super" -> {
        if (!isSuper) {
          val msg = "Akun ${cleanEmail ?: "(tanpa email)"} bukan Admin Super terdaftar."
          Log.w("AdminAuth", "Non-super-admin attempted Admin Super login: email=$cleanEmail, uid=$userUid")
          Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
          rejectSession(msg)
          return@LaunchedEffect
        }
        Log.i("AdminAuth", "Admin Super confirmed for $cleanEmail ($userUid)")
        AuthSessionPrefs.setExplicitlyLoggedOut(context, false)
        AuthSessionPrefs.setLastLoginRole(context, "admin_super")
        resolvedAccess = access
      }
      "admin" -> {
        if (!isAdminRole) {
          val msg = "Akun ${cleanEmail ?: "(tanpa email)"} bukan Admin terdaftar. Pilih Login Pelanggan atau ajukan akun."
          Log.w("AdminAuth", "Non-admin attempted Admin login: email=$cleanEmail, uid=$userUid")
          Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
          rejectSession(msg)
          return@LaunchedEffect
        }
        Log.i("AdminAuth", "Role ${access.role.key} confirmed for $cleanEmail ($userUid)")
        AuthSessionPrefs.setExplicitlyLoggedOut(context, false)
        AuthSessionPrefs.setLastLoginRole(context, access.role.key)
        resolvedAccess = access
      }
      else -> {
        if (isAdminRole) {
          // Remembered session or admin choosing Pelanggan routes straight to Admin Dashboard
          Log.i("AdminAuth", "Admin session routed for $cleanEmail ($userUid)")
          AuthSessionPrefs.setExplicitlyLoggedOut(context, false)
          AuthSessionPrefs.setLastLoginRole(context, access.role.key)
          resolvedAccess = access
        } else {
          when {
            access.isDeactivatedCustomer -> {
              val msg = "Akun pelanggan ${cleanEmail ?: userUid} sedang dinonaktifkan oleh Admin PAMSIMAS."
              Log.w("AdminAuth", msg)
              Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
              rejectSession(msg)
            }
            access.isPendingCustomerApproval -> {
              val msg = "Akun Anda masih berstatus MENUNGGU PERSETUJUAN Admin PAMSIMAS Weru Maju."
              Log.w("AdminAuth", msg)
              Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
              rejectSession(msg)
            }
            access.isRejectedCustomerRequest -> {
              val msg = "Pengajuan akun Anda ditolak Admin: ${access.rejectionReason}. Gunakan tombol BUAT AKUN PELANGGAN untuk mengajukan ulang."
              Log.w("AdminAuth", msg)
              Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
              rejectSession(msg)
            }
            !access.hasLinkedCustomerAccount -> {
              val msg = "Akun Google ${cleanEmail ?: ""} belum terdaftar sebagai Pelanggan PAMSIMAS. Gunakan tombol BUAT AKUN PELANGGAN terlebih dahulu."
              Log.w("AdminAuth", msg)
              Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
              rejectSession(msg)
            }
            else -> {
              Log.i("AdminAuth", "Pelanggan role confirmed for $cleanEmail ($userUid)")
              AuthSessionPrefs.setExplicitlyLoggedOut(context, false)
              AuthSessionPrefs.setLastLoginRole(context, "pelanggan")
              resolvedAccess = access
            }
          }
        }
      }
    }
  }

  val confirmedAccess = resolvedAccess
  LaunchedEffect(userUid, confirmedAccess?.role) {
    val active = confirmedAccess ?: return@LaunchedEffect
    val cleanEmail = userEmail?.trim()?.lowercase()
    val isBootstrap = cleanEmail in PamsimasRepository.BOOTSTRAP_ADMIN_EMAILS
    val isAdminRole = active.role == UserRole.ADMIN_SUPER || active.role == UserRole.ADMIN
    val db = FirestoreClientProvider.getDatabase(context)
    val repo = PamsimasRepository(db, Firebase.auth)
    repo.observeMyActiveAccountStatus(
      uid = userUid,
      isAdmin = isAdminRole,
      isBootstrapSuperAdmin = isBootstrap
    ).collect { stillActive ->
      if (!stillActive) {
        val msg = "Sesi dihentikan: akun Anda telah dinonaktifkan oleh Admin PAMSIMAS."
        Log.w("AdminAuth", "Revoking active session for deactivated user uid=$userUid")
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        AuthSessionPrefs.setExplicitlyLoggedOut(context, true)
        onResetLoginMode()
        onRejectToAuth(msg)
        signOutFromApp(credentialManager = credentialManager, scope = scope)
      }
    }
  }

  val onSignOut: () -> Unit = {
    AuthSessionPrefs.setExplicitlyLoggedOut(context, true)
    onResetLoginMode()
    signOutFromApp(credentialManager = credentialManager, scope = scope)
  }

  val access = resolvedAccess
  val activeRole = if (isSelfRegisteringCustomer || access == null) null else access.role
  if (activeRole == null || access == null) {
    Scaffold { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = if (isSelfRegisteringCustomer) {
            "Mengirim permohonan akun pelanggan..."
          } else {
            "Memuat akses PAMSIMAS WERU MAJU..."
          },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  } else when (activeRole) {
    UserRole.ADMIN_SUPER, UserRole.ADMIN -> {
      if (previewAsPelanggan) {
        BackHandler { previewAsPelanggan = false }
        val pelangganVm: PelangganViewModel = viewModel(
          key = "preview_$userUid",
          factory = viewModelFactory {
            initializer {
              val app = checkNotNull(this[APPLICATION_KEY])
              val db = FirestoreClientProvider.getDatabase(app)
              PelangganViewModel(
                repository = PamsimasRepository(db, Firebase.auth),
                financeRepository = PamsimasFinanceRepository(db, Firebase.auth),
                connectivityObserver = ConnectivityObserver(app),
                currentUserId = userUid,
                currentUserEmail = userEmail,
                currentUserName = userName,
                isAdminPreview = true
              )
            }
          }
        )
        PelangganPortalScreen(
          viewModel = pelangganVm,
          isAdminPreview = true,
          onExitPreview = { previewAsPelanggan = false },
          onSignOut = onSignOut
        )
      } else {
        val adminVm: AdminViewModel = viewModel(
          key = "admin_${userUid}_${access.role.key}",
          factory = viewModelFactory {
            initializer {
              val app = checkNotNull(this[APPLICATION_KEY])
              val db = FirestoreClientProvider.getDatabase(app)
              val syncStore = OfflineSyncStore(app)
              val adminDisplayName = access.adminProfile?.nama?.ifBlank { null }
                ?: userName?.ifBlank { null }
                ?: "Hendika WP"
              AdminViewModel(
                repository = PamsimasRepository(db, Firebase.auth, syncStore),
                financeRepository = PamsimasFinanceRepository(db, Firebase.auth),
                offlineSyncStore = syncStore,
                connectivityObserver = ConnectivityObserver(app),
                appContext = app,
                currentAdminName = adminDisplayName,
                currentAdminRole = access.role,
                currentAdminProfile = access.adminProfile
              )
            }
          }
        )
        AdminPortalScreen(
          viewModel = adminVm,
          onSignOut = onSignOut,
          onPreviewPelanggan = { previewAsPelanggan = true }
        )
      }
    }
    UserRole.PELANGGAN -> {
      val pelangganVm: PelangganViewModel = viewModel(
        key = "pelanggan_$userUid",
        factory = viewModelFactory {
          initializer {
            val app = checkNotNull(this[APPLICATION_KEY])
            val db = FirestoreClientProvider.getDatabase(app)
            PelangganViewModel(
              repository = PamsimasRepository(db, Firebase.auth),
              financeRepository = PamsimasFinanceRepository(db, Firebase.auth),
              connectivityObserver = ConnectivityObserver(app),
              currentUserId = userUid,
              currentUserEmail = userEmail,
              currentUserName = userName,
              isAdminPreview = false
            )
          }
        }
      )
      PelangganPortalScreen(
        viewModel = pelangganVm,
        isAdminPreview = false,
        onSignOut = onSignOut
      )
    }
  }
}
