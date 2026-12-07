package com.example.util

import android.content.Context
import android.content.Intent
import com.example.data.model.Bill
import com.example.data.model.Payment
import com.example.domain.TariffCalculator
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

object ReceiptUtils {
  fun formatTimestamp(ts: Timestamp?): String {
    if (ts == null) return "-"
    val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
    return sdf.format(ts.toDate())
  }

  fun billStatusLabel(status: String): String = when (status) {
    "lunas" -> "Lunas"
    "lebih_bayar" -> "Lebih Bayar"
    "kurang_bayar", "dibayar_sebagian" -> "Kurang Bayar"
    "menunggu_verifikasi" -> "Menunggu Verifikasi"
    "terlambat" -> "Terlambat"
    "ditolak" -> "Ditolak"
    else -> "Belum Lunas"
  }

  fun buildReceiptShareText(bill: Bill): String {
    val periodeText = TariffCalculator.formatPeriode(bill.periode)
    val tglBayar = formatTimestamp(bill.dibayarPada ?: bill.updatedAt)
    val metode = when (bill.metodePembayaran) {
      "tunai" -> "Tunai"
      "transfer" -> "Transfer Bank"
      "lainnya" -> "Lainnya"
      else -> "-"
    }
    return buildString {
      appendLine("====================================")
      appendLine("    KUITANSI RESMI PEMBAYARAN AIR")
      appendLine("  PAMSIMAS WERU MAJU by HENDIKA WP")
      appendLine("    Dusun Weru - ${billStatusLabel(bill.status)}")
      appendLine("====================================")
      appendLine("No. Kuitansi : ${bill.nomorKuitansi.ifBlank { "-" }}")
      appendLine("Periode      : $periodeText")
      appendLine("Pelanggan    : ${bill.customerNama}")
      appendLine("No. Pelanggan: ${bill.noMeter}")
      if (bill.alamat.isNotBlank()) appendLine("Alamat       : ${bill.alamat}")
      if (bill.rtRw.isNotBlank()) appendLine("Wilayah      : ${bill.rtRw}")
      appendLine("------------------------------------")
      appendLine("Meter Awal   : ${bill.meterAwal} m3")
      appendLine("Meter Akhir  : ${bill.meterAkhir} m3")
      appendLine("Pemakaian    : ${bill.pemakaian} m3")
      if (bill.namaGolonganTarif.isNotBlank()) {
        appendLine("Golongan     : ${bill.namaGolonganTarif}")
      }
      appendLine("Biaya Air    : ${TariffCalculator.formatRupiah(bill.biayaPemakaian)} (@${TariffCalculator.formatRupiah(bill.tarifPerM3)}/m3)")
      appendLine("Biaya Tambah : ${TariffCalculator.formatRupiah(bill.effectiveBiayaTambahan)}")
      appendLine("TOTAL TAGIHAN: ${TariffCalculator.formatRupiah(bill.totalTagihan)}")
      if (bill.saldoKreditDigunakan > 0L) {
        appendLine("PAKAI KREDIT : ${TariffCalculator.formatRupiah(bill.saldoKreditDigunakan)}")
      }
      if (bill.jumlahDibayar > 0L) {
        appendLine("DIBAYAR      : ${TariffCalculator.formatRupiah(bill.jumlahDibayar)}")
        appendLine("SISA TAGIHAN : ${TariffCalculator.formatRupiah(bill.effectiveSisaTagihan)}")
      }
      if (bill.kelebihanBayar > 0L) {
        appendLine("LEBIH BAYAR  : ${TariffCalculator.formatRupiah(bill.kelebihanBayar)} (Masuk Saldo Kredit)")
      }
      appendLine("------------------------------------")
      appendLine("Metode Bayar : $metode")
      appendLine("Waktu Bayar  : ${bill.tanggalBayar.ifBlank { tglBayar }}")
      appendLine("Petugas/Admin: ${bill.namaPetugas.ifBlank { bill.diverifikasiOleh }.ifBlank { "Hendika WP" }}")
      appendLine("====================================")
      appendLine("Terima kasih telah menjaga air bersih Dusun Weru.")
    }
  }

  fun buildPaymentReceiptShareText(payment: Payment): String {
    val periodeText = TariffCalculator.formatPeriode(payment.periode)
    val tglBayar = payment.tanggalBayar.ifBlank { formatTimestamp(payment.updatedAt ?: payment.createdAt) }
    val metode = when (payment.metode) {
      "tunai" -> "Tunai"
      "transfer" -> "Transfer Bank"
      "lainnya" -> "Lainnya"
      else -> payment.metode
    }
    return buildString {
      appendLine("====================================")
      appendLine("    KUITANSI RESMI PEMBAYARAN AIR")
      appendLine("  PAMSIMAS WERU MAJU by HENDIKA WP")
      appendLine("====================================")
      appendLine("No. Kuitansi : ${payment.nomorKuitansi.ifBlank { "-" }}")
      appendLine("Periode      : $periodeText")
      appendLine("Pelanggan    : ${payment.customerNama}")
      appendLine("No. Pelanggan: ${payment.noMeter}")
      appendLine("------------------------------------")
      appendLine("Meter        : ${payment.meterAwal} -> ${payment.meterAkhir} m3 (${payment.pemakaian} m3)")
      appendLine("Biaya Air    : ${TariffCalculator.formatRupiah(payment.biayaPemakaian)}")
      appendLine("Biaya Tambah : ${TariffCalculator.formatRupiah(payment.biayaBeban)}")
      appendLine("TOTAL BAYAR  : ${TariffCalculator.formatRupiah(payment.jumlahBayar)}")
      if (payment.saldoKreditDigunakan > 0L) {
        appendLine("PAKAI KREDIT : ${TariffCalculator.formatRupiah(payment.saldoKreditDigunakan)}")
      }
      if (payment.kelebihanBayar > 0L) {
        appendLine("LEBIH BAYAR  : ${TariffCalculator.formatRupiah(payment.kelebihanBayar)} (Masuk Saldo Kredit)")
      }
      appendLine("Metode       : $metode (${payment.jenisPembayaran})")
      appendLine("Tanggal      : $tglBayar")
      appendLine("Petugas      : ${payment.namaPetugas.ifBlank { payment.diverifikasiOleh }.ifBlank { "Hendika WP" }}")
      appendLine("====================================")
    }
  }

  fun shareText(context: Context, title: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, title)
      putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, title))
  }
}
