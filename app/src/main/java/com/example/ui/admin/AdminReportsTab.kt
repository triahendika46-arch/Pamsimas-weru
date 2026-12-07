package com.example.ui.admin

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.CashExpense
import com.example.data.model.CashIncome
import com.example.data.model.Customer
import com.example.data.model.MeterReading
import com.example.data.model.Payment
import com.example.domain.TariffCalculator
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusUnpaidText
import com.example.ui.theme.WaterBluePrimary
import com.example.util.ExcelUtils
import com.example.util.PdfUtils
import com.example.util.ReceiptUtils
import kotlin.math.max

enum class ReportType(val key: String, val label: String) {
  PELANGGAN("pelanggan", "Pelanggan"),
  PEMAKAIAN("pemakaian", "Pemakaian Air"),
  TAGIHAN("tagihan", "Tagihan Bulanan"),
  PEMBAYARAN("pembayaran", "Pembayaran"),
  TUNGGAKAN("tunggakan", "Tunggakan"),
  PEMASUKAN("pemasukan", "Pemasukan"),
  PENGELUARAN("pengeluaran", "Pengeluaran"),
  SALDO_KAS("saldo_kas", "Saldo Kas"),
  AKTIF("aktif", "Pelanggan Aktif"),
  NONAKTIF("nonaktif", "Pelanggan Nonaktif"),
  PER_ADMIN("per_admin", "Transaksi/Admin")
}

private data class BuiltReportData(
  val title: String,
  val subtitle: String,
  val summaryPairs: List<Pair<String, String>>,
  val columns: List<String>,
  val weights: List<Float>,
  val rows: List<List<String>>
)

@Composable
fun AdminReportsTab(
  canViewReports: Boolean,
  customers: List<Customer>,
  readings: List<MeterReading>,
  bills: List<Bill>,
  payments: List<Payment>,
  incomes: List<CashIncome>,
  expenses: List<CashExpense>,
  appSettings: AppSettings
) {
  if (!canViewReports) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
      EmptyStateCard(
        icon = Icons.Rounded.Lock,
        title = "Akses Laporan Dibatasi",
        description = "Admin Super belum mengaktifkan izin melihat laporan untuk akun Anda."
      )
    }
    return
  }

  val context = LocalContext.current
  var selectedType by remember { mutableStateOf(ReportType.TAGIHAN) }
  var scopeSemuaPeriode by remember { mutableStateOf(false) }
  var periodeFilter by remember { mutableStateOf(TariffCalculator.currentPeriode()) }
  var searchQuery by remember { mutableStateOf("") }

  val reportData = remember(selectedType, scopeSemuaPeriode, periodeFilter, searchQuery, customers, readings, bills, payments, incomes, expenses, appSettings) {
    buildReportData(
      type = selectedType,
      allPeriods = scopeSemuaPeriode,
      periode = periodeFilter,
      search = searchQuery.trim(),
      customers = customers,
      readings = readings,
      bills = bills,
      payments = payments,
      incomes = incomes,
      expenses = expenses,
      settings = appSettings
    )
  }

  val totalTunai = bills.filter { (scopeSemuaPeriode || it.periode == periodeFilter) && it.status == "lunas" && it.metodePembayaran == "tunai" }.sumOf { it.totalTagihan }
  val totalTransfer = bills.filter { (scopeSemuaPeriode || it.periode == periodeFilter) && it.status == "lunas" && it.metodePembayaran == "transfer" }.sumOf { it.totalTagihan }
  val totalTunggakan = bills.filter { (scopeSemuaPeriode || it.periode == periodeFilter) && it.status != "lunas" }.sumOf { it.effectiveSisaTagihan }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ReportType.entries) { rt ->
          FilterChip(
            selected = selectedType == rt,
            onClick = { selectedType = rt },
            label = { Text(rt.label) }
          )
        }
      }
    }

    item {
      Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !scopeSemuaPeriode, onClick = { scopeSemuaPeriode = false }, label = { Text("Per Periode") })
            FilterChip(selected = scopeSemuaPeriode, onClick = { scopeSemuaPeriode = true }, label = { Text("Semua Periode") })
            if (!scopeSemuaPeriode) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = { periodeFilter = shiftPeriode(periodeFilter, -1) }) {
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Mundur")
                }
                Text(TariffCalculator.formatPeriode(periodeFilter), style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { periodeFilter = shiftPeriode(periodeFilter, 1) }) {
                  Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Maju")
                }
              }
            }
          }
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Filter Nama / No. Pelanggan / Keterangan") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
        }
      }
    }

    item {
      Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Assessment, contentDescription = null, tint = WaterBluePrimary)
            Spacer(modifier = Modifier.width(8.dp))
            Column {
              Text(reportData.title, style = MaterialTheme.typography.titleMedium)
              Text(reportData.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
          Spacer(modifier = Modifier.height(10.dp))
          reportData.summaryPairs.forEach { (k, v) ->
            ReportLine(k, v)
          }

          Spacer(modifier = Modifier.height(12.dp))
          val maxVal = max(1L, maxOf(totalTunai, totalTransfer, totalTunggakan))
          Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            val barHeight = 11.dp.toPx()
            val gap = 7.dp.toPx()
            listOf(totalTunai to LeafGreenSecondary, totalTransfer to WaterBluePrimary, totalTunggakan to StatusUnpaidText).forEachIndexed { idx, (v, c) ->
              val top = idx * (barHeight + gap)
              drawRoundRect(c.copy(alpha = 0.14f), Offset(0f, top), Size(size.width, barHeight), CornerRadius(barHeight / 2, barHeight / 2))
              val w = (v.toFloat() / maxVal.toFloat()) * size.width
              if (w > 0f) drawRoundRect(c, Offset(0f, top), Size(w.coerceAtLeast(barHeight), barHeight), CornerRadius(barHeight / 2, barHeight / 2))
            }
          }

          Spacer(modifier = Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = {
                val pdf = PdfUtils.createReportPdf(
                  context = context,
                  reportTitle = reportData.title,
                  subtitle = reportData.subtitle,
                  summaryPairs = reportData.summaryPairs,
                  columns = reportData.columns,
                  columnWeights = reportData.weights,
                  rows = reportData.rows,
                  fileName = "Laporan_${selectedType.key}_${periodeFilter}.pdf"
                )
                PdfUtils.printPdfFile(context, pdf, reportData.title)
              },
              modifier = Modifier.weight(1f),
              colors = ButtonDefaults.buttonColors(containerColor = WaterBluePrimary),
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("PDF")
            }
            OutlinedButton(
              onClick = {
                val xlsx = ExcelUtils.writeXlsxToCacheFile(
                  context = context,
                  fileName = "Laporan_${selectedType.key}_${periodeFilter}.xlsx",
                  sheetName = selectedType.label,
                  headers = reportData.columns,
                  rows = reportData.rows
                )
                ExcelUtils.shareFile(context, xlsx, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", reportData.title)
              },
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Excel")
            }
            OutlinedButton(
              onClick = {
                val txt = buildString {
                  appendLine(reportData.title)
                  appendLine(reportData.subtitle)
                  appendLine("------------------------------")
                  reportData.summaryPairs.forEach { (k, v) -> appendLine("$k: $v") }
                  appendLine("Total baris: ${reportData.rows.size}")
                }
                ReceiptUtils.shareText(context, reportData.title, txt)
              },
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.Share, contentDescription = "Bagikan", modifier = Modifier.size(16.dp))
            }
          }
        }
      }
    }

    items(reportData.rows.take(180)) { row ->
      Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(row.take(2).joinToString(" • "), style = MaterialTheme.typography.titleSmall)
            if (row.size > 2) {
              Text(row.drop(2).dropLast(1).joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
          Text(
            text = row.lastOrNull().orEmpty(),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
            color = WaterBluePrimary
          )
        }
      }
    }
  }
}

private fun buildReportData(
  type: ReportType,
  allPeriods: Boolean,
  periode: String,
  search: String,
  customers: List<Customer>,
  readings: List<MeterReading>,
  bills: List<Bill>,
  payments: List<Payment>,
  incomes: List<CashIncome>,
  expenses: List<CashExpense>,
  settings: AppSettings
): BuiltReportData {
  val periodeLabel = if (allPeriods) "Semua Periode" else TariffCalculator.formatPeriode(periode)
  val q = search.lowercase()

  return when (type) {
    ReportType.PELANGGAN -> {
      val list = customers.filter { q.isBlank() || it.nama.lowercase().contains(q) || it.noMeter.lowercase().contains(q) || it.alamat.lowercase().contains(q) }
      BuiltReportData(
        title = "LAPORAN DATA PELANGGAN",
        subtitle = "${settings.namaAplikasi} • ${list.size} Pelanggan",
        summaryPairs = listOf("Total" to "${list.size}", "Aktif" to "${list.count { it.aktif }}", "Nonaktif" to "${list.count { !it.aktif }}"),
        columns = listOf("No. Pel", "Nama", "Alamat", "Meter", "Status"),
        weights = listOf(0.14f, 0.28f, 0.30f, 0.14f, 0.14f),
        rows = list.map { listOf(it.noMeter, it.nama, it.alamat, "${it.meterTerakhir} m³", if (it.aktif) "Aktif" else "Nonaktif") }
      )
    }
    ReportType.AKTIF -> {
      val list = customers.filter { it.aktif && (q.isBlank() || it.nama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PELANGGAN AKTIF",
        subtitle = "Jumlah: ${list.size} Pelanggan Aktif",
        summaryPairs = listOf("Total Aktif" to "${list.size}"),
        columns = listOf("No. Pel", "Nama", "Alamat", "Golongan", "Meter"),
        weights = listOf(0.14f, 0.28f, 0.28f, 0.16f, 0.14f),
        rows = list.map { listOf(it.noMeter, it.nama, it.alamat, it.golongan, "${it.meterTerakhir} m³") }
      )
    }
    ReportType.NONAKTIF -> {
      val list = customers.filter { !it.aktif && (q.isBlank() || it.nama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PELANGGAN NONAKTIF",
        subtitle = "Jumlah: ${list.size} Pelanggan Nonaktif",
        summaryPairs = listOf("Total Nonaktif" to "${list.size}"),
        columns = listOf("No. Pel", "Nama", "Alamat", "No. HP", "Status"),
        weights = listOf(0.15f, 0.28f, 0.28f, 0.15f, 0.14f),
        rows = list.map { listOf(it.noMeter, it.nama, it.alamat, it.noHp.ifBlank { "-" }, "Nonaktif") }
      )
    }
    ReportType.PEMAKAIAN -> {
      val list = readings.filter { (allPeriods || it.periode == periode) && (q.isBlank() || it.customerNama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PEMAKAIAN AIR",
        subtitle = "Periode: $periodeLabel • ${list.size} Catatan",
        summaryPairs = listOf("Total Pemakaian" to "${list.sumOf { it.pemakaian }} m³", "Jumlah Tercatat" to "${list.size}"),
        columns = listOf("No. Pel", "Nama", "Periode", "Awal-Akhir", "Pakai"),
        weights = listOf(0.14f, 0.28f, 0.18f, 0.24f, 0.16f),
        rows = list.map { listOf(it.noMeter, it.customerNama, it.periode, "${it.meterAwal}->${it.meterAkhir}", "${it.pemakaian} m³") }
      )
    }
    ReportType.TAGIHAN -> {
      val list = bills.filter { (allPeriods || it.periode == periode) && (q.isBlank() || it.customerNama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN TAGIHAN BULANAN",
        subtitle = "Periode: $periodeLabel • ${list.size} Tagihan",
        summaryPairs = listOf(
          "Total Tagihan" to TariffCalculator.formatRupiah(list.sumOf { it.totalTagihan }),
          "Lunas" to "${list.count { it.status == "lunas" }}",
          "Belum Lunas" to "${list.count { it.status != "lunas" }}"
        ),
        columns = listOf("No. Pel", "Nama", "Periode", "Status", "Total"),
        weights = listOf(0.14f, 0.28f, 0.16f, 0.20f, 0.22f),
        rows = list.map { listOf(it.noMeter, it.customerNama, it.periode, ReceiptUtils.billStatusLabel(it.status), TariffCalculator.formatRupiah(it.totalTagihan)) }
      )
    }
    ReportType.PEMBAYARAN -> {
      val list = payments.filter { (allPeriods || it.periode == periode) && (q.isBlank() || it.customerNama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PEMBAYARAN",
        subtitle = "Periode: $periodeLabel • ${list.size} Transaksi",
        summaryPairs = listOf("Total Terbayar" to TariffCalculator.formatRupiah(list.filter { it.status == "lunas" }.sumOf { it.jumlahBayar })),
        columns = listOf("Kuitansi", "Pelanggan", "Metode", "Tanggal", "Jumlah"),
        weights = listOf(0.20f, 0.26f, 0.16f, 0.18f, 0.20f),
        rows = list.map { listOf(it.nomorKuitansi.ifBlank { "-" }, "${it.noMeter} ${it.customerNama}", it.metode, it.tanggalBayar.ifBlank { it.periode }, TariffCalculator.formatRupiah(it.jumlahBayar)) }
      )
    }
    ReportType.TUNGGAKAN -> {
      val list = bills.filter { it.status != "lunas" && (allPeriods || it.periode == periode) && (q.isBlank() || it.customerNama.lowercase().contains(q) || it.noMeter.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN TUNGGAKAN PELANGGAN",
        subtitle = "Periode: $periodeLabel • ${list.size} Tagihan Belum Lunas",
        summaryPairs = listOf("Total Tunggakan" to TariffCalculator.formatRupiah(list.sumOf { it.effectiveSisaTagihan })),
        columns = listOf("No. Pel", "Nama", "Periode", "Jatuh Tempo", "Sisa"),
        weights = listOf(0.14f, 0.28f, 0.16f, 0.20f, 0.22f),
        rows = list.map { listOf(it.noMeter, it.customerNama, it.periode, it.jatuhTempo, TariffCalculator.formatRupiah(it.effectiveSisaTagihan)) }
      )
    }
    ReportType.PEMASUKAN -> {
      val list = incomes.filter { (allPeriods || it.periode == periode) && (q.isBlank() || it.keterangan.lowercase().contains(q) || it.customerNama.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PEMASUKAN KAS",
        subtitle = "Periode: $periodeLabel • ${list.size} Transaksi",
        summaryPairs = listOf("Total Pemasukan" to TariffCalculator.formatRupiah(list.sumOf { it.nominal })),
        columns = listOf("Tanggal", "Keterangan", "Sumber", "Admin", "Nominal"),
        weights = listOf(0.16f, 0.30f, 0.16f, 0.16f, 0.22f),
        rows = list.map { listOf(it.tanggal, it.keterangan, it.sumber, it.dicatatOlehNama, TariffCalculator.formatRupiah(it.nominal)) }
      )
    }
    ReportType.PENGELUARAN -> {
      val list = expenses.filter { (allPeriods || it.periode == periode) && (q.isBlank() || it.keterangan.lowercase().contains(q) || it.kategori.lowercase().contains(q)) }
      BuiltReportData(
        title = "LAPORAN PENGELUARAN KAS",
        subtitle = "Periode: $periodeLabel • ${list.size} Transaksi",
        summaryPairs = listOf("Total Pengeluaran" to TariffCalculator.formatRupiah(list.sumOf { it.nominal })),
        columns = listOf("Tanggal", "Kategori", "Keterangan", "Admin", "Nominal"),
        weights = listOf(0.16f, 0.18f, 0.28f, 0.16f, 0.22f),
        rows = list.map { listOf(it.tanggal, it.kategori, it.keterangan, it.dicatatOlehNama, TariffCalculator.formatRupiah(it.nominal)) }
      )
    }
    ReportType.SALDO_KAS -> {
      val totalIn = incomes.filter { allPeriods || it.periode == periode }.sumOf { it.nominal }
      val totalOut = expenses.filter { allPeriods || it.periode == periode }.sumOf { it.nominal }
      val saldo = settings.saldoAwal + totalIn - totalOut
      BuiltReportData(
        title = "LAPORAN SALDO KAS PAMSIMAS",
        subtitle = "Periode: $periodeLabel",
        summaryPairs = listOf(
          "Saldo Awal" to TariffCalculator.formatRupiah(settings.saldoAwal),
          "Total Pemasukan" to TariffCalculator.formatRupiah(totalIn),
          "Total Pengeluaran" to TariffCalculator.formatRupiah(totalOut),
          "Saldo Kas Akhir" to TariffCalculator.formatRupiah(saldo)
        ),
        columns = listOf("Tanggal", "Jenis", "Keterangan", "Mutasi"),
        weights = listOf(0.18f, 0.16f, 0.42f, 0.24f),
        rows = (incomes.filter { allPeriods || it.periode == periode }.map { listOf(it.tanggal, "MASUK", it.keterangan, "+${TariffCalculator.formatRupiah(it.nominal)}") } +
          expenses.filter { allPeriods || it.periode == periode }.map { listOf(it.tanggal, "KELUAR", "[${it.kategori}] ${it.keterangan}", "-${TariffCalculator.formatRupiah(it.nominal)}") })
          .sortedByDescending { it.firstOrNull() ?: "" }
      )
    }
    ReportType.PER_ADMIN -> {
      val grouped = payments
        .filter { (allPeriods || it.periode == periode) && it.status == "lunas" }
        .groupBy { it.namaPetugas.ifBlank { it.diverifikasiOleh }.ifBlank { "Admin" } }
      val total = grouped.values.flatten().sumOf { it.jumlahBayar }
      BuiltReportData(
        title = "LAPORAN TRANSAKSI PER ADMIN",
        subtitle = "Periode: $periodeLabel • ${grouped.size} Petugas",
        summaryPairs = listOf("Total Penerimaan" to TariffCalculator.formatRupiah(total)),
        columns = listOf("Nama Admin", "Jumlah Transaksi", "Tunai", "Transfer", "Total"),
        weights = listOf(0.28f, 0.16f, 0.18f, 0.18f, 0.20f),
        rows = grouped.entries.map { (adminName, list) ->
          val tunai = list.filter { it.metode == "tunai" }.sumOf { it.jumlahBayar }
          val trf = list.filter { it.metode == "transfer" }.sumOf { it.jumlahBayar }
          listOf(adminName, "${list.size} tx", TariffCalculator.formatRupiah(tunai), TariffCalculator.formatRupiah(trf), TariffCalculator.formatRupiah(list.sumOf { it.jumlahBayar }))
        }
      )
    }
  }
}

@Composable
private fun ReportLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold))
  }
}
