package com.example.ui.admin

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.ActivityLog
import com.example.data.model.AdminUser
import com.example.data.model.Announcement
import com.example.data.model.AppSettings
import com.example.data.model.CashExpense
import com.example.data.model.CashIncome
import com.example.data.model.Customer
import com.example.data.model.SyncQueueItem
import com.example.data.model.TariffTier
import com.example.data.model.UserProfile
import com.example.domain.TariffCalculator
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusUnpaidText
import com.example.ui.theme.WaterBluePrimary
import com.example.util.ExcelUtils
import com.example.util.ImageUtils
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminFinanceAndSettingsTab(
  isSuperAdmin: Boolean,
  canViewFinance: Boolean,
  canManageCustomers: Boolean,
  currentAdminUid: String,
  appSettings: AppSettings,
  admins: List<AdminUser>,
  customers: List<Customer>,
  userProfiles: List<UserProfile>,
  incomes: List<CashIncome>,
  expenses: List<CashExpense>,
  announcements: List<Announcement>,
  activityLogs: List<ActivityLog>,
  offlineItems: List<SyncQueueItem>,
  onSaveTariffSettings: (List<TariffTier>, Long, String, List<TariffTier>, Long, String) -> Unit,
  onSaveGeneralSettings: (String, String, String, String, String, Int, Long) -> Unit,
  onSaveAdminUser: (String, String, String, String, String, String, String, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
  onDeleteAdminUser: (AdminUser) -> Unit,
  onLinkOrCreateCustomerAccount: (String, String, String, String, String, String, String, String, String) -> Unit,
  onAddIncome: (Long, String, String) -> Unit,
  onDeleteIncome: (String) -> Unit,
  onAddExpense: (String, Long, String, String, String) -> Unit,
  onDeleteExpense: (String) -> Unit,
  onSaveAnnouncement: (String, String, String) -> Unit,
  onToggleAnnouncement: (Announcement, Boolean) -> Unit,
  onDeleteAnnouncement: (String) -> Unit,
  onExportBackupJson: ((File) -> Unit) -> Unit,
  onResolveOfflineSync: (String) -> Unit,
  onDismissOfflineSync: (String) -> Unit,
  onPreviewPelanggan: () -> Unit
) {
  val context = LocalContext.current
  var selectedSection by remember { mutableStateOf("tarif") }

  val sections = buildList {
    add("tarif" to "Pengaturan Tarif")
    if (canViewFinance) add("kas" to "Kas Masuk/Keluar")
    if (isSuperAdmin || canManageCustomers) add("akun" to "Pengaturan Akun")
    add("pengumuman" to "Pengumuman")
    add("sistem" to "Pengaturan & Log")
  }

  Column(modifier = Modifier.fillMaxSize()) {
    LazyRow(
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      items(sections) { (key, label) ->
        FilterChip(
          selected = selectedSection == key,
          onClick = { selectedSection = key },
          label = { Text(label) }
        )
      }
    }

    when (selectedSection) {
      "tarif" -> AdminTariffSettingsSection(
        isSuperAdmin = isSuperAdmin,
        appSettings = appSettings,
        onSaveTariffSettings = onSaveTariffSettings
      )
      "kas" -> FinanceCashSection(
        isSuperAdmin = isSuperAdmin,
        appSettings = appSettings,
        incomes = incomes,
        expenses = expenses,
        onAddIncome = onAddIncome,
        onDeleteIncome = onDeleteIncome,
        onAddExpense = onAddExpense,
        onDeleteExpense = onDeleteExpense
      )
      "akun" -> AdminAccountSettingsSection(
        isSuperAdmin = isSuperAdmin,
        currentAdminUid = currentAdminUid,
        admins = admins,
        customers = customers,
        userProfiles = userProfiles,
        activityLogs = activityLogs,
        onSaveAdminUser = onSaveAdminUser,
        onDeleteAdminUser = onDeleteAdminUser,
        onLinkOrCreateCustomerAccount = onLinkOrCreateCustomerAccount
      )
      "pengumuman" -> AnnouncementsSection(
        announcements = announcements,
        onSaveAnnouncement = onSaveAnnouncement,
        onToggleAnnouncement = onToggleAnnouncement,
        onDeleteAnnouncement = onDeleteAnnouncement
      )
      else -> GeneralAndSystemSection(
        isSuperAdmin = isSuperAdmin,
        appSettings = appSettings,
        activityLogs = activityLogs,
        offlineItems = offlineItems,
        onSaveGeneralSettings = onSaveGeneralSettings,
        onExportBackupJson = {
          onExportBackupJson { file ->
            ExcelUtils.shareFile(context, file, "application/json", "Backup Data PAMSIMAS Weru Maju")
          }
        },
        onResolveOfflineSync = onResolveOfflineSync,
        onDismissOfflineSync = onDismissOfflineSync,
        onPreviewPelanggan = onPreviewPelanggan
      )
    }
  }
}



@Composable
private fun FinanceCashSection(
  isSuperAdmin: Boolean,
  appSettings: AppSettings,
  incomes: List<CashIncome>,
  expenses: List<CashExpense>,
  onAddIncome: (Long, String, String) -> Unit,
  onDeleteIncome: (String) -> Unit,
  onAddExpense: (String, Long, String, String, String) -> Unit,
  onDeleteExpense: (String) -> Unit
) {
  val context = LocalContext.current
  val totalIn = incomes.sumOf { it.nominal }
  val totalOut = expenses.sumOf { it.nominal }
  val saldoAkhir = appSettings.saldoAwal + totalIn - totalOut

  var showAddIncome by remember { mutableStateOf(false) }
  var showAddExpense by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = WaterBluePrimary)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Ringkasan Saldo Kas PAMSIMAS", style = MaterialTheme.typography.titleMedium)
          }
          FinanceRow("Saldo Awal", TariffCalculator.formatRupiah(appSettings.saldoAwal))
          FinanceRow("Total Pemasukan", TariffCalculator.formatRupiah(totalIn))
          FinanceRow("Total Pengeluaran", TariffCalculator.formatRupiah(totalOut))
          HorizontalDivider()
          FinanceRow("SALDO KAS AKHIR", TariffCalculator.formatRupiah(saldoAkhir))
          if (isSuperAdmin) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = { showAddIncome = true },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Pemasukan")
              }
              Button(
                onClick = { showAddExpense = true },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Pengeluaran")
              }
            }
          }
        }
      }
    }

    item { Text("Riwayat Pemasukan Kas (${incomes.size})", style = MaterialTheme.typography.titleMedium) }
    items(incomes.take(30), key = { it.id }) { inc ->
      Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text(inc.keterangan.ifBlank { inc.customerNama }, style = MaterialTheme.typography.titleSmall)
            Text("${inc.tanggal} • ${inc.sumber} • ${inc.dicatatOlehNama}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text(TariffCalculator.formatRupiah(inc.nominal), style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono), color = StatusPaidText)
          if (isSuperAdmin && inc.sumber != "tagihan_air") {
            IconButton(onClick = { onDeleteIncome(inc.id) }) {
              Icon(Icons.Rounded.Delete, contentDescription = "Hapus pemasukan", tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    }

    if (isSuperAdmin) {
      item { Text("Riwayat Pengeluaran Kas (${expenses.size})", style = MaterialTheme.typography.titleMedium) }
      items(expenses.take(30), key = { it.id }) { exp ->
        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("[${exp.kategori}] ${exp.keterangan}", style = MaterialTheme.typography.titleSmall)
              Text("${exp.tanggal} • Oleh: ${exp.dicatatOlehNama}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("-${TariffCalculator.formatRupiah(exp.nominal)}", style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono), color = StatusUnpaidText)
            IconButton(onClick = { onDeleteExpense(exp.id) }) {
              Icon(Icons.Rounded.Delete, contentDescription = "Hapus pengeluaran", tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    }
  }

  if (showAddIncome) {
    var nominalText by remember { mutableStateOf("") }
    var tanggal by remember { mutableStateOf(TariffCalculator.currentIsoDate()) }
    var keterangan by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showAddIncome = false },
      title = { Text("Catat Pemasukan Lainnya") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = nominalText, onValueChange = { nominalText = it.filter { c -> c.isDigit() } }, label = { Text("Nominal (Rp) *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
          OutlinedTextField(value = tanggal, onValueChange = { tanggal = it }, label = { Text("Tanggal (YYYY-MM-DD)") }, singleLine = true)
          OutlinedTextField(value = keterangan, onValueChange = { keterangan = it }, label = { Text("Sumber / Keterangan *") }, singleLine = true)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onAddIncome(nominalText.toLongOrNull() ?: 0L, tanggal, keterangan)
            showAddIncome = false
          },
          enabled = (nominalText.toLongOrNull() ?: 0L) > 0L && keterangan.isNotBlank()
        ) { Text("Simpan") }
      },
      dismissButton = { TextButton(onClick = { showAddIncome = false }) { Text("Batal") } }
    )
  }

  if (showAddExpense) {
    var kategori by remember { mutableStateOf("operasional") }
    var nominalText by remember { mutableStateOf("") }
    var tanggal by remember { mutableStateOf(TariffCalculator.currentIsoDate()) }
    var keterangan by remember { mutableStateOf("") }
    var buktiBase64 by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) buktiBase64 = ImageUtils.encodeUriToBase64Jpeg(context, uri) ?: ""
    }

    AlertDialog(
      onDismissRequest = { showAddExpense = false },
      title = { Text("Catat Pengeluaran Kas") },
      text = {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val cats = listOf("operasional" to "Operasional", "perawatan" to "Perawatan", "perlengkapan" to "Perlengkapan", "gaji_petugas" to "Gaji Petugas", "lainnya" to "Lainnya")
            items(cats) { (k, l) -> FilterChip(selected = kategori == k, onClick = { kategori = k }, label = { Text(l) }) }
          }
          OutlinedTextField(value = nominalText, onValueChange = { nominalText = it.filter { c -> c.isDigit() } }, label = { Text("Nominal (Rp) *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
          OutlinedTextField(value = tanggal, onValueChange = { tanggal = it }, label = { Text("Tanggal (YYYY-MM-DD)") }, singleLine = true)
          OutlinedTextField(value = keterangan, onValueChange = { keterangan = it }, label = { Text("Keterangan Pengeluaran *") }, singleLine = true)
          OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (buktiBase64.isBlank()) "Lampirkan Foto Nota (Opsional)" else "Foto Nota Terlampir")
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onAddExpense(kategori, nominalText.toLongOrNull() ?: 0L, tanggal, keterangan, buktiBase64)
            showAddExpense = false
          },
          enabled = (nominalText.toLongOrNull() ?: 0L) > 0L && keterangan.isNotBlank()
        ) { Text("Simpan") }
      },
      dismissButton = { TextButton(onClick = { showAddExpense = false }) { Text("Batal") } }
    )
  }
}



@Composable
private fun AnnouncementsSection(
  announcements: List<Announcement>,
  onSaveAnnouncement: (String, String, String) -> Unit,
  onToggleAnnouncement: (Announcement, Boolean) -> Unit,
  onDeleteAnnouncement: (String) -> Unit
) {
  var judul by remember { mutableStateOf("") }
  var isi by remember { mutableStateOf("") }
  var prioritas by remember { mutableStateOf("info") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    item {
      Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Campaign, contentDescription = null, tint = WaterBluePrimary)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Buat Pengumuman untuk Pelanggan", style = MaterialTheme.typography.titleMedium)
          }
          OutlinedTextField(value = judul, onValueChange = { judul = it }, label = { Text("Judul Pengumuman *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = isi, onValueChange = { isi = it }, label = { Text("Isi Pengumuman *") }, modifier = Modifier.fillMaxWidth())
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("info" to "Info", "penting" to "Penting", "darurat" to "Darurat").forEach { (k, l) ->
              FilterChip(selected = prioritas == k, onClick = { prioritas = k }, label = { Text(l) })
            }
          }
          Button(
            onClick = {
              onSaveAnnouncement(judul, isi, prioritas)
              judul = ""
              isi = ""
            },
            enabled = judul.trim().length >= 2 && isi.trim().length >= 2,
            modifier = Modifier.fillMaxWidth()
          ) { Text("Terbitkan Pengumuman") }
        }
      }
    }
    items(announcements, key = { it.id }) { ann ->
      Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("[${ann.prioritas.uppercase()}] ${ann.judul}", style = MaterialTheme.typography.titleSmall)
            Text(ann.isi, style = MaterialTheme.typography.bodySmall)
            Text("${ann.tanggal} • ${ann.dibuatOlehNama}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = ann.aktif, onCheckedChange = { onToggleAnnouncement(ann, it) })
          IconButton(onClick = { onDeleteAnnouncement(ann.id) }) {
            Icon(Icons.Rounded.Delete, contentDescription = "Hapus pengumuman", tint = MaterialTheme.colorScheme.error)
          }
        }
      }
    }
  }
}

@Composable
private fun GeneralAndSystemSection(
  isSuperAdmin: Boolean,
  appSettings: AppSettings,
  activityLogs: List<ActivityLog>,
  offlineItems: List<SyncQueueItem>,
  onSaveGeneralSettings: (String, String, String, String, String, Int, Long) -> Unit,
  onExportBackupJson: () -> Unit,
  onResolveOfflineSync: (String) -> Unit,
  onDismissOfflineSync: (String) -> Unit,
  onPreviewPelanggan: () -> Unit
) {
  var namaBank by remember(appSettings) { mutableStateOf(appSettings.namaBank) }
  var nomorRekening by remember(appSettings) { mutableStateOf(appSettings.nomorRekening) }
  var atasNama by remember(appSettings) { mutableStateOf(appSettings.atasNama) }
  var kontakAdmin by remember(appSettings) { mutableStateOf(appSettings.kontakAdmin) }
  var catatanPembayaran by remember(appSettings) { mutableStateOf(appSettings.catatanPembayaran) }
  var jatuhTempoText by remember(appSettings) { mutableStateOf(appSettings.tanggalJatuhTempo.toString()) }
  var saldoAwalText by remember(appSettings) { mutableStateOf(appSettings.saldoAwal.toString()) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = LeafGreenSecondary)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Rekening, Jatuh Tempo & Saldo Awal", style = MaterialTheme.typography.titleMedium)
          }
          OutlinedTextField(value = namaBank, onValueChange = { namaBank = it }, enabled = isSuperAdmin, label = { Text("Nama Bank / E-Wallet") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = nomorRekening, onValueChange = { nomorRekening = it }, enabled = isSuperAdmin, label = { Text("Nomor Rekening") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = atasNama, onValueChange = { atasNama = it }, enabled = isSuperAdmin, label = { Text("Atas Nama") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = kontakAdmin, onValueChange = { kontakAdmin = it }, enabled = isSuperAdmin, label = { Text("Kontak Pengelola (WA)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = jatuhTempoText,
              onValueChange = { jatuhTempoText = it.filter { c -> c.isDigit() } },
              enabled = isSuperAdmin,
              label = { Text("Jatuh Tempo Tgl (1-28)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
            OutlinedTextField(
              value = saldoAwalText,
              onValueChange = { saldoAwalText = it.filter { c -> c.isDigit() } },
              enabled = isSuperAdmin,
              label = { Text("Saldo Awal Kas (Rp)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
          }
          OutlinedTextField(value = catatanPembayaran, onValueChange = { catatanPembayaran = it }, enabled = isSuperAdmin, label = { Text("Catatan Pembayaran Pelanggan") }, modifier = Modifier.fillMaxWidth())
          if (isSuperAdmin) {
            Button(
              onClick = {
                onSaveGeneralSettings(
                  namaBank, nomorRekening, atasNama, kontakAdmin, catatanPembayaran,
                  jatuhTempoText.toIntOrNull() ?: 15,
                  saldoAwalText.toLongOrNull() ?: 0L
                )
              },
              modifier = Modifier.fillMaxWidth(),
              colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
            ) {
              Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Simpan Pengaturan Utama")
            }
          }
        }
      }
    }

    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = onPreviewPelanggan, modifier = Modifier.weight(1f)) {
          Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Pratinjau Pelanggan")
        }
        if (isSuperAdmin) {
          Button(onClick = onExportBackupJson, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = WaterBluePrimary)) {
            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Backup JSON")
          }
        }
      }
    }

    if (offlineItems.isNotEmpty()) {
      item {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.SyncProblem, contentDescription = null, tint = StatusPendingText)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Antrean Offline & Konflik (${offlineItems.size})", style = MaterialTheme.typography.titleMedium)
        }
      }
      items(offlineItems.take(20), key = { it.txId }) { item ->
        Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("[${item.status.uppercase()}] ${item.jenisOperasi}", style = MaterialTheme.typography.titleSmall)
              Text(item.summary, style = MaterialTheme.typography.bodySmall)
              if (item.conflictNote.isNotBlank()) Text(item.conflictNote, style = MaterialTheme.typography.labelSmall, color = StatusUnpaidText)
            }
            TextButton(onClick = { onResolveOfflineSync(item.txId) }) { Text("Selesai") }
            TextButton(onClick = { onDismissOfflineSync(item.txId) }) { Text("Hapus") }
          }
        }
      }
    }

    if (isSuperAdmin && activityLogs.isNotEmpty()) {
      item {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.History, contentDescription = null, tint = WaterBluePrimary)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Riwayat Aktivitas Admin (${activityLogs.size})", style = MaterialTheme.typography.titleMedium)
        }
      }
      items(activityLogs.take(30), key = { it.id.ifBlank { "${it.aksi}_${it.createdAt?.nanoseconds}" } }) { log ->
        Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${log.aksi} • ${log.actorNama} (${log.actorRole})", style = MaterialTheme.typography.titleSmall)
            Text(log.detail, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }
  }
}



@Composable
private fun FinanceRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold))
  }
}
