package com.example.ui.admin

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.CashExpense
import com.example.data.model.CashIncome
import com.example.data.model.Customer
import com.example.data.model.CustomerRequest
import com.example.data.model.MeterReading
import com.example.data.model.Payment
import com.example.data.model.UserRole
import com.example.domain.TariffCalculator
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.PamsimasHeroHeader
import com.example.ui.components.StatMetricCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusUnpaidBg
import com.example.ui.theme.StatusUnpaidText
import com.example.ui.theme.WaterBluePrimary
import com.example.util.ExcelUtils
import com.example.util.PdfUtils
import kotlin.math.max

@Composable
fun AdminDashboardTab(
  adminRole: UserRole,
  appSettings: AppSettings,
  customers: List<Customer>,
  readings: List<MeterReading>,
  bills: List<Bill>,
  payments: List<Payment>,
  incomes: List<CashIncome>,
  expenses: List<CashExpense>,
  requests: List<CustomerRequest>,
  onNavigateTab: (Int) -> Unit,
  onNavigateMeterSubTab: (Int) -> Unit,
  onApproveRequest: (CustomerRequest, Customer?) -> Unit,
  onRejectRequest: (CustomerRequest, String) -> Unit,
  onQuickVerifyBill: (Bill, Payment?) -> Unit
) {
  var selectedPeriod by remember { mutableStateOf(TariffCalculator.currentPeriode()) }
  val activeCustomersCount = customers.count { it.aktif }
  val inactiveCustomersCount = customers.count { !it.aktif }
  val monthlyReadings = readings.filter { it.periode == selectedPeriod }
  val monthlyUsageM3 = monthlyReadings.sumOf { it.pemakaian }
  val monthlyBills = bills.filter { it.periode == selectedPeriod }
  val monthlyBilledTotal = monthlyBills.sumOf { it.totalTagihan }
  val monthlyPaidTotal = monthlyBills.sumOf { if (it.isSettled) it.totalTagihan else it.jumlahDibayar }
  val monthlyUnpaidTotal = (monthlyBilledTotal - monthlyPaidTotal).coerceAtLeast(0L)
  val totalAllArrears = bills.filter { !it.isSettled }.sumOf { it.effectiveSisaTagihan }

  val monthlyIncomesTotal = incomes.filter { it.periode == selectedPeriod }.sumOf { it.nominal }
  val monthlyExpensesTotal = expenses.filter { it.periode == selectedPeriod }.sumOf { it.nominal }
  val totalCashBalance = appSettings.saldoAwal + incomes.sumOf { it.nominal } - expenses.sumOf { it.nominal }
  val paidCustomerCount = monthlyBills.count { it.isSettled }
  val unpaidCustomerCount = monthlyBills.count { !it.isSettled }

  val pendingVerifyBills = bills.filter { it.status == "menunggu_verifikasi" }
  val pendingRequests = requests.filter { it.status == "menunggu" }
  val effectiveTierSet = TariffCalculator.resolveEffectiveTierSet(appSettings, selectedPeriod)
  val tierSummary = effectiveTierSet.tiers.joinToString(" • ") { tier ->
    val range = if (tier.maxM3 == null) "≥${tier.minM3}" else "${tier.minM3}–${tier.maxM3}"
    "${tier.namaGolongan} ($range m³): ${TariffCalculator.formatRupiah(tier.tarifPerM3)}/m³ + ${TariffCalculator.formatRupiah(tier.biayaTambahan)}"
  }

  var linkingRequest by remember { mutableStateOf<CustomerRequest?>(null) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      PamsimasHeroHeader(
        title = "PAMSIMAS WERU MAJU",
        subtitle = "Pengelolaan Air Bersih • By ${appSettings.namaPengelola}",
        badgeText = if (adminRole == UserRole.ADMIN_SUPER) "ADMIN SUPER" else "ADMIN"
      ) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
          text = "Tarif Berlaku (${effectiveTierSet.effectiveDate.ifBlank { selectedPeriod }}): $tierSummary",
          style = MaterialTheme.typography.labelMedium,
          color = Color.White
        )
        Text(
          text = "Jatuh Tempo: Tanggal ${appSettings.tanggalJatuhTempo} setiap bulan",
          style = MaterialTheme.typography.bodySmall,
          color = Color.White.copy(alpha = 0.88f)
        )
      }
    }

    item {
      Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          IconButton(onClick = { selectedPeriod = shiftPeriode(selectedPeriod, -1) }) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Bulan sebelumnya")
          }
          Text(
            text = "Periode: ${TariffCalculator.formatPeriode(selectedPeriod)}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
          )
          IconButton(onClick = { selectedPeriod = shiftPeriode(selectedPeriod, 1) }) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Bulan berikutnya")
          }
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatMetricCard(
          label = "Pelanggan (${activeCustomersCount} Aktif / ${inactiveCustomersCount} Non)",
          value = "${customers.size} Pelanggan",
          icon = Icons.Rounded.Group,
          accentColor = WaterBluePrimary,
          modifier = Modifier.weight(1f)
        )
        StatMetricCard(
          label = "Pemakaian (${TariffCalculator.formatPeriode(selectedPeriod)})",
          value = "$monthlyUsageM3 m³",
          icon = Icons.Rounded.WaterDrop,
          accentColor = LeafGreenSecondary,
          modifier = Modifier.weight(1f)
        )
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatMetricCard(
          label = "Tagihan Bulan Ini ($paidCustomerCount Lunas / $unpaidCustomerCount Belum)",
          value = TariffCalculator.formatRupiah(monthlyBilledTotal),
          icon = Icons.Rounded.ReceiptLong,
          accentColor = WaterBluePrimary,
          modifier = Modifier.weight(1f)
        )
        StatMetricCard(
          label = "Dibayar / Sisa Belum Bayar",
          value = TariffCalculator.formatRupiah(monthlyPaidTotal),
          icon = Icons.Rounded.Check,
          accentColor = LeafGreenSecondary,
          modifier = Modifier.weight(1f)
        )
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatMetricCard(
          label = "Sisa Tagihan Bulan Ini",
          value = TariffCalculator.formatRupiah(monthlyUnpaidTotal),
          icon = Icons.Rounded.HourglassTop,
          accentColor = StatusPendingText,
          modifier = Modifier.weight(1f)
        )
        StatMetricCard(
          label = "Total Tunggakan Keseluruhan",
          value = TariffCalculator.formatRupiah(totalAllArrears),
          icon = Icons.Rounded.HourglassTop,
          accentColor = StatusUnpaidText,
          modifier = Modifier.weight(1f)
        )
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatMetricCard(
          label = "Pemasukan / Pengeluaran Bln Ini",
          value = TariffCalculator.formatRupiah(monthlyIncomesTotal - monthlyExpensesTotal),
          icon = Icons.Rounded.AccountBalanceWallet,
          accentColor = LeafGreenSecondary,
          modifier = Modifier.weight(1f)
        )
        StatMetricCard(
          label = "Saldo Kas Akhir",
          value = TariffCalculator.formatRupiah(totalCashBalance),
          icon = Icons.Rounded.AccountBalanceWallet,
          accentColor = WaterBluePrimary,
          modifier = Modifier.weight(1f)
        )
      }
    }

    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Text("Grafik Keuangan & Tunggakan (${TariffCalculator.formatPeriode(selectedPeriod)})", style = MaterialTheme.typography.labelLarge)
          Spacer(modifier = Modifier.height(8.dp))
          val maxVal = max(1L, maxOf(monthlyIncomesTotal, monthlyExpensesTotal, totalAllArrears))
          Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
            val barH = 12.dp.toPx()
            val gap = 8.dp.toPx()
            listOf(
              monthlyIncomesTotal to LeafGreenSecondary,
              monthlyExpensesTotal to StatusUnpaidText,
              totalAllArrears to StatusPendingText
            ).forEachIndexed { idx, (value, color) ->
              val top = idx * (barH + gap)
              drawRoundRect(
                color = color.copy(alpha = 0.14f),
                topLeft = Offset(0f, top),
                size = Size(size.width, barH),
                cornerRadius = CornerRadius(barH / 2, barH / 2)
              )
              val w = (value.toFloat() / maxVal.toFloat()) * size.width
              if (w > 0f) {
                drawRoundRect(
                  color = color,
                  topLeft = Offset(0f, top),
                  size = Size(w.coerceAtLeast(barH), barH),
                  cornerRadius = CornerRadius(barH / 2, barH / 2)
                )
              }
            }
          }
          Text(
            text = "Hijau: Pemasukan (${TariffCalculator.formatRupiah(monthlyIncomesTotal)}) • Merah: Pengeluaran (${TariffCalculator.formatRupiah(monthlyExpensesTotal)}) • Oranye: Tunggakan",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }

    item {
      Text("Aksi Cepat Pengelola", style = MaterialTheme.typography.titleMedium)
      Spacer(modifier = Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickActionButton("Pelanggan", Icons.Rounded.PersonAdd, WaterBluePrimary, { onNavigateTab(1) }, Modifier.weight(1f))
        QuickActionButton("Catat Meter", Icons.Rounded.Speed, LeafGreenSecondary, { onNavigateMeterSubTab(0) }, Modifier.weight(1f))
        QuickActionButton("Tagihan", Icons.Rounded.ReceiptLong, WaterBluePrimary, { onNavigateMeterSubTab(1) }, Modifier.weight(1f))
        QuickActionButton("Tarif & Kas", Icons.Rounded.Tune, LeafGreenSecondary, { onNavigateTab(3) }, Modifier.weight(1f))
        QuickActionButton("Laporan", Icons.Rounded.Assessment, WaterBluePrimary, { onNavigateTab(4) }, Modifier.weight(1f))
      }
    }

    if (pendingRequests.isNotEmpty()) {
      item {
        Text("Permintaan Aktivasi Pelanggan (${pendingRequests.size})", style = MaterialTheme.typography.titleMedium)
      }
      items(pendingRequests, key = { it.uid }) { req ->
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Column(modifier = Modifier.padding(14.dp)) {
            Text(req.nama, style = MaterialTheme.typography.titleSmall)
            val usernamePreview = req.username.ifBlank { req.noMeter.lowercase() }.ifBlank { "-" }
            Text(
              "${req.email} • @$usernamePreview • No.Pel: ${req.noMeter.ifBlank { "-" }} • ${req.rtRw}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = { linkingRequest = req },
                colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Setujui & Tautkan")
              }
              OutlinedButton(onClick = { onRejectRequest(req, "Data belum sesuai catatan PAMSIMAS") }) {
                Icon(Icons.Rounded.Close, contentDescription = "Tolak", modifier = Modifier.size(16.dp))
              }
            }
          }
        }
      }
    }

    if (pendingVerifyBills.isNotEmpty()) {
      item {
        Text("Transfer Menunggu Verifikasi (${pendingVerifyBills.size})", style = MaterialTheme.typography.titleMedium)
      }
      items(pendingVerifyBills.take(5), key = { it.id }) { bill ->
        val matchingPayment = payments.firstOrNull { it.billId == bill.id && it.status == "menunggu_verifikasi" }
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${bill.noMeter} • ${bill.customerNama}", style = MaterialTheme.typography.titleSmall)
              Text("${TariffCalculator.formatPeriode(bill.periode)} • ${bill.bankPengirim} a.n ${bill.namaPengirimTransfer}", style = MaterialTheme.typography.bodySmall)
              Text(
                TariffCalculator.formatRupiah(bill.effectiveSisaTagihan),
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                color = WaterBluePrimary
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Button(
                onClick = { onQuickVerifyBill(bill, matchingPayment) },
                colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
              ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Lunas")
              }
              TextButton(onClick = { onNavigateMeterSubTab(1) }) { Text("Detail") }
            }
          }
        }
      }
    }
  }

  if (linkingRequest != null) {
    val req = linkingRequest!!
    val exactMatch = customers.firstOrNull {
      req.noMeter.isNotBlank() && it.noMeter.equals(req.noMeter.trim(), ignoreCase = true)
    }
    val candidates = customers.filter {
      it.id != exactMatch?.id && (
        it.ownerUid.isBlank() ||
          it.emailPelanggan.equals(req.email, ignoreCase = true)
        )
    }.take(8)
    AlertDialog(
      onDismissRequest = { linkingRequest = null },
      title = { Text("Tautkan Akun Pelanggan") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Pilih pelanggan P01–P170 untuk ditautkan ke ${req.nama} (${req.email}):")
          if (exactMatch != null) {
            Button(
              onClick = {
                onApproveRequest(req, exactMatch)
                linkingRequest = null
              },
              enabled = exactMatch.ownerUid.isBlank() || exactMatch.ownerUid == req.uid,
              colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
              modifier = Modifier.fillMaxWidth()
            ) {
              Text(
                if (exactMatch.ownerUid.isBlank() || exactMatch.ownerUid == req.uid) {
                  "Setujui & Tautkan ke ${exactMatch.noMeter} (${exactMatch.nama})"
                } else {
                  "${exactMatch.noMeter} (${exactMatch.nama}) Sudah Tertaut Akun Lain"
                }
              )
            }
          }
          candidates.forEach { cust ->
            OutlinedButton(
              onClick = {
                onApproveRequest(req, cust)
                linkingRequest = null
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text("${cust.noMeter} • ${cust.nama}")
            }
          }
        }
      },
      confirmButton = {
        if (exactMatch == null) {
          Button(
            onClick = {
              onApproveRequest(req, null)
              linkingRequest = null
            },
            colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
          ) {
            Text("Buat Pelanggan Baru")
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { linkingRequest = null }) { Text("Batal") }
      }
    )
  }
}

@Composable
private fun QuickActionButton(
  label: String,
  icon: ImageVector,
  color: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Card(
    onClick = onClick,
    modifier = modifier,
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
      Spacer(modifier = Modifier.height(4.dp))
      Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
  }
}

@Composable
fun AdminCustomersTab(
  customers: List<Customer>,
  bills: List<Bill>,
  payments: List<Payment>,
  canManage: Boolean,
  canEdit: Boolean,
  canDelete: Boolean,
  onCreateCustomer: (String, String, String, String, String, String, Long, String, String) -> Unit,
  onUpdateCustomer: (Customer, String, String, String, String, String, String, String, Boolean, String, String) -> Unit,
  onToggleCustomerActive: (Customer, Boolean) -> Unit,
  onDeleteCustomer: (Customer) -> Unit,
  onPickImportFile: (Uri, String) -> Unit,
  onPreviewBundled170: () -> Unit
) {
  val context = LocalContext.current
  var searchQuery by remember { mutableStateOf("") }
  var filterMode by remember { mutableStateOf("semua") }
  var showFormDialog by remember { mutableStateOf(false) }
  var editingCustomer by remember { mutableStateOf<Customer?>(null) }
  var deletingCustomer by remember { mutableStateOf<Customer?>(null) }
  var detailCustomer by remember { mutableStateOf<Customer?>(null) }

  val importFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      val fileName = resolveFileName(context, uri)
      onPickImportFile(uri, fileName)
    }
  }

  val filteredCustomers = remember(customers, searchQuery, filterMode) {
    customers.filter { cust ->
      val matchesSearch = searchQuery.isBlank() ||
        cust.nama.contains(searchQuery, ignoreCase = true) ||
        cust.noMeter.contains(searchQuery, ignoreCase = true) ||
        cust.username.contains(searchQuery, ignoreCase = true) ||
        cust.alamat.contains(searchQuery, ignoreCase = true) ||
        cust.rtRw.contains(searchQuery, ignoreCase = true) ||
        cust.emailPelanggan.contains(searchQuery, ignoreCase = true)
      val matchesFilter = when (filterMode) {
        "aktif" -> cust.aktif
        "nonaktif" -> !cust.aktif
        "belum_taut" -> cust.ownerUid.isBlank()
        else -> true
      }
      matchesSearch && matchesFilter
    }
  }

  Scaffold(
    floatingActionButton = {
      if (canManage) {
        ExtendedFloatingActionButton(
          onClick = {
            editingCustomer = null
            showFormDialog = true
          },
          icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
          text = { Text("Tambah Pelanggan") },
          containerColor = WaterBluePrimary,
          contentColor = Color.White,
          modifier = Modifier.testTag("add_customer_fab")
        )
      }
    }
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(horizontal = 16.dp)
    ) {
      Spacer(modifier = Modifier.height(6.dp))
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canManage) {
          item {
            Button(
              onClick = onPreviewBundled170,
              colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.testTag("import_170_seed_button")
            ) {
              Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Impor 170 Resmi (P01–P170)")
            }
          }
          item {
            OutlinedButton(
              onClick = {
                importFileLauncher.launch(
                  arrayOf(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "text/csv",
                    "text/comma-separated-values",
                    "application/json",
                    "*/*"
                  )
                )
              },
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.testTag("import_excel_button")
            ) {
              Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Impor Excel / CSV / JSON")
            }
          }
        }
        item {
          OutlinedButton(
            onClick = {
              val file = ExcelUtils.exportCustomersToXlsxFile(context, filteredCustomers)
              ExcelUtils.shareFile(
                context,
                file,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "Ekspor Data Pelanggan PAMSIMAS Weru Maju"
              )
            },
            shape = RoundedCornerShape(10.dp)
          ) {
            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Ekspor Excel")
          }
        }
        item {
          OutlinedButton(
            onClick = {
              val pdf = PdfUtils.createCustomersPdf(context, filteredCustomers, filterMode)
              PdfUtils.printPdfFile(context, pdf, "Daftar_Pelanggan_PAMSIMAS")
            },
            shape = RoundedCornerShape(10.dp)
          ) {
            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("PDF / Cetak")
          }
        }
      }

      Spacer(modifier = Modifier.height(8.dp))
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        modifier = Modifier.fillMaxWidth().testTag("search_customer_input"),
        placeholder = { Text("Cari nama, no. pelanggan (P01..P170), alamat, RT/RW...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp)
      )
      Spacer(modifier = Modifier.height(8.dp))
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val options = listOf(
          "semua" to "Semua (${customers.size})",
          "aktif" to "Aktif (${customers.count { it.aktif }})",
          "nonaktif" to "Nonaktif (${customers.count { !it.aktif }})",
          "belum_taut" to "Belum Tertaut (${customers.count { it.ownerUid.isBlank() }})"
        )
        items(options) { (key, label) ->
          FilterChip(
            selected = filterMode == key,
            onClick = { filterMode = key },
            label = { Text(label) }
          )
        }
      }
      Spacer(modifier = Modifier.height(6.dp))

      if (filteredCustomers.isEmpty()) {
        EmptyStateCard(
          icon = Icons.Rounded.Group,
          title = "Belum Ada Pelanggan",
          description = "Gunakan Impor 170 Resmi (P01–P170), impor Excel/JSON, atau tombol + Tambah Pelanggan."
        )
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(bottom = 88.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          items(filteredCustomers, key = { it.id }) { cust ->
            Card(
              shape = RoundedCornerShape(16.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              modifier = Modifier.clickable { detailCustomer = cust }
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                      text = cust.noMeter,
                      style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold
                      ),
                      color = WaterBluePrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                      color = if (cust.aktif) StatusPaidBg else StatusUnpaidBg,
                      shape = RoundedCornerShape(50)
                    ) {
                      Text(
                        text = if (cust.aktif) "Aktif" else "Nonaktif",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cust.aktif) StatusPaidText else StatusUnpaidText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                      )
                    }
                  }
                  Spacer(modifier = Modifier.height(4.dp))
                  Text(cust.nama, style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = cust.alamat.ifBlank { cust.rtRw },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  Text(
                    text = "@${cust.username.ifBlank { cust.noMeter.lowercase() }} • Meter: ${cust.meterTerakhir} m³ • HP: ${cust.noHp.ifBlank { "-" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  if (canEdit) {
                    Switch(
                      checked = cust.aktif,
                      onCheckedChange = { onToggleCustomerActive(cust, it) },
                      modifier = Modifier.testTag("toggle_customer_${cust.noMeter}")
                    )
                    IconButton(
                      onClick = {
                        editingCustomer = cust
                        showFormDialog = true
                      },
                      modifier = Modifier.testTag("edit_customer_${cust.noMeter}")
                    ) {
                      Icon(Icons.Rounded.Edit, contentDescription = "Edit pelanggan")
                    }
                  }
                  if (canDelete) {
                    IconButton(
                      onClick = { deletingCustomer = cust },
                      modifier = Modifier.testTag("delete_customer_${cust.noMeter}")
                    ) {
                      Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Hapus pelanggan",
                        tint = MaterialTheme.colorScheme.error
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (detailCustomer != null) {
    CustomerDetailDialog(
      customer = detailCustomer!!,
      bills = bills,
      payments = payments,
      onDismiss = { detailCustomer = null }
    )
  }

  if (showFormDialog) {
    CustomerFormDialog(
      existing = editingCustomer,
      canDelete = canDelete,
      onDismiss = { showFormDialog = false },
      onSave = { nama, noMeter, alamat, rtRw, noHp, email, meterAwal, aktif, golongan, username ->
        val existing = editingCustomer
        if (existing == null) {
          onCreateCustomer(nama, noMeter, alamat, rtRw, noHp, email, meterAwal, golongan, username)
        } else {
          onUpdateCustomer(existing, nama, noMeter, alamat, rtRw, noHp, email, existing.ownerUid, aktif, golongan, username)
        }
        showFormDialog = false
      },
      onDelete = { cust ->
        onDeleteCustomer(cust)
        showFormDialog = false
      }
    )
  }

  if (deletingCustomer != null) {
    val cust = deletingCustomer!!
    AlertDialog(
      onDismissRequest = { deletingCustomer = null },
      title = { Text("Hapus Pelanggan & Semua Data?") },
      text = {
        Text("Menghapus ${cust.nama} (${cust.noMeter}) akan menghilangkan data pelanggan, catatan meteran, tagihan & kuitansi secara permanen.")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteCustomer(cust)
            deletingCustomer = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("confirm_delete_customer_button")
        ) {
          Text("Hapus")
        }
      },
      dismissButton = {
        TextButton(onClick = { deletingCustomer = null }) { Text("Batal") }
      }
    )
  }
}

private fun resolveFileName(context: android.content.Context, uri: Uri): String {
  context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
    if (idx >= 0 && cursor.moveToFirst()) {
      return cursor.getString(idx) ?: "import.xlsx"
    }
  }
  return uri.lastPathSegment ?: "import.xlsx"
}
