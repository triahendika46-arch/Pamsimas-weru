package com.example.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.firebase.FirestoreClientProvider
import com.example.data.repository.PamsimasRepository
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.WaterBlueContainer
import com.example.ui.theme.WaterBluePrimary
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun SelfRegisterCustomerDialog(
  credentialManager: CredentialManager,
  scope: CoroutineScope,
  onSetSelfRegisteringCustomer: (Boolean) -> Unit,
  onSuccessMessage: (String) -> Unit,
  onErrorMessage: (String) -> Unit,
  onDismiss: () -> Unit
) {
  val context = LocalContext.current
  var noMeter by remember { mutableStateOf("") }
  var nama by remember { mutableStateOf("") }
  var username by remember { mutableStateOf("") }
  var alamat by remember { mutableStateOf("Dusun Weru") }
  var rtRw by remember { mutableStateOf("RT 01 / RW 01") }
  var noHp by remember { mutableStateOf("") }
  var submitting by remember { mutableStateOf(false) }

  val cleanMeter = noMeter.trim().uppercase()
  val cleanNama = nama.trim()
  val effectiveUsername = username.trim().lowercase().ifBlank { cleanMeter.lowercase() }
  val isValidForm = cleanMeter.length >= 2 && cleanNama.length >= 2 && effectiveUsername.matches(Regex("^[a-z0-9._\\-]{3,40}$"))

  AlertDialog(
    onDismissRequest = { if (!submitting) onDismiss() },
    icon = {
      Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = WaterBluePrimary)
    },
    title = { Text("Buat Akun Pelanggan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Surface(color = StatusPendingBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top
          ) {
            Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = StatusPendingText, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Pengajuan berstatus MENUNGGU PERSETUJUAN. Pelanggan baru dapat masuk setelah Admin memverifikasi Nomor Pelanggan dan Nama.",
              style = MaterialTheme.typography.bodySmall,
              color = StatusPendingText
            )
          }
        }
        OutlinedTextField(
          value = noMeter,
          onValueChange = {
            noMeter = it
            if (username.isBlank() || username == cleanMeter.lowercase()) {
              username = it.trim().lowercase()
            }
          },
          enabled = !submitting,
          label = { Text("Nomor Pelanggan * (contoh: P01)") },
          placeholder = { Text("P01") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("self_reg_meter_input")
        )
        OutlinedTextField(
          value = nama,
          onValueChange = { nama = it },
          enabled = !submitting,
          label = { Text("Nama Sesuai Data PAMSIMAS *") },
          placeholder = { Text("Contoh: Edi Inoma") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("self_reg_name_input")
        )
        OutlinedTextField(
          value = username,
          onValueChange = { username = it.lowercase().replace(" ", "") },
          enabled = !submitting,
          label = { Text("Username Unik * (huruf kecil/angka)") },
          placeholder = { Text("p01") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("self_reg_username_input")
        )
        OutlinedTextField(
          value = alamat,
          onValueChange = { alamat = it },
          enabled = !submitting,
          label = { Text("Alamat Dusun Weru") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = rtRw,
          onValueChange = { rtRw = it },
          enabled = !submitting,
          label = { Text("RT / RW") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = noHp,
          onValueChange = { noHp = it },
          enabled = !submitting,
          label = { Text("No. HP / WhatsApp (Opsional)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        Text(
          text = "Setelah menekan tombol di bawah, pilih akun Google Anda untuk mengaitkan pengajuan ini dengan aman tanpa kata sandi teks biasa.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          submitting = true
          AuthSessionPrefs.setExplicitlyLoggedOut(context, false)
          onSetSelfRegisteringCustomer(true)
          onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
              scope.launch {
                try {
                  val db = FirestoreClientProvider.getDatabase(context)
                  val repo = PamsimasRepository(db, Firebase.auth)
                  repo.submitCustomerRequest(
                    nama = cleanNama,
                    noMeter = cleanMeter,
                    alamat = alamat,
                    rtRw = rtRw,
                    noHp = noHp,
                    username = effectiveUsername,
                    allowOfflineQueue = false
                  )
                  onSuccessMessage(
                    "Pengajuan akun pelanggan $cleanMeter ($cleanNama, username: $effectiveUsername) berhasil dikirim dengan status MENUNGGU PERSETUJUAN Admin PAMSIMAS Weru Maju.\n\nAnda baru bisa login ke Portal Pelanggan setelah Admin menyetujui permohonan ini."
                  )
                } catch (e: Exception) {
                  onErrorMessage("Gagal mengirim permohonan akun: ${e.localizedMessage ?: "Periksa koneksi internet"}")
                } finally {
                  AuthSessionPrefs.setExplicitlyLoggedOut(context, true)
                  signOutFromApp(credentialManager = credentialManager, scope = scope) {
                    onSetSelfRegisteringCustomer(false)
                    submitting = false
                    onDismiss()
                  }
                }
              }
            },
            onAuthError = { msg ->
              onSetSelfRegisteringCustomer(false)
              submitting = false
              onErrorMessage(msg)
            },
            scope = scope,
            onAuthCancelled = { msg ->
              onSetSelfRegisteringCustomer(false)
              submitting = false
              onErrorMessage(msg)
            }
          )
        },
        enabled = !submitting && isValidForm,
        colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
        modifier = Modifier.testTag("submit_self_register_button")
      ) {
        if (submitting) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Mengajukan...")
        } else {
          Text("Pilih Google & Ajukan")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !submitting) { Text("Batal") }
    }
  )
}

@Composable
fun ForgotPasswordDialog(onDismiss: () -> Unit) {
  val uriHandler = LocalUriHandler.current
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(Icons.Rounded.HelpOutline, contentDescription = null, tint = WaterBluePrimary)
    },
    title = { Text("Lupa Password & Pemulihan Akun") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Surface(color = WaterBlueContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "Autentikasi Aman Google Sign-In",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = WaterBluePrimary
            )
            Text(
              text = "Aplikasi PAMSIMAS WERU MAJU menggunakan Google Sign-In untuk menjaga keamanan akun tanpa menyimpan password di aplikasi.",
              style = MaterialTheme.typography.bodySmall
            )
          }
        }
        Text(
          text = "• Jika lupa password akun Google Anda, klik tombol Pemulihan Akun Google di bawah ini.",
          style = MaterialTheme.typography.bodySmall
        )
        Text(
          text = "• Jika akun Pelanggan atau Admin belum terhubung atau salah email Google, hubungi Admin Super PAMSIMAS Weru Maju untuk menautkan ulang akun.",
          style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(
          onClick = {
            try {
              uriHandler.openUri("https://accounts.google.com/signin/recovery")
            } catch (_: Exception) {
              // Browser unavailable
            }
          },
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(12.dp)
        ) {
          Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Buka Pemulihan Akun Google")
        }
      }
    },
    confirmButton = {
      Button(onClick = onDismiss) { Text("Tutup") }
    }
  )
}

@Composable
fun RegistrationSuccessDialog(
  message: String,
  onDismiss: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LeafGreenSecondary)
    },
    title = { Text("Permohonan Akun Terkirim") },
    text = { Text(message) },
    confirmButton = {
      Button(
        onClick = onDismiss,
        colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
      ) {
        Text("Mengerti")
      }
    }
  )
}
