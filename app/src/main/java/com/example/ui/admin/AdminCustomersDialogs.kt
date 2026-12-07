package com.example.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.Bill
import com.example.data.model.Customer
import com.example.data.model.ImportReport
import com.example.data.model.Payment
import com.example.domain.TariffCalculator
import com.example.ui.components.BillStatusPill
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusUnpaidBg
import com.example.ui.theme.StatusUnpaidText
import com.example.ui.theme.WaterBluePrimary
import com.example.util.ParsedImportPreview

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerFormDialog(
  existing: Customer?,
  canDelete: Boolean,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, String, String, Long, Boolean, String, String) -> Unit,
  onDelete: (Customer) -> Unit
) {
  var nama by remember { mutableStateOf(existing?.nama ?: "") }
  var noMeter by remember { mutableStateOf(existing?.noMeter ?: "") }
  var username by remember {
    mutableStateOf(existing?.username?.ifBlank { TariffCalculator.defaultCustomerUsername(existing.noMeter) } ?: "")
  }
  var usernameManuallyEdited by remember {
    mutableStateOf(existing != null && existing.username.isNotBlank())
  }
  var alamat by remember { mutableStateOf(existing?.alamat ?: "Dusun Weru") }
  var rtRw by remember { mutableStateOf(existing?.rtRw ?: "RT 01 / RW 01") }
  var golongan by remember { mutableStateOf(existing?.golongan?.ifBlank { "rumah_tangga" } ?: "rumah_tangga") }
  var noHp by remember { mutableStateOf(existing?.noHp ?: "") }
  var email by remember { mutableStateOf(existing?.emailPelanggan ?: "") }
  var meterAwalText by remember { mutableStateOf((existing?.meterTerakhir ?: 0L).toString()) }
  var aktif by remember { mutableStateOf(existing?.aktif ?: true) }
  var confirmDelete by remember { mutableStateOf(false) }

  val trimmedEmail = email.trim()
  val isEmailValid = trimmedEmail.isEmpty() ||
    (!trimmedEmail.contains(" ") && trimmedEmail.contains("@") && trimmedEmail.substringAfter("@").contains("."))

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "Tambah Pelanggan Baru" else "Edit Data Pelanggan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = nama,
          onValueChange = { nama = it },
          label = { Text("Nama Lengkap *") },
          placeholder = { Text("Contoh: Samirah") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_name_input")
        )
        OutlinedTextField(
          value = noMeter,
          onValueChange = { input ->
            noMeter = input
            if (existing == null && !usernameManuallyEdited) {
              username = TariffCalculator.defaultCustomerUsername(input)
            }
          },
          label = { Text("No. Pelanggan * (contoh: P01)") },
          placeholder = { Text("P01") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_meter_input")
        )
        OutlinedTextField(
          value = username,
          onValueChange = {
            usernameManuallyEdited = it.isNotBlank()
            username = TariffCalculator.defaultCustomerUsername(it)
          },
          label = { Text("Username Otomatis (contoh: p01)") },
          placeholder = { Text(TariffCalculator.defaultCustomerUsername(noMeter).ifBlank { "p01" }) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_username_input")
        )
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Text(
            text = "Akun otomatis: @${username.ifBlank { TariffCalculator.defaultCustomerUsername(noMeter).ifBlank { "p01" } }} • Role: customer (login Google terverifikasi)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(8.dp)
          )
        }
        OutlinedTextField(
          value = alamat,
          onValueChange = { alamat = it },
          label = { Text("Alamat") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_address_input")
        )
        OutlinedTextField(
          value = rtRw,
          onValueChange = { rtRw = it },
          label = { Text("RT / RW") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_rtrw_input")
        )
        Text("Golongan Tarif:", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            "rumah_tangga" to "Rumah Tangga",
            "usaha" to "Usaha",
            "sosial" to "Sosial",
            "khusus" to "Khusus"
          ).forEach { (key, label) ->
            FilterChip(
              selected = golongan == key,
              onClick = { golongan = key },
              label = { Text(label) }
            )
          }
        }
        OutlinedTextField(
          value = noHp,
          onValueChange = { noHp = it },
          label = { Text("No. HP / WhatsApp") },
          placeholder = { Text("08xxxxxxxxxx") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_phone_input")
        )
        OutlinedTextField(
          value = email,
          onValueChange = { email = it },
          label = { Text("Email Gmail (Opsional, aktivasi otomatis)") },
          placeholder = { Text("contoh: samirah@gmail.com") },
          isError = !isEmailValid,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("customer_email_input")
        )
        if (existing == null) {
          OutlinedTextField(
            value = meterAwalText,
            onValueChange = { meterAwalText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Angka Meter Awal (m³)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text("Status Sambungan Aktif", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = aktif, onCheckedChange = { aktif = it })
          }
          if (canDelete) {
            if (!confirmDelete) {
              TextButton(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
              ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Hapus Pelanggan Ini")
              }
            } else {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { onDelete(existing) },
                  colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                  modifier = Modifier.testTag("dialog_confirm_delete_customer_button")
                ) {
                  Text("Konfirmasi Hapus")
                }
                TextButton(onClick = { confirmDelete = false }) { Text("Batal") }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            nama,
            noMeter,
            alamat,
            rtRw,
            noHp,
            trimmedEmail.lowercase(),
            meterAwalText.toLongOrNull() ?: 0L,
            aktif,
            golongan,
            username.trim().lowercase().ifBlank { noMeter.trim().lowercase() }
          )
        },
        enabled = nama.trim().length >= 2 && noMeter.trim().length >= 2 && isEmailValid,
        colors = ButtonDefaults.buttonColors(containerColor = WaterBluePrimary),
        modifier = Modifier.testTag("save_customer_button")
      ) {
        Text("Simpan")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Batal") }
    }
  )
}

@Composable
fun ImportPreviewDialog(
  preview: ParsedImportPreview,
  isBusy: Boolean,
  onConfirmImport: () -> Unit,
  onDismiss: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pratinjau Impor Data Pelanggan") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Sumber: ${preview.sheetName} • Total ${preview.rows.size} baris",
          style = MaterialTheme.typography.labelLarge
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          StatusBadgeChip("${preview.validCount} Siap Impor", StatusPaidBg, StatusPaidText)
          StatusBadgeChip("${preview.duplicateCount} Lewati/Ada", StatusPendingBg, StatusPendingText)
          if (preview.errorCount > 0) {
            StatusBadgeChip("${preview.errorCount} Error", StatusUnpaidBg, StatusUnpaidText)
          }
        }
        LazyColumn(modifier = Modifier.height(260.dp)) {
          items(preview.rows.take(180)) { row ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${row.noPelanggan} • ${row.nama}",
                  style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                  text = row.alamat,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Text(
                text = row.statusValidasi,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = when (row.statusValidasi) {
                  "OK" -> StatusPaidText
                  "ERROR" -> StatusUnpaidText
                  else -> StatusPendingText
                }
              )
            }
            HorizontalDivider()
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onConfirmImport,
        enabled = !isBusy && preview.validCount > 0,
        colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
      ) {
        Text("Impor ${preview.validCount} Pelanggan ke Firebase")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Batal") }
    }
  )
}

@Composable
fun ImportResultReportDialog(
  report: ImportReport,
  onDismiss: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LeafGreenSecondary)
    },
    title = { Text("Laporan Hasil Impor Pelanggan") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Surface(color = StatusPaidBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "${report.importedCount} Pelanggan Berhasil Dimasukkan",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = StatusPaidText
            )
            Text("Total baris diproses: ${report.totalRows}", style = MaterialTheme.typography.bodySmall)
            Text("Sudah ada / dilewati: ${report.skippedDuplicateCount}", style = MaterialTheme.typography.bodySmall)
            Text("Gagal validasi: ${report.failedCount}", style = MaterialTheme.typography.bodySmall)
          }
        }
        report.details.take(15).forEach { line ->
          Text("• $line", style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(onClick = onDismiss) { Text("Tutup") }
    }
  )
}

@Composable
fun CustomerDetailDialog(
  customer: Customer,
  bills: List<Bill>,
  payments: List<Payment>,
  onDismiss: () -> Unit
) {
  val custBills = remember(bills, customer.id) { bills.filter { it.customerId == customer.id } }
  val custPayments = remember(payments, customer.id) { payments.filter { it.customerId == customer.id } }
  val tunggakan = custBills.filter { !it.isSettled }.sumOf { it.effectiveSisaTagihan }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("${customer.noMeter} • ${customer.nama}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Text("Username: @${customer.username.ifBlank { customer.noMeter.lowercase() }} • Email: ${customer.emailPelanggan.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
        Text("Alamat: ${customer.alamat} (${customer.rtRw})", style = MaterialTheme.typography.bodySmall)
        Text("Golongan: ${customer.golongan} • No. HP: ${customer.noHp.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
        Text("Meter Terakhir: ${customer.meterTerakhir} m³ • Status: ${if (customer.aktif) "Aktif" else "Nonaktif"}", style = MaterialTheme.typography.bodySmall)
        Text(
          text = "Saldo Kredit: ${TariffCalculator.formatRupiah(customer.saldoKredit)}",
          style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
          color = WaterBluePrimary
        )
        Text(
          text = "Total Tunggakan: ${TariffCalculator.formatRupiah(tunggakan)}",
          style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
          color = if (tunggakan > 0L) StatusUnpaidText else StatusPaidText
        )
        HorizontalDivider()
        Text("Riwayat Tagihan (${custBills.size})", style = MaterialTheme.typography.labelLarge)
        if (custBills.isEmpty()) {
          Text("Belum ada tagihan diterbitkan.", style = MaterialTheme.typography.bodySmall)
        } else {
          custBills.take(8).forEach { b ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${TariffCalculator.formatPeriode(b.periode)} (${b.pemakaian} m³)", style = MaterialTheme.typography.bodySmall)
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(TariffCalculator.formatRupiah(b.totalTagihan), style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono))
                BillStatusPill(b.status)
              }
            }
          }
        }
        HorizontalDivider()
        Text("Riwayat Pembayaran (${custPayments.size})", style = MaterialTheme.typography.labelLarge)
        if (custPayments.isEmpty()) {
          Text("Belum ada riwayat pembayaran.", style = MaterialTheme.typography.bodySmall)
        } else {
          custPayments.take(8).forEach { p ->
            Text(
              text = "${p.tanggalBayar.ifBlank { p.periode }} • ${TariffCalculator.formatRupiah(p.jumlahBayar)} (${p.metode}) ${p.nomorKuitansi}",
              style = MaterialTheme.typography.bodySmall
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Tutup") }
    }
  )
}

@Composable
private fun StatusBadgeChip(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
  Surface(color = bg, shape = RoundedCornerShape(50)) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
      color = fg,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    )
  }
}
