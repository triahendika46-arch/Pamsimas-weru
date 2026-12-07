package com.example.ui.admin

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.Customer
import com.example.data.model.MeterReading
import com.example.data.model.Payment
import com.example.domain.TariffCalculator
import com.example.ui.components.BillStatusPill
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProofImagePreviewDialog
import com.example.ui.components.ReceiptDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.StatusUnpaidText
import com.example.ui.theme.WaterBlueContainer
import com.example.ui.theme.WaterBluePrimary
import com.example.util.ImageUtils
import com.example.util.PdfUtils

@Composable
fun AdminMeterAndBillsCombinedTab(
  subTab: Int,
  onSelectSubTab: (Int) -> Unit,
  customers: List<Customer>,
  readings: List<MeterReading>,
  bills: List<Bill>,
  payments: List<Payment>,
  appSettings: AppSettings,
  currentAdminName: String,
  canRecordMeter: Boolean,
  canCreateBills: Boolean,
  canInputPayments: Boolean,
  isBusy: Boolean,
  onRecordMeter: (Customer, String, Long, Long, String, String, String, Boolean, String) -> Unit,
  onGenerateBatchBills: (String) -> Unit,
  onEditBill: (Bill, Long, Long, Long, Long, String, String) -> Unit,
  onRecordPayment: (Bill, Long, String, String, String) -> Unit,
  onVerifyTransfer: (Bill, Payment?) -> Unit,
  onRejectTransfer: (Bill, Payment?, String) -> Unit
) {
  Column(modifier = Modifier.fillMaxSize()) {
    SingleChoiceSegmentedButtonRow(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
      SegmentedButton(
        selected = subTab == 0,
        onClick = { onSelectSubTab(0) },
        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
      ) {
        Text("Catat Meter")
      }
      SegmentedButton(
        selected = subTab == 1,
        onClick = { onSelectSubTab(1) },
        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
      ) {
        Text("Tagihan & Bayar")
      }
    }

    if (subTab == 0) {
      AdminMeterTab(
        customers = customers,
        readings = readings,
        appSettings = appSettings,
        defaultOfficerName = currentAdminName,
        canRecordMeter = canRecordMeter,
        isBusy = isBusy,
        onRecordMeter = onRecordMeter
      )
    } else {
      AdminBillsTab(
        bills = bills,
        payments = payments,
        appSettings = appSettings,
        canCreateBills = canCreateBills,
        canInputPayments = canInputPayments,
        onGenerateBatchBills = onGenerateBatchBills,
        onEditBill = onEditBill,
        onRecordPayment = onRecordPayment,
        onVerifyTransfer = onVerifyTransfer,
        onRejectTransfer = onRejectTransfer
      )
    }
  }
}

@Composable
fun AdminMeterTab(
  customers: List<Customer>,
  readings: List<MeterReading>,
  appSettings: AppSettings,
  defaultOfficerName: String,
  canRecordMeter: Boolean,
  isBusy: Boolean,
  onRecordMeter: (Customer, String, Long, Long, String, String, String, Boolean, String) -> Unit
) {
  var periode by remember { mutableStateOf(TariffCalculator.currentPeriode()) }
  var selectedCustomerId by remember { mutableStateOf<String?>(null) }
  var showCustomerPicker by remember { mutableStateOf(false) }

  val selectedCustomer = remember(customers, selectedCustomerId) {
    customers.firstOrNull { it.id == selectedCustomerId }
  }

  var meterAwalText by remember(selectedCustomer?.id) {
    mutableStateOf((selectedCustomer?.meterTerakhir ?: 0L).toString())
  }
  var meterAkhirText by remember(selectedCustomer?.id) { mutableStateOf("") }
  var namaPetugas by remember { mutableStateOf(defaultOfficerName) }
  var tanggalCatat by remember { mutableStateOf(TariffCalculator.currentIsoDate()) }
  var catatan by remember { mutableStateOf("") }
  var isKoreksi by remember { mutableStateOf(false) }
  var catatanAudit by remember { mutableStateOf("") }

  val meterAwal = meterAwalText.toLongOrNull() ?: 0L
  val meterAkhir = meterAkhirText.toLongOrNull()
  val validCalculation = remember(meterAwal, meterAkhir, appSettings, periode, tanggalCatat, selectedCustomer?.golongan, isKoreksi) {
    if (meterAkhir != null && (meterAkhir >= meterAwal || (isKoreksi && meterAkhir >= 0L))) {
      try {
        TariffCalculator.calculate(
          meterAwal = meterAwal,
          meterAkhir = meterAkhir,
          settings = appSettings,
          periode = periode,
          customerGolongan = selectedCustomer?.golongan ?: "rumah_tangga",
          allowCorrectionDecrease = isKoreksi,
          tanggalCatat = tanggalCatat
        )
      } catch (_: Exception) {
        null
      }
    } else null
  }
  val needsAuditReason = isKoreksi && meterAkhir != null && meterAkhir < meterAwal && catatanAudit.trim().length < 5
  val periodReadings = remember(readings, periode) { readings.filter { it.periode == periode } }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    if (canRecordMeter) {
      item {
        Card(
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
          Column(modifier = Modifier.padding(16.dp)) {
            Text("Catat Meteran & Terbitkan Tagihan", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))

            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth()
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                IconButton(onClick = { periode = shiftPeriode(periode, -1) }) {
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Bulan sebelumnya")
                }
                Text(
                  text = TariffCalculator.formatPeriode(periode),
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                IconButton(onClick = { periode = shiftPeriode(periode, 1) }) {
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Bulan berikutnya")
                }
              }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
              onClick = { showCustomerPicker = true },
              modifier = Modifier.fillMaxWidth().testTag("select_customer_meter_button"),
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                selectedCustomer?.let { "${it.noMeter} • ${it.nama}" }
                  ?: "Pilih Pelanggan (${customers.count { it.aktif }} aktif)"
              )
            }

            if (selectedCustomer != null) {
              Spacer(modifier = Modifier.height(10.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                  value = meterAwalText,
                  onValueChange = { meterAwalText = it.filter { ch -> ch.isDigit() } },
                  label = { Text("Meter Awal (m³)") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("meter_awal_input")
                )
                OutlinedTextField(
                  value = meterAkhirText,
                  onValueChange = { meterAkhirText = it.filter { ch -> ch.isDigit() } },
                  label = { Text("Meter Akhir (m³) *") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("meter_akhir_input")
                )
              }
              Spacer(modifier = Modifier.height(8.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                  value = namaPetugas,
                  onValueChange = { namaPetugas = it },
                  label = { Text("Nama Petugas") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                  value = tanggalCatat,
                  onValueChange = { tanggalCatat = it },
                  label = { Text("Tanggal Catat") },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
              }
              Spacer(modifier = Modifier.height(6.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text("Mode Koreksi Meter", style = MaterialTheme.typography.bodySmall)
                Switch(checked = isKoreksi, onCheckedChange = { isKoreksi = it })
              }
              if (isKoreksi) {
                OutlinedTextField(
                  value = catatanAudit,
                  onValueChange = { catatanAudit = it },
                  label = { Text("Alasan Audit Koreksi *") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth()
                )
              }
              OutlinedTextField(
                value = catatan,
                onValueChange = { catatan = it },
                label = { Text("Catatan Pencatatan (Opsional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )

              Spacer(modifier = Modifier.height(10.dp))

              if (validCalculation != null) {
                Surface(
                  color = WaterBlueContainer.copy(alpha = 0.65f),
                  shape = RoundedCornerShape(14.dp),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                      text = "Pratinjau Perhitungan Tarif Berlaku",
                      style = MaterialTheme.typography.labelLarge,
                      color = WaterBluePrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    CalcRow("Golongan Tarif", validCalculation.namaGolonganTarif)
                    CalcRow("Pemakaian Air", "${validCalculation.pemakaian} m³")
                    CalcRow(
                      "Biaya Air (${TariffCalculator.formatRupiah(validCalculation.tarifPerM3)}/m³)",
                      TariffCalculator.formatRupiah(validCalculation.biayaPemakaian)
                    )
                    CalcRow(
                      "Biaya Tambahan Bulanan",
                      TariffCalculator.formatRupiah(validCalculation.biayaTambahan)
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                      Text("Total Tagihan", style = MaterialTheme.typography.titleSmall)
                      Text(
                        text = TariffCalculator.formatRupiah(validCalculation.totalTagihan),
                        style = MaterialTheme.typography.titleMedium.copy(
                          fontFamily = JetBrainsMono,
                          fontWeight = FontWeight.Bold
                        ),
                        color = WaterBluePrimary
                      )
                    }
                  }
                }
              } else if (meterAkhir != null && meterAkhir < meterAwal && !isKoreksi) {
                Text(
                  text = "Meter akhir harus >= meter awal ($meterAwal m³), atau aktifkan Mode Koreksi Meter.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error
                )
              }

              Spacer(modifier = Modifier.height(12.dp))
              Button(
                onClick = {
                  onRecordMeter(
                    selectedCustomer,
                    periode,
                    meterAwal,
                    meterAkhir!!,
                    catatan,
                    namaPetugas,
                    tanggalCatat,
                    isKoreksi,
                    catatanAudit
                  )
                  meterAkhirText = ""
                  catatan = ""
                  catatanAudit = ""
                  isKoreksi = false
                  selectedCustomerId = null
                },
                enabled = !isBusy && validCalculation != null && !needsAuditReason,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_meter_reading_button"),
                colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
                shape = RoundedCornerShape(12.dp)
              ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Simpan Meteran & Buat Tagihan")
              }
            }
          }
        }
      }
    }

    item {
      Text(
        text = "Tercatat pada ${TariffCalculator.formatPeriode(periode)} (${periodReadings.size})",
        style = MaterialTheme.typography.titleMedium
      )
    }

    if (periodReadings.isEmpty()) {
      item {
        EmptyStateCard(
          icon = Icons.Rounded.Speed,
          title = "Belum Ada Pencatatan Bulan Ini",
          description = "Pilih pelanggan di atas untuk mencatat angka meteran dan menerbitkan tagihan otomatis."
        )
      }
    } else {
      items(periodReadings, key = { it.id }) { reading ->
        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("${reading.noMeter} • ${reading.customerNama}", style = MaterialTheme.typography.titleSmall)
              Text(
                text = "Meter: ${reading.meterAwal} → ${reading.meterAkhir} m³ • Petugas: ${reading.namaPetugas.ifBlank { "-" }}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
              Text(
                text = "${reading.pemakaian} m³",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
              )
            }
          }
        }
      }
    }
  }

  if (showCustomerPicker) {
    CustomerPickerDialog(
      customers = customers.filter { it.aktif },
      recordedIds = periodReadings.map { it.customerId }.toSet(),
      onDismiss = { showCustomerPicker = false },
      onSelect = { cust ->
        selectedCustomerId = cust.id
        showCustomerPicker = false
      }
    )
  }
}

@Composable
private fun CustomerPickerDialog(
  customers: List<Customer>,
  recordedIds: Set<String>,
  onDismiss: () -> Unit,
  onSelect: (Customer) -> Unit
) {
  var query by remember { mutableStateOf("") }
  val filtered = remember(customers, query) {
    customers.filter {
      query.isBlank() ||
        it.nama.contains(query, ignoreCase = true) ||
        it.noMeter.contains(query, ignoreCase = true) ||
        it.rtRw.contains(query, ignoreCase = true)
    }
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pilih Pelanggan") },
    text = {
      Column {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          placeholder = { Text("Cari nama / no. pelanggan P01..P170...") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.height(320.dp)) {
          items(filtered, key = { it.id }) { cust ->
            val alreadyRecorded = cust.id in recordedIds
            Surface(onClick = { onSelect(cust) }, modifier = Modifier.fillMaxWidth()) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("${cust.noMeter} • ${cust.nama}", style = MaterialTheme.typography.titleSmall)
                  Text("Meter terakhir: ${cust.meterTerakhir} m³ • ${cust.alamat}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (alreadyRecorded) {
                  Text("Tercatat", style = MaterialTheme.typography.labelSmall, color = LeafGreenSecondary)
                }
              }
            }
            HorizontalDivider()
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
  )
}

@Composable
fun AdminBillsTab(
  bills: List<Bill>,
  payments: List<Payment>,
  appSettings: AppSettings,
  canCreateBills: Boolean,
  canInputPayments: Boolean,
  onGenerateBatchBills: (String) -> Unit,
  onEditBill: (Bill, Long, Long, Long, Long, String, String) -> Unit,
  onRecordPayment: (Bill, Long, String, String, String) -> Unit,
  onVerifyTransfer: (Bill, Payment?) -> Unit,
  onRejectTransfer: (Bill, Payment?, String) -> Unit
) {
  val context = LocalContext.current
  var statusFilter by remember { mutableStateOf("semua") }
  var searchQuery by remember { mutableStateOf("") }
  var paymentDialogBill by remember { mutableStateOf<Bill?>(null) }
  var editDialogBill by remember { mutableStateOf<Bill?>(null) }
  var inspectTransferBill by remember { mutableStateOf<Bill?>(null) }
  var receiptBill by remember { mutableStateOf<Bill?>(null) }
  var zoomImageBase64 by remember { mutableStateOf<String?>(null) }
  val activePeriode = remember { TariffCalculator.currentPeriode() }

  val filteredBills = remember(bills, statusFilter, searchQuery) {
    bills.filter { bill ->
      val isOverdue = TariffCalculator.isOverdue(bill.periode, bill.status, appSettings.tanggalJatuhTempo)
      val matchesStatus = when (statusFilter) {
        "semua" -> true
        "terlambat" -> isOverdue || bill.status == "terlambat"
        else -> bill.status == statusFilter
      }
      val matchesSearch = searchQuery.isBlank() ||
        bill.customerNama.contains(searchQuery, ignoreCase = true) ||
        bill.noMeter.contains(searchQuery, ignoreCase = true) ||
        bill.periode.contains(searchQuery, ignoreCase = true)
      matchesStatus && matchesSearch
    }
  }

  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    if (canCreateBills) {
      OutlinedButton(
        onClick = { onGenerateBatchBills(activePeriode) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
      ) {
        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Terbitkan Tagihan Massal dari Meteran (${TariffCalculator.formatPeriode(activePeriode)})")
      }
      Spacer(modifier = Modifier.height(6.dp))
    }

    OutlinedTextField(
      value = searchQuery,
      onValueChange = { searchQuery = it },
      modifier = Modifier.fillMaxWidth(),
      placeholder = { Text("Cari nama, no. pelanggan, atau periode (2026-12)...") },
      leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
      singleLine = true,
      shape = RoundedCornerShape(14.dp)
    )
    Spacer(modifier = Modifier.height(6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      val tabs = listOf(
        "semua" to "Semua (${bills.size})",
        "belum_bayar" to "Belum Bayar (${bills.count { it.status == "belum_bayar" }})",
        "dibayar_sebagian" to "Sebagian (${bills.count { it.status == "dibayar_sebagian" }})",
        "menunggu_verifikasi" to "Verifikasi (${bills.count { it.status == "menunggu_verifikasi" }})",
        "terlambat" to "Terlambat (${bills.count { TariffCalculator.isOverdue(it.periode, it.status, appSettings.tanggalJatuhTempo) }})",
        "lunas" to "Lunas (${bills.count { it.status == "lunas" }})"
      )
      items(tabs) { (key, label) ->
        FilterChip(selected = statusFilter == key, onClick = { statusFilter = key }, label = { Text(label) })
      }
    }
    Spacer(modifier = Modifier.height(6.dp))

    if (filteredBills.isEmpty()) {
      EmptyStateCard(
        icon = Icons.Rounded.ReceiptLong,
        title = "Tidak Ada Tagihan",
        description = "Tagihan akan terbit setelah pencatatan meteran oleh petugas."
      )
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        items(filteredBills, key = { it.id }) { bill ->
          val isOverdue = TariffCalculator.isOverdue(bill.periode, bill.status, appSettings.tanggalJatuhTempo)
          val badgeStatus = if (isOverdue && bill.status == "belum_bayar") "terlambat" else bill.status
          Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("${bill.noMeter} • ${bill.customerNama}", style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = "${TariffCalculator.formatPeriode(bill.periode)} • Jatuh tempo ${bill.jatuhTempo.ifBlank { TariffCalculator.dueDateString(bill.periode, appSettings.tanggalJatuhTempo) }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOverdue) StatusUnpaidText else MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                BillStatusPill(badgeStatus)
              }

              Spacer(modifier = Modifier.height(8.dp))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                  text = "Meter ${bill.meterAwal}→${bill.meterAkhir} (${bill.pemakaian}m³ @${TariffCalculator.formatRupiah(bill.tarifPerM3)})",
                  style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                  text = TariffCalculator.formatRupiah(bill.totalTagihan),
                  style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                  color = WaterBluePrimary
                )
              }
              if (bill.namaGolonganTarif.isNotBlank() || bill.effectiveBiayaTambahan > 0L) {
                val tierPrefix = bill.namaGolonganTarif.takeIf { it.isNotBlank() }?.let { "Golongan: $it" } ?: ""
                val feeSuffix = if (bill.effectiveBiayaTambahan > 0L) {
                  "Biaya tambahan ${TariffCalculator.formatRupiah(bill.effectiveBiayaTambahan)}"
                } else {
                  "Tanpa biaya tambahan"
                }
                Text(
                  text = listOf(tierPrefix, feeSuffix).filter { it.isNotBlank() }.joinToString(" • "),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              if (bill.jumlahDibayar > 0L && bill.effectiveSisaTagihan > 0L) {
                Text(
                  text = "Sudah dibayar: ${TariffCalculator.formatRupiah(bill.jumlahDibayar)} • Sisa: ${TariffCalculator.formatRupiah(bill.effectiveSisaTagihan)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = StatusPendingText
                )
              }

              Spacer(modifier = Modifier.height(10.dp))
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = {
                    val pdf = PdfUtils.createBillPdf(context, bill, appSettings)
                    PdfUtils.printPdfFile(context, pdf, "Tagihan_${bill.noMeter}_${bill.periode}")
                  },
                  shape = RoundedCornerShape(10.dp)
                ) {
                  Icon(Icons.Rounded.PictureAsPdf, contentDescription = "PDF Tagihan", modifier = Modifier.size(16.dp))
                }
                if (canCreateBills) {
                  OutlinedButton(
                    onClick = { editDialogBill = bill },
                    shape = RoundedCornerShape(10.dp)
                  ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit tagihan", modifier = Modifier.size(16.dp))
                  }
                }
                when (bill.status) {
                  "lunas" -> {
                    OutlinedButton(
                      onClick = { receiptBill = bill },
                      modifier = Modifier.weight(1f),
                      shape = RoundedCornerShape(10.dp)
                    ) {
                      Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(modifier = Modifier.width(6.dp))
                      Text("Kuitansi (${bill.nomorKuitansi})")
                    }
                  }
                  "menunggu_verifikasi" -> {
                    Button(
                      onClick = { inspectTransferBill = bill },
                      modifier = Modifier.weight(1f),
                      enabled = canInputPayments,
                      colors = ButtonDefaults.buttonColors(containerColor = StatusPendingText),
                      shape = RoundedCornerShape(10.dp)
                    ) {
                      Text("Periksa Transfer")
                    }
                  }
                  else -> {
                    Button(
                      onClick = { paymentDialogBill = bill },
                      modifier = Modifier.weight(1f),
                      enabled = canInputPayments,
                      colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
                      shape = RoundedCornerShape(10.dp)
                    ) {
                      Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(modifier = Modifier.width(6.dp))
                      Text("Catat Bayar")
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

  if (paymentDialogBill != null) {
    RecordPaymentDialog(
      bill = paymentDialogBill!!,
      onDismiss = { paymentDialogBill = null },
      onSubmit = { amount, metode, jenis, note ->
        onRecordPayment(paymentDialogBill!!, amount, metode, jenis, note)
        paymentDialogBill = null
      }
    )
  }

  if (editDialogBill != null) {
    EditBillDialog(
      bill = editDialogBill!!,
      onDismiss = { editDialogBill = null },
      onSave = { awal, akhir, tarif, biayaTambah, tempo, alasan ->
        onEditBill(editDialogBill!!, awal, akhir, tarif, biayaTambah, tempo, alasan)
        editDialogBill = null
      }
    )
  }

  if (inspectTransferBill != null) {
    val bill = inspectTransferBill!!
    val matchingPayment = payments.firstOrNull { it.billId == bill.id && it.status == "menunggu_verifikasi" }
    var rejectReason by remember { mutableStateOf("") }
    var showRejectField by remember { mutableStateOf(false) }
    val thumbBitmap = remember(bill.proofImageBase64) { ImageUtils.decodeBase64ToImageBitmap(bill.proofImageBase64) }

    AlertDialog(
      onDismissRequest = { inspectTransferBill = null },
      title = { Text("Verifikasi Bukti Transfer") },
      text = {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("${bill.customerNama} • Sisa ${TariffCalculator.formatRupiah(bill.effectiveSisaTagihan)}", style = MaterialTheme.typography.titleSmall)
          Surface(color = StatusPendingBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp)) {
              Text("Pengirim: ${bill.namaPengirimTransfer}", style = MaterialTheme.typography.bodySmall)
              Text("Bank/E-Wallet: ${bill.bankPengirim}", style = MaterialTheme.typography.bodySmall)
              if (bill.catatanTransfer.isNotBlank()) Text("Catatan: ${bill.catatanTransfer}", style = MaterialTheme.typography.bodySmall)
            }
          }
          if (thumbBitmap != null) {
            Image(
              bitmap = thumbBitmap,
              contentDescription = "Bukti transfer",
              modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)).clickable {
                zoomImageBase64 = bill.proofImageBase64
              },
              contentScale = ContentScale.Crop
            )
          }
          if (showRejectField) {
            OutlinedTextField(
              value = rejectReason,
              onValueChange = { rejectReason = it },
              label = { Text("Alasan Penolakan *") },
              modifier = Modifier.fillMaxWidth()
            )
          }
        }
      },
      confirmButton = {
        if (showRejectField) {
          Button(
            onClick = {
              onRejectTransfer(bill, matchingPayment, rejectReason.ifBlank { "Bukti transfer tidak sesuai" })
              inspectTransferBill = null
            },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
          ) { Text("Konfirmasi Tolak") }
        } else {
          Button(
            onClick = {
              onVerifyTransfer(bill, matchingPayment)
              inspectTransferBill = null
            },
            colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
          ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Verifikasi Lunas")
          }
        }
      },
      dismissButton = {
        Row {
          if (!showRejectField) {
            TextButton(
              onClick = { showRejectField = true },
              colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
              Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("Tolak")
            }
          }
          TextButton(onClick = { inspectTransferBill = null }) { Text("Tutup") }
        }
      }
    )
  }

  if (receiptBill != null) {
    ReceiptDialog(bill = receiptBill!!, settings = appSettings, onDismiss = { receiptBill = null })
  }

  if (zoomImageBase64 != null) {
    ProofImagePreviewDialog(
      base64 = zoomImageBase64!!,
      title = "Bukti Transfer Pelanggan",
      onDismiss = { zoomImageBase64 = null }
    )
  }
}

@Composable
private fun RecordPaymentDialog(
  bill: Bill,
  onDismiss: () -> Unit,
  onSubmit: (Long, String, String, String) -> Unit
) {
  val remaining = bill.effectiveSisaTagihan.takeIf { it > 0L } ?: bill.totalTagihan
  var metode by remember { mutableStateOf("tunai") }
  var jenis by remember { mutableStateOf(if (bill.jumlahDibayar > 0L) "tunggakan" else "penuh") }
  var nominalText by remember { mutableStateOf(remaining.toString()) }
  var catatan by remember { mutableStateOf("") }
  val nominal = nominalText.toLongOrNull() ?: 0L

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Catat Pembayaran Tagihan") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${bill.noMeter} • ${bill.customerNama} (${TariffCalculator.formatPeriode(bill.periode)})", style = MaterialTheme.typography.titleSmall)
        Text("Sisa Tagihan: ${TariffCalculator.formatRupiah(remaining)}", style = MaterialTheme.typography.bodySmall)
        Text("Metode:", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("tunai" to "Tunai", "transfer" to "Transfer", "lainnya" to "Lainnya").forEach { (k, l) ->
            FilterChip(selected = metode == k, onClick = { metode = k }, label = { Text(l) })
          }
        }
        Text("Jenis Pembayaran:", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("penuh" to "Penuh", "sebagian" to "Sebagian", "tunggakan" to "Tunggakan").forEach { (k, l) ->
            FilterChip(
              selected = jenis == k,
              onClick = {
                jenis = k
                if (k == "penuh") nominalText = remaining.toString()
              },
              label = { Text(l) }
            )
          }
        }
        OutlinedTextField(
          value = nominalText,
          onValueChange = { nominalText = it.filter { ch -> ch.isDigit() } },
          label = { Text("Nominal Dibayar (Rp) *") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = catatan,
          onValueChange = { catatan = it },
          label = { Text("Catatan Pembayaran (Opsional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(nominal, metode, jenis, catatan) },
        enabled = nominal in 1L..remaining,
        colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
      ) {
        Text("Simpan Pembayaran")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
  )
}

@Composable
private fun EditBillDialog(
  bill: Bill,
  onDismiss: () -> Unit,
  onSave: (Long, Long, Long, Long, String, String) -> Unit
) {
  var meterAwalText by remember { mutableStateOf(bill.meterAwal.toString()) }
  var meterAkhirText by remember { mutableStateOf(bill.meterAkhir.toString()) }
  var tarifText by remember { mutableStateOf(bill.tarifPerM3.toString()) }
  var biayaTambahText by remember { mutableStateOf(bill.effectiveBiayaTambahan.toString()) }
  var jatuhTempo by remember { mutableStateOf(bill.jatuhTempo) }
  var alasan by remember { mutableStateOf("") }

  val awal = meterAwalText.toLongOrNull() ?: 0L
  val akhir = meterAkhirText.toLongOrNull() ?: 0L
  val tarif = tarifText.toLongOrNull() ?: 0L
  val tambah = biayaTambahText.toLongOrNull() ?: 0L
  val total = ((akhir - awal).coerceAtLeast(0L) * tarif) + tambah

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Edit Tagihan ${bill.noMeter}") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = meterAwalText,
            onValueChange = { meterAwalText = it.filter { c -> c.isDigit() } },
            label = { Text("Meter Awal") },
            modifier = Modifier.weight(1f),
            singleLine = true
          )
          OutlinedTextField(
            value = meterAkhirText,
            onValueChange = { meterAkhirText = it.filter { c -> c.isDigit() } },
            label = { Text("Meter Akhir") },
            modifier = Modifier.weight(1f),
            singleLine = true
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = tarifText,
            onValueChange = { tarifText = it.filter { c -> c.isDigit() } },
            label = { Text("Tarif / m³ (Rp)") },
            modifier = Modifier.weight(1f),
            singleLine = true
          )
          OutlinedTextField(
            value = biayaTambahText,
            onValueChange = { biayaTambahText = it.filter { c -> c.isDigit() } },
            label = { Text("Biaya Tambahan") },
            modifier = Modifier.weight(1f),
            singleLine = true
          )
        }
        OutlinedTextField(
          value = jatuhTempo,
          onValueChange = { jatuhTempo = it },
          label = { Text("Tanggal Jatuh Tempo (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = alasan,
          onValueChange = { alasan = it },
          label = { Text("Alasan Perubahan *") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
        Text(
          text = "Penyesuaian manual tagihan (tarif snapshot): Total = ${TariffCalculator.formatRupiah(total)}",
          style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
          color = WaterBluePrimary
        )
        if (bill.riwayatPerubahan.isNotEmpty()) {
          HorizontalDivider()
          Text("Riwayat Perubahan Sebelumnya:", style = MaterialTheme.typography.labelMedium)
          bill.riwayatPerubahan.take(5).forEach { entry ->
            Text("• $entry", style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(awal, akhir, tarif, tambah, jatuhTempo, alasan) },
        enabled = akhir >= awal && alasan.trim().length >= 3
      ) {
        Text("Simpan Tagihan")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
  )
}

@Composable
private fun CalcRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold))
  }
}

fun shiftPeriode(periode: String, deltaMonths: Int): String {
  val parts = periode.split("-")
  val year = parts.getOrNull(0)?.toIntOrNull() ?: 2026
  val month = parts.getOrNull(1)?.toIntOrNull() ?: 1
  val totalMonths = year * 12 + (month - 1) + deltaMonths
  val newYear = totalMonths / 12
  val newMonth = (totalMonths % 12) + 1
  return "%04d-%02d".format(newYear, newMonth)
}
