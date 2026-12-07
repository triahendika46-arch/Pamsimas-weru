package com.example.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.Customer
import com.example.data.model.Payment
import com.example.domain.TariffCalculator
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object PdfUtils {

  private const val PAGE_WIDTH = 595 // A4
  private const val PAGE_HEIGHT = 842
  private const val MARGIN_X = 36f
  private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

  fun createBillPdf(context: Context, bill: Bill, settings: AppSettings): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    var y = drawHeader(
      canvas = canvas,
      title = "RINCIAN TAGIHAN AIR BERSIH",
      subtitle = "${settings.namaAplikasi} • Pengelola: ${settings.namaPengelola}"
    )

    val rows = listOf(
      "No. Pelanggan" to bill.noMeter,
      "Nama Pelanggan" to bill.customerNama,
      "Alamat" to (bill.alamat.ifBlank { bill.rtRw.ifBlank { "Dusun Weru" } }),
      "Periode Tagihan" to TariffCalculator.formatPeriode(bill.periode),
      "Jatuh Tempo" to "Tanggal ${settings.tanggalJatuhTempo} (${bill.jatuhTempo.ifBlank { TariffCalculator.dueDateString(bill.periode, settings.tanggalJatuhTempo) }})",
      "Status" to ReceiptUtils.billStatusLabel(bill.status)
    )
    y = drawKeyValueBlock(canvas, y, rows)

    y += 14f
    y = drawSectionTitle(canvas, y, "Rincian Pemakaian & Tarif")
    val calcRows = buildList {
      add("Meter Awal" to "${bill.meterAwal} m³")
      add("Meter Akhir" to "${bill.meterAkhir} m³")
      add("Pemakaian Air" to "${bill.pemakaian} m³")
      if (bill.namaGolonganTarif.isNotBlank()) {
        add("Golongan Tarif" to bill.namaGolonganTarif)
      }
      add("Tarif Berlaku" to "${TariffCalculator.formatRupiah(bill.tarifPerM3)} / m³")
      add("Biaya Pemakaian Air" to TariffCalculator.formatRupiah(bill.biayaPemakaian))
      add("Biaya Tambahan Bulanan" to TariffCalculator.formatRupiah(bill.effectiveBiayaTambahan))
      add("TOTAL TAGIHAN" to TariffCalculator.formatRupiah(bill.totalTagihan))
      if (bill.saldoKreditDigunakan > 0L) {
        add("Potongan Saldo Kredit" to TariffCalculator.formatRupiah(bill.saldoKreditDigunakan))
      }
      add("Sudah Dibayar" to TariffCalculator.formatRupiah(bill.jumlahDibayar))
      if (bill.kelebihanBayar > 0L) {
        add("Kelebihan (Masuk Saldo Kredit)" to TariffCalculator.formatRupiah(bill.kelebihanBayar))
      }
      add("SISA TAGIHAN" to TariffCalculator.formatRupiah(bill.effectiveSisaTagihan))
    }
    y = drawKeyValueBlock(canvas, y, calcRows, highlightLast = true)

    y += 16f
    y = drawSectionTitle(canvas, y, "Informasi Pembayaran")
    val payInfo = listOf(
      "Bank / Tujuan" to "${settings.namaBank} - ${settings.nomorRekening}",
      "Atas Nama" to settings.atasNama,
      "Kontak Pengelola" to settings.kontakAdmin,
      "Catatan" to settings.catatanPembayaran
    )
    y = drawKeyValueBlock(canvas, y, payInfo)

    drawFooter(canvas, 1, "Dicetak pada ${TariffCalculator.currentDateId()}")
    doc.finishPage(page)

    return saveDocumentToCache(
      context,
      doc,
      "Tagihan_${bill.noMeter}_${bill.periode}.pdf"
    )
  }

  fun createReceiptPdf(
    context: Context,
    bill: Bill? = null,
    payment: Payment? = null,
    settings: AppSettings = AppSettings()
  ): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    val noKuitansi = bill?.nomorKuitansi ?: payment?.nomorKuitansi ?: "-"
    val periode = bill?.periode ?: payment?.periode ?: TariffCalculator.currentPeriode()
    val nama = bill?.customerNama ?: payment?.customerNama ?: "-"
    val noPel = bill?.noMeter ?: payment?.noMeter ?: "-"
    val awal = bill?.meterAwal ?: payment?.meterAwal ?: 0L
    val akhir = bill?.meterAkhir ?: payment?.meterAkhir ?: 0L
    val pakai = bill?.pemakaian ?: payment?.pemakaian ?: 0L
    val biayaAir = bill?.biayaPemakaian ?: payment?.biayaPemakaian ?: 0L
    val biayaTambah = bill?.effectiveBiayaTambahan ?: payment?.biayaBeban ?: 0L
    val bayar = payment?.jumlahBayar ?: bill?.totalTagihan ?: 0L
    val kreditDigunakan = payment?.saldoKreditDigunakan ?: bill?.saldoKreditDigunakan ?: 0L
    val lebihBayar = payment?.kelebihanBayar ?: bill?.kelebihanBayar ?: 0L
    val metode = (payment?.metode ?: bill?.metodePembayaran ?: "tunai").uppercase()
    val petugas = (payment?.namaPetugas ?: payment?.diverifikasiOleh ?: bill?.namaPetugas?.ifBlank { null } ?: bill?.diverifikasiOleh).orEmpty().ifBlank { settings.namaPengelola }
    val tanggal = payment?.tanggalBayar?.ifBlank { null }
      ?: bill?.tanggalBayar?.ifBlank { null }
      ?: ReceiptUtils.formatTimestamp(payment?.updatedAt ?: payment?.createdAt ?: bill?.dibayarPada)

    var y = drawHeader(
      canvas = canvas,
      title = "KUITANSI RESMI PEMBAYARAN AIR",
      subtitle = "${settings.namaAplikasi} • Pengelola: ${settings.namaPengelola}"
    )

    val rows = buildList {
      add("Nomor Kuitansi" to noKuitansi)
      add("Tanggal Pembayaran" to tanggal)
      add("No. Pelanggan" to noPel)
      add("Nama Pelanggan" to nama)
      add("Periode Tagihan" to TariffCalculator.formatPeriode(periode))
      if (!bill?.namaGolonganTarif.isNullOrBlank()) {
        add("Golongan Tarif" to bill!!.namaGolonganTarif)
      }
      add("Meter Awal -> Akhir" to "$awal m³ -> $akhir m³ ($pakai m³)")
      add("Biaya Pemakaian Air" to TariffCalculator.formatRupiah(biayaAir))
      add("Biaya Tambahan" to TariffCalculator.formatRupiah(biayaTambah))
      if (kreditDigunakan > 0L) {
        add("Potongan Saldo Kredit" to TariffCalculator.formatRupiah(kreditDigunakan))
      }
      if (lebihBayar > 0L) {
        add("Kelebihan (Saldo Kredit)" to TariffCalculator.formatRupiah(lebihBayar))
      }
      add("Metode Pembayaran" to metode)
      add("Petugas Penerima" to petugas)
      add("JUMLAH DIBAYAR" to TariffCalculator.formatRupiah(bayar))
    }
    drawKeyValueBlock(canvas, y, rows, highlightLast = true)
    drawFooter(canvas, 1, "Sah • Simpan sebagai bukti pembayaran resmi PAMSIMAS Weru Maju")

    doc.finishPage(page)
    return saveDocumentToCache(context, doc, "Kuitansi_${noKuitansi.ifBlank { noPel }}.pdf")
  }

  fun createCustomersPdf(
    context: Context,
    customers: List<Customer>,
    filterLabel: String
  ): File {
    val rows = customers.mapIndexed { index, cust ->
      listOf(
        (index + 1).toString(),
        cust.noMeter,
        cust.nama.take(24),
        cust.alamat.ifBlank { cust.rtRw }.take(26),
        cust.meterTerakhir.toString() + " m³",
        if (cust.aktif) "Aktif" else "Nonaktif"
      )
    }
    return createReportPdf(
      context = context,
      reportTitle = "DAFTAR PELANGGAN PAMSIMAS WERU MAJU",
      subtitle = "Filter: $filterLabel • Total: ${customers.size} Pelanggan",
      summaryPairs = listOf(
        "Pelanggan Aktif" to "${customers.count { it.aktif }}",
        "Pelanggan Nonaktif" to "${customers.count { !it.aktif }}"
      ),
      columns = listOf("No", "No. Pel", "Nama", "Alamat", "Meter", "Status"),
      columnWeights = listOf(0.07f, 0.14f, 0.28f, 0.27f, 0.12f, 0.12f),
      rows = rows,
      fileName = "Daftar_Pelanggan_PAMSIMAS_Weru_Maju.pdf"
    )
  }

  fun createReportPdf(
    context: Context,
    reportTitle: String,
    subtitle: String,
    summaryPairs: List<Pair<String, String>>,
    columns: List<String>,
    columnWeights: List<Float>,
    rows: List<List<String>>,
    fileName: String
  ): File {
    val doc = PdfDocument()
    var pageNumber = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
    var canvas = page.canvas

    var y = drawHeader(canvas, reportTitle, subtitle)
    if (summaryPairs.isNotEmpty()) {
      y = drawKeyValueBlock(canvas, y, summaryPairs)
      y += 12f
    }

    y = drawTableHeader(canvas, y, columns, columnWeights)
    val bodyPaint = Paint().apply {
      color = Color.parseColor("#1E293B")
      textSize = 9f
      isAntiAlias = true
    }
    val linePaint = Paint().apply {
      color = Color.parseColor("#E2E8F0")
      strokeWidth = 0.8f
    }

    rows.forEach { row ->
      if (y > PAGE_HEIGHT - 56f) {
        drawFooter(canvas, pageNumber, "Dicetak pada ${TariffCalculator.currentDateId()}")
        doc.finishPage(page)
        pageNumber++
        page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        canvas = page.canvas
        y = 42f
        y = drawTableHeader(canvas, y, columns, columnWeights)
      }
      var x = MARGIN_X
      columns.indices.forEach { colIdx ->
        val colWidth = CONTENT_WIDTH * columnWeights.getOrElse(colIdx) { 1f / columns.size }
        val raw = row.getOrElse(colIdx) { "" }
        val clipped = clipToWidth(raw, bodyPaint, colWidth - 6f)
        canvas.drawText(clipped, x + 3f, y + 12f, bodyPaint)
        x += colWidth
      }
      y += 18f
      canvas.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, linePaint)
    }

    drawFooter(canvas, pageNumber, "PAMSIMAS WERU MAJU by HENDIKA WP • ${TariffCalculator.currentDateId()}")
    doc.finishPage(page)

    return saveDocumentToCache(context, doc, fileName)
  }

  fun printPdfFile(context: Context, pdfFile: File, jobName: String) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    val adapter = object : PrintDocumentAdapter() {
      override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback?,
        extras: Bundle?
      ) {
        if (cancellationSignal?.isCanceled == true) {
          callback?.onLayoutCancelled()
          return
        }
        val info = PrintDocumentInfo.Builder(pdfFile.name)
          .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
          .build()
        callback?.onLayoutFinished(info, true)
      }

      override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback?
      ) {
        try {
          FileInputStream(pdfFile).use { input ->
            FileOutputStream(destination?.fileDescriptor).use { output ->
              input.copyTo(output)
            }
          }
          callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
          callback?.onWriteFailed(e.message)
        }
      }
    }
    printManager.print(jobName, adapter, null)
  }

  private fun saveDocumentToCache(context: Context, doc: PdfDocument, fileName: String): File {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
    val outFile = File(dir, safeName)
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  private fun drawHeader(canvas: android.graphics.Canvas, title: String, subtitle: String): Float {
    val bgPaint = Paint().apply { color = Color.parseColor("#0457C1") }
    canvas.drawRoundRect(MARGIN_X, 32f, PAGE_WIDTH - MARGIN_X, 92f, 10f, 10f, bgPaint)

    val titlePaint = Paint().apply {
      color = Color.WHITE
      textSize = 14f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      isAntiAlias = true
    }
    val subPaint = Paint().apply {
      color = Color.parseColor("#E0F2FE")
      textSize = 9.5f
      isAntiAlias = true
    }
    canvas.drawText(title, MARGIN_X + 14f, 56f, titlePaint)
    canvas.drawText(subtitle, MARGIN_X + 14f, 75f, subPaint)
    return 110f
  }

  private fun drawSectionTitle(canvas: android.graphics.Canvas, startY: Float, title: String): Float {
    val paint = Paint().apply {
      color = Color.parseColor("#0457C1")
      textSize = 11.5f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      isAntiAlias = true
    }
    canvas.drawText(title, MARGIN_X, startY, paint)
    return startY + 14f
  }

  private fun drawKeyValueBlock(
    canvas: android.graphics.Canvas,
    startY: Float,
    pairs: List<Pair<String, String>>,
    highlightLast: Boolean = false
  ): Float {
    var y = startY
    val labelPaint = Paint().apply {
      color = Color.parseColor("#475569")
      textSize = 10f
      isAntiAlias = true
    }
    val valuePaint = Paint().apply {
      color = Color.parseColor("#0F172A")
      textSize = 10f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      isAntiAlias = true
    }
    val boldLinePaint = Paint().apply {
      color = Color.parseColor("#0457C1")
      textSize = 11.5f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      isAntiAlias = true
    }
    val dividerPaint = Paint().apply {
      color = Color.parseColor("#E2E8F0")
      strokeWidth = 0.8f
    }

    pairs.forEachIndexed { idx, (label, value) ->
      val isLast = highlightLast && idx == pairs.lastIndex
      val lPaint = if (isLast) boldLinePaint else labelPaint
      val vPaint = if (isLast) boldLinePaint else valuePaint
      canvas.drawText(label, MARGIN_X, y + 12f, lPaint)
      val valClipped = clipToWidth(value, vPaint, CONTENT_WIDTH * 0.58f)
      val valWidth = vPaint.measureText(valClipped)
      canvas.drawText(valClipped, PAGE_WIDTH - MARGIN_X - valWidth, y + 12f, vPaint)
      y += 18f
      canvas.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, dividerPaint)
    }
    return y
  }

  private fun drawTableHeader(
    canvas: android.graphics.Canvas,
    startY: Float,
    columns: List<String>,
    weights: List<Float>
  ): Float {
    val bgPaint = Paint().apply { color = Color.parseColor("#EFF6FF") }
    canvas.drawRect(MARGIN_X, startY, PAGE_WIDTH - MARGIN_X, startY + 20f, bgPaint)
    val paint = Paint().apply {
      color = Color.parseColor("#0457C1")
      textSize = 9.5f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      isAntiAlias = true
    }
    var x = MARGIN_X
    columns.forEachIndexed { idx, title ->
      val colW = CONTENT_WIDTH * weights.getOrElse(idx) { 1f / columns.size }
      canvas.drawText(clipToWidth(title, paint, colW - 6f), x + 3f, startY + 13f, paint)
      x += colW
    }
    return startY + 22f
  }

  private fun drawFooter(canvas: android.graphics.Canvas, pageNumber: Int, note: String) {
    val paint = Paint().apply {
      color = Color.parseColor("#64748B")
      textSize = 8.5f
      isAntiAlias = true
    }
    canvas.drawText(note, MARGIN_X, PAGE_HEIGHT - 24f, paint)
    val pageText = "Halaman $pageNumber"
    val width = paint.measureText(pageText)
    canvas.drawText(pageText, PAGE_WIDTH - MARGIN_X - width, PAGE_HEIGHT - 24f, paint)
  }

  private fun clipToWidth(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.substring(0, end) + "...") > maxWidth) {
      end--
    }
    return text.substring(0, end.coerceAtLeast(1)) + "..."
  }
}
