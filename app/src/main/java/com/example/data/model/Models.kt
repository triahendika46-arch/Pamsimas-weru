package com.example.data.model

import com.example.domain.TariffCalculator
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class UserRole(val key: String, val label: String) {
  ADMIN_SUPER("admin_super", "Admin Super"),
  ADMIN("admin", "Admin Biasa"),
  PELANGGAN("pelanggan", "Pelanggan")
}

enum class WriteResultStatus {
  SYNCED_ONLINE,
  QUEUED_OFFLINE
}

data class SyncMetadataState(
  val isOnline: Boolean = true,
  val isFromCache: Boolean = false,
  val hasPendingWrites: Boolean = false,
  val localPendingCount: Int = 0,
  val conflictCount: Int = 0,
  val lastSyncStatus: String = "Tersinkron"
)

data class SnapshotData<T>(
  val data: T,
  val isFromCache: Boolean = false,
  val hasPendingWrites: Boolean = false
)

@IgnoreExtraProperties
data class TariffTier(
  val namaGolongan: String = "Golongan 1",
  val minM3: Long = 1L,
  val maxM3: Long? = 7L,
  val tarifPerM3: Long = TariffCalculator.DEFAULT_TARIF_PER_M3,
  val biayaTambahan: Long = TariffCalculator.DEFAULT_BIAYA_TAMBAHAN
)

@IgnoreExtraProperties
data class UserProfile(
  @DocumentId val id: String = "",
  val uid: String = "",
  val username: String = "",
  val email: String = "",
  val nama: String = "",
  val role: String = "pelanggan",
  val customerId: String = "",
  val noPelanggan: String = "",
  val aktif: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class AdminUser(
  @DocumentId val id: String = "",
  val uid: String = "",
  val username: String = "",
  val email: String = "",
  val nama: String = "",
  val noHp: String = "",
  val alamat: String = "",
  val role: String = "admin", // "admin_super" | "super_admin" | "admin"
  val aktif: Boolean = true,
  val izinKelolaPelanggan: Boolean = true,
  val izinEditPelanggan: Boolean = true,
  val izinHapusPelanggan: Boolean = false,
  val izinCatatMeter: Boolean = true,
  val izinBuatTagihan: Boolean = true,
  val izinInputPembayaran: Boolean = true,
  val izinLaporan: Boolean = true,
  val izinKeuangan: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
) {
  val isSuper: Boolean get() = role == "admin_super" || role == "super_admin"
}

@IgnoreExtraProperties
data class Customer(
  @DocumentId val id: String = "",
  val nama: String = "",
  val noMeter: String = "", // Nomor Pelanggan unik, e.g. P01..P170
  val username: String = "", // Username unik pelanggan, e.g. p01
  val alamat: String = "",
  val rtRw: String = "",
  val golongan: String = "rumah_tangga", // rumah_tangga | usaha | sosial | khusus
  val noHp: String = "",
  val emailPelanggan: String = "",
  val ownerUid: String = "",
  val aktif: Boolean = true,
  val meterTerakhir: Long = 0L,
  val saldoKredit: Long = 0L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CustomerRequest(
  @DocumentId val id: String = "",
  val uid: String = "",
  val email: String = "",
  val nama: String = "",
  val noMeter: String = "",
  val username: String = "",
  val alamat: String = "",
  val rtRw: String = "",
  val noHp: String = "",
  val status: String = "menunggu",
  val catatanAdmin: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class MeterReading(
  @DocumentId val id: String = "",
  val customerId: String = "",
  val customerNama: String = "",
  val noMeter: String = "",
  val customerOwnerUid: String = "",
  val customerEmail: String = "",
  val periode: String = "",
  val bulan: Int = 1,
  val tahun: Int = 2026,
  val meterAwal: Long = 0L,
  val meterAkhir: Long = 0L,
  val pemakaian: Long = 0L,
  val tanggalCatat: String = "",
  val namaPetugas: String = "",
  val catatan: String = "",
  val isKoreksi: Boolean = false,
  val catatanAudit: String = "",
  val dicatatOlehUid: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class Bill(
  @DocumentId val id: String = "",
  val customerId: String = "",
  val customerNama: String = "",
  val noMeter: String = "",
  val rtRw: String = "",
  val alamat: String = "",
  val customerOwnerUid: String = "",
  val customerEmail: String = "",
  val readingId: String = "",
  val periode: String = "",
  val bulan: Int = 1,
  val tahun: Int = 2026,
  val meterAwal: Long = 0L,
  val meterAkhir: Long = 0L,
  val pemakaian: Long = 0L,
  val tarifPerM3: Long = TariffCalculator.DEFAULT_TARIF_PER_M3,
  val biayaPemakaian: Long = 0L,
  val biayaBeban: Long = 0L,
  val biayaTambahan: Long = 0L,
  val namaGolonganTarif: String = "",
  val totalTagihan: Long = 0L,
  val jumlahDibayar: Long = 0L,
  val sisaTagihan: Long = 0L,
  val kelebihanBayar: Long = 0L,
  val saldoKreditDigunakan: Long = 0L,
  val totalUangDiterima: Long = 0L,
  val jatuhTempo: String = "",
  val status: String = "belum_lunas", // belum_lunas | belum_bayar | kurang_bayar | dibayar_sebagian | menunggu_verifikasi | lunas | lebih_bayar | terlambat | ditolak
  val metodePembayaran: String = "",
  val tanggalBayar: String = "",
  val keteranganTransaksi: String = "",
  val namaPetugas: String = "",
  val namaPengirimTransfer: String = "",
  val bankPengirim: String = "",
  val catatanTransfer: String = "",
  val proofImageBase64: String = "",
  val alasanPenolakan: String = "",
  val nomorKuitansi: String = "",
  @ServerTimestamp val dibayarPada: Timestamp? = null,
  val diverifikasiOleh: String = "",
  val riwayatPerubahan: List<String> = emptyList(),
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
) {
  val isSettled: Boolean get() = status == "lunas" || status == "lebih_bayar"
  val effectiveBiayaTambahan: Long get() = if (biayaTambahan != 0L) biayaTambahan else biayaBeban
  val effectiveSisaTagihan: Long get() = if (isSettled) 0L else (totalTagihan - jumlahDibayar).coerceAtLeast(0L)
}

@IgnoreExtraProperties
data class Payment(
  @DocumentId val id: String = "",
  val clientTxId: String = "",
  val billId: String = "",
  val customerId: String = "",
  val customerNama: String = "",
  val noMeter: String = "",
  val customerOwnerUid: String = "",
  val customerEmail: String = "",
  val periode: String = "",
  val pemakaian: Long = 0L,
  val meterAwal: Long = 0L,
  val meterAkhir: Long = 0L,
  val biayaPemakaian: Long = 0L,
  val biayaBeban: Long = 0L,
  val jumlahBayar: Long = 0L,
  val kelebihanBayar: Long = 0L,
  val saldoKreditDigunakan: Long = 0L,
  val metode: String = "tunai", // tunai | transfer | lainnya
  val jenisPembayaran: String = "penuh", // penuh | sebagian | tunggakan | lebih_bayar
  val status: String = "lunas", // menunggu_verifikasi | lunas | ditolak
  val nomorKuitansi: String = "",
  val tanggalBayar: String = "",
  val namaPetugas: String = "",
  val namaPengirim: String = "",
  val bankPengirim: String = "",
  val catatan: String = "",
  val proofImageBase64: String = "",
  val diverifikasiOleh: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CashIncome(
  @DocumentId val id: String = "",
  val sumber: String = "tagihan_air", // tagihan_air | lainnya
  val paymentId: String = "",
  val billId: String = "",
  val customerId: String = "",
  val customerNama: String = "",
  val nominal: Long = 0L,
  val tanggal: String = "",
  val periode: String = "",
  val keterangan: String = "",
  val dicatatOlehUid: String = "",
  val dicatatOlehNama: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CashExpense(
  @DocumentId val id: String = "",
  val kategori: String = "operasional", // perlengkapan | perawatan | operasional | gaji_petugas | lainnya
  val nominal: Long = 0L,
  val tanggal: String = "",
  val periode: String = "",
  val keterangan: String = "",
  val buktiBase64: String = "",
  val dicatatOlehUid: String = "",
  val dicatatOlehNama: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class AppSettings(
  @DocumentId val id: String = "pamsimas",
  val namaAplikasi: String = "PAMSIMAS WERU MAJU",
  val namaPengelola: String = "HENDIKA WP",
  val tarifPerM3: Long = TariffCalculator.DEFAULT_TARIF_PER_M3,
  val biayaTambahan: Long = TariffCalculator.DEFAULT_BIAYA_TAMBAHAN,
  val biayaTambahanNolM3: Long = 0L,
  val tariffTiers: List<TariffTier> = TariffCalculator.defaultTiers(),
  val tanggalMulaiBerlakuTarif: String = "2026-01-01",
  val tariffTiersBerikutnya: List<TariffTier> = emptyList(),
  val biayaTambahanNolM3Berikutnya: Long = 0L,
  val tanggalBerikutnyaMulaiBerlaku: String = "",
  val terapkanBiayaTambahanSemua: Boolean = false,
  val modeBiayaTambahan: String = "dibawah_batas", // bertingkat | semua | dibawah_batas | golongan_tertentu | tidak_ada
  val golonganTargetBiaya: List<String> = listOf("rumah_tangga", "usaha"),
  val batasPemakaianBeban: Long = TariffCalculator.DEFAULT_BATAS_BEBAN_M3,
  val periodeMulaiBerlaku: String = "2026-01",
  val tarifBerikutnyaPerM3: Long = 0L,
  val biayaTambahanBerikutnya: Long = 0L,
  val modeBiayaTambahanBerikutnya: String = "",
  val golonganTargetBerikutnya: List<String> = emptyList(),
  val periodeBerikutnyaMulaiBerlaku: String = "",
  val riwayatTarif: List<String> = emptyList(),
  val tanggalJatuhTempo: Int = TariffCalculator.DEFAULT_JATUH_TEMPO_TANGGAL,
  val saldoAwal: Long = 0L,
  val namaBank: String = "Bank BRI",
  val nomorRekening: String = "Belum diatur oleh Admin Super",
  val atasNama: String = "PAMSIMAS WERU MAJU (HENDIKA WP)",
  val kontakAdmin: String = "-",
  val catatanPembayaran: String = "Sertakan nama dan nomor pelanggan pada berita transfer.",
  val lastBackupInfo: String = "",
  @ServerTimestamp val updatedAt: Timestamp? = null
)

// Alias preserved for any references expecting AppConfig
typealias AppConfig = AppSettings

@IgnoreExtraProperties
data class Announcement(
  @DocumentId val id: String = "",
  val judul: String = "",
  val isi: String = "",
  val prioritas: String = "info", // info | penting | darurat
  val aktif: Boolean = true,
  val tanggal: String = "",
  val dibuatOlehUid: String = "",
  val dibuatOlehNama: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class ActivityLog(
  @DocumentId val id: String = "",
  val actorUid: String = "",
  val actorEmail: String = "",
  val actorNama: String = "",
  val actorRole: String = "",
  val aksi: String = "",
  val targetCollection: String = "",
  val targetId: String = "",
  val detail: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null
)

@IgnoreExtraProperties
data class SyncQueueItem(
  @DocumentId val id: String = "",
  val txId: String = "",
  val actorUid: String = "",
  val jenisOperasi: String = "", // CATAT_METER | BUAT_TAGIHAN | PEMBAYARAN | PEMASUKAN | PENGELUARAN | PELANGGAN
  val targetCollection: String = "",
  val targetId: String = "",
  val summary: String = "",
  val expectedRemoteUpdatedAtMillis: Long = 0L,
  val payloadJson: String = "",
  val status: String = "pending", // pending | synced | conflict | failed
  val conflictNote: String = "",
  val remoteSummary: String = "",
  val createdAtMillis: Long = 0L,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CustomerImportRow(
  val rowNumber: Int,
  val noPelanggan: String,
  val nama: String,
  val alamat: String,
  val statusValidasi: String, // OK | DUPLIKAT_FILE | SUDAH_ADA | ERROR
  val pesanError: String = ""
)

data class ImportReport(
  val totalRows: Int,
  val validRows: Int,
  val importedCount: Int,
  val skippedDuplicateCount: Int,
  val failedCount: Int,
  val details: List<String>
)

data class CustomerAccountIssue(
  val customerId: String,
  val noPelanggan: String,
  val nama: String,
  val username: String,
  val status: String, // TERTAUT | SIAP_EMAIL | BELUM_TERTAUT | DUPLIKAT_USERNAME | NONAKTIF
  val detail: String
)

data class CustomerAccountDiagnosticReport(
  val totalPelanggan: Int = 0,
  val targetSeedCount: Int = 170,
  val seedLengkapP01SampaiP170: Boolean = false,
  val sudahTertautUidCount: Int = 0,
  val siapAktivasiEmailCount: Int = 0,
  val belumTertautCount: Int = 0,
  val usernameTerisiCount: Int = 0,
  val p01Status: String = "",
  val authProviderSummary: String = "",
  val rulesSummary: String = "",
  val issues: List<CustomerAccountIssue> = emptyList(),
  val testedAtLabel: String = ""
)
