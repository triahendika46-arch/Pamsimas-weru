package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.unwrapFirestoreException
import com.example.data.model.ActivityLog
import com.example.data.model.AdminUser
import com.example.data.model.Announcement
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.CashExpense
import com.example.data.model.CashIncome
import com.example.data.model.Customer
import com.example.data.model.CustomerRequest
import com.example.data.model.ImportReport
import com.example.data.model.MeterReading
import com.example.data.model.Payment
import com.example.data.model.SnapshotData
import com.example.data.model.SyncMetadataState
import com.example.data.model.SyncQueueItem
import com.example.data.model.TariffTier
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.WriteResultStatus
import com.example.data.network.ConnectivityObserver
import com.example.data.offline.OfflineSyncStore
import com.example.data.repository.PamsimasFinanceRepository
import com.example.data.repository.PamsimasRepository
import com.example.domain.TariffCalculator
import com.example.util.ExcelUtils
import com.example.util.ParsedImportPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}

class AdminViewModel(
  private val repository: PamsimasRepository,
  private val financeRepository: PamsimasFinanceRepository,
  private val offlineSyncStore: OfflineSyncStore,
  private val connectivityObserver: ConnectivityObserver,
  private val appContext: Context,
  val currentAdminName: String,
  val currentAdminRole: UserRole = UserRole.ADMIN_SUPER,
  val currentAdminProfile: AdminUser? = null
) : ViewModel() {

  val isSuperAdmin: Boolean = currentAdminRole == UserRole.ADMIN_SUPER
  val canManageCustomers: Boolean = isSuperAdmin || (currentAdminProfile?.izinKelolaPelanggan ?: true)
  val canEditCustomers: Boolean = isSuperAdmin || (currentAdminProfile?.izinEditPelanggan ?: true)
  val canDeleteCustomers: Boolean = isSuperAdmin || (currentAdminProfile?.izinHapusPelanggan ?: false)
  val canRecordMeter: Boolean = isSuperAdmin || (currentAdminProfile?.izinCatatMeter ?: true)
  val canCreateBills: Boolean = isSuperAdmin || (currentAdminProfile?.izinBuatTagihan ?: true)
  val canInputPayments: Boolean = isSuperAdmin || (currentAdminProfile?.izinInputPembayaran ?: true)
  val canViewReports: Boolean = isSuperAdmin || (currentAdminProfile?.izinLaporan ?: true)
  val canViewFinance: Boolean = isSuperAdmin || (currentAdminProfile?.izinKeuangan ?: false)

  val isOnline: StateFlow<Boolean> = connectivityObserver.observeIsOnline()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), connectivityObserver.isCurrentlyOnline())

  private val customersSnapshot: StateFlow<UiState<SnapshotData<List<Customer>>>> =
    repository.observeAllCustomers()
      .map<SnapshotData<List<Customer>>, UiState<SnapshotData<List<Customer>>>> { UiState.Success(it) }
      .catch { e -> emit(handleUiStreamError("customers", e)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  private val readingsSnapshot: StateFlow<UiState<SnapshotData<List<MeterReading>>>> =
    repository.observeAllReadings()
      .map<SnapshotData<List<MeterReading>>, UiState<SnapshotData<List<MeterReading>>>> { UiState.Success(it) }
      .catch { e -> emit(handleUiStreamError("meter_readings", e)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  private val billsSnapshot: StateFlow<UiState<SnapshotData<List<Bill>>>> =
    repository.observeAllBills()
      .map<SnapshotData<List<Bill>>, UiState<SnapshotData<List<Bill>>>> { UiState.Success(it) }
      .catch { e -> emit(handleUiStreamError("bills", e)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  private val paymentsSnapshot: StateFlow<UiState<SnapshotData<List<Payment>>>> =
    repository.observeAllPayments()
      .map<SnapshotData<List<Payment>>, UiState<SnapshotData<List<Payment>>>> { UiState.Success(it) }
      .catch { e -> emit(handleUiStreamError("payments", e)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

  val customers: StateFlow<List<Customer>> = customersSnapshot
    .map { (it as? UiState.Success)?.data?.data ?: emptyList() }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val readings: StateFlow<List<MeterReading>> = readingsSnapshot
    .map { (it as? UiState.Success)?.data?.data ?: emptyList() }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val bills: StateFlow<List<Bill>> = billsSnapshot
    .map { (it as? UiState.Success)?.data?.data ?: emptyList() }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val payments: StateFlow<List<Payment>> = paymentsSnapshot
    .map { (it as? UiState.Success)?.data?.data ?: emptyList() }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val customerRequests: StateFlow<List<CustomerRequest>> =
    repository.observeAllCustomerRequests()
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val admins: StateFlow<List<AdminUser>> =
    repository.observeAdmins()
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val userProfiles: StateFlow<List<UserProfile>> =
    (if (isSuperAdmin) repository.observeAllUserProfiles() else flowOf(emptyList()))
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val appSettings: StateFlow<AppSettings> =
    financeRepository.observeSettings()
      .catch { emit(AppSettings()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppSettings())

  val incomes: StateFlow<List<CashIncome>> =
    (if (canViewFinance) financeRepository.observeIncomes() else flowOf(emptyList()))
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val expenses: StateFlow<List<CashExpense>> =
    (if (isSuperAdmin) financeRepository.observeExpenses() else flowOf(emptyList()))
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val announcements: StateFlow<List<Announcement>> =
    financeRepository.observeAnnouncements()
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val activityLogs: StateFlow<List<ActivityLog>> =
    (if (isSuperAdmin) financeRepository.observeActivityLogs() else flowOf(emptyList()))
      .catch { emit(emptyList()) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

  val offlineItems: StateFlow<List<SyncQueueItem>> = offlineSyncStore.items

  val syncState: StateFlow<SyncMetadataState> = combine(
    isOnline,
    customersSnapshot,
    billsSnapshot,
    paymentsSnapshot,
    offlineItems
  ) { online, c, b, p, localQueue ->
    val list = listOfNotNull(
      (c as? UiState.Success)?.data,
      (b as? UiState.Success)?.data,
      (p as? UiState.Success)?.data
    )
    val pendingCount = localQueue.count { it.status == "pending" }
    val conflictCount = localQueue.count { it.status == "conflict" }
    SyncMetadataState(
      isOnline = online,
      isFromCache = list.any { it.isFromCache },
      hasPendingWrites = list.any { it.hasPendingWrites } || pendingCount > 0,
      localPendingCount = pendingCount,
      conflictCount = conflictCount
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SyncMetadataState())

  private val _feedbackMessage = MutableStateFlow<String?>(null)
  val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _importPreview = MutableStateFlow<ParsedImportPreview?>(null)
  val importPreview: StateFlow<ParsedImportPreview?> = _importPreview.asStateFlow()

  private val _lastImportReport = MutableStateFlow<ImportReport?>(null)
  val lastImportReport: StateFlow<ImportReport?> = _lastImportReport.asStateFlow()

  init {
    viewModelScope.launch {
      if (isSuperAdmin) {
        financeRepository.ensureInitialSettings()
      }
      if (canManageCustomers) {
        try {
          val firstSnap = customersSnapshot.first { it !is UiState.Loading }
          val current = (firstSnap as? UiState.Success)?.data?.data.orEmpty()
          val report = withContext(Dispatchers.IO) {
            repository.ensureBundled170CustomersImported(appContext, current)
          }
          if (report != null && report.importedCount > 0) {
            _lastImportReport.value = report
            financeRepository.logActivity(
              actorNama = currentAdminName,
              actorRole = currentAdminRole.key,
              aksi = "IMPOR_170_PELANGGAN",
              targetCollection = "customers",
              targetId = "P01..P170",
              detail = "Impor otomatis ${report.importedCount} pelanggan resmi P01-P170 ke Firebase"
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(TAG, "Auto-import 170 customers skipped/deferred: ${e.message}")
        }
      }
    }
  }

  fun clearFeedback() {
    _feedbackMessage.value = null
  }

  fun dismissImportPreview() {
    _importPreview.value = null
  }

  fun dismissImportReport() {
    _lastImportReport.value = null
  }

  private fun formatWriteFeedback(baseMessage: String, status: WriteResultStatus): String =
    if (status == WriteResultStatus.QUEUED_OFFLINE) {
      "$baseMessage (tersimpan offline, akan sinkron otomatis saat online)"
    } else baseMessage

  // --- CUSTOMERS & IMPORT ---

  fun createCustomer(
    nama: String,
    noMeter: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    emailPelanggan: String,
    meterAwal: Long,
    golongan: String = "rumah_tangga",
    username: String = ""
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val (id, status) = repository.createCustomer(
          nama = nama,
          noMeter = noMeter,
          alamat = alamat,
          rtRw = rtRw,
          noHp = noHp,
          emailPelanggan = emailPelanggan,
          meterAwal = meterAwal,
          golongan = golongan,
          username = username,
          allowOfflineQueue = true
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "TAMBAH_PELANGGAN", "customers", id,
          "Tambah pelanggan ${noMeter.uppercase()} - $nama (username=${username.ifBlank { noMeter.lowercase() }})"
        )
        _feedbackMessage.value = formatWriteFeedback("Pelanggan \"$nama\" berhasil ditambahkan", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menambah pelanggan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateCustomer(
    customer: Customer,
    nama: String,
    noMeter: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    emailPelanggan: String,
    ownerUid: String,
    aktif: Boolean,
    golongan: String = customer.golongan,
    username: String = customer.username
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.updateCustomer(
          customer = customer,
          nama = nama,
          noMeter = noMeter,
          alamat = alamat,
          rtRw = rtRw,
          noHp = noHp,
          emailPelanggan = emailPelanggan,
          ownerUid = ownerUid,
          aktif = aktif,
          golongan = golongan,
          username = username,
          allowOfflineQueue = true
        )
        val actionCode = if (customer.aktif != aktif) {
          if (aktif) "AKTIFKAN_PELANGGAN" else "NONAKTIFKAN_PELANGGAN"
        } else {
          "EDIT_PELANGGAN"
        }
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, actionCode, "customers", customer.id,
          "Perbarui ${noMeter.uppercase()} - $nama (username=${username.ifBlank { noMeter.lowercase() }}, aktif=$aktif)"
        )
        _feedbackMessage.value = formatWriteFeedback("Data pelanggan \"$nama\" diperbarui", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal memperbarui pelanggan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun linkOrCreateCustomerAccount(
    noMeter: String,
    nama: String,
    alamat: String,
    rtRw: String,
    noHp: String,
    username: String,
    emailPelanggan: String,
    ownerUid: String = "",
    golongan: String = "rumah_tangga"
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val (id, status, linkedExisting) = repository.linkOrCreateCustomerAccount(
          noMeter = noMeter,
          nama = nama,
          alamat = alamat,
          rtRw = rtRw,
          noHp = noHp,
          username = username,
          emailPelanggan = emailPelanggan,
          ownerUid = ownerUid,
          golongan = golongan,
          existingCustomers = customers.value,
          allowOfflineQueue = true
        )
        val actionCode = if (linkedExisting) "TAUTKAN_AKUN_PELANGGAN" else "BUAT_AKUN_PELANGGAN"
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, actionCode, "customers", id,
          "${if (linkedExisting) "Tautkan ke pelanggan existing" else "Buat pelanggan baru"} ${noMeter.uppercase()} ($nama) username=$username"
        )
        val msg = if (linkedExisting) {
          "Akun pelanggan \"$nama\" (${noMeter.uppercase()}) ditautkan tanpa duplikasi"
        } else {
          "Akun & data pelanggan baru \"$nama\" (${noMeter.uppercase()}) berhasil dibuat"
        }
        _feedbackMessage.value = formatWriteFeedback(msg, status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menyimpan akun pelanggan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun toggleCustomerActive(customer: Customer, aktif: Boolean) {
    updateCustomer(
      customer = customer,
      nama = customer.nama,
      noMeter = customer.noMeter,
      alamat = customer.alamat,
      rtRw = customer.rtRw,
      noHp = customer.noHp,
      emailPelanggan = customer.emailPelanggan,
      ownerUid = customer.ownerUid,
      aktif = aktif,
      golongan = customer.golongan,
      username = customer.username
    )
  }

  fun deleteCustomer(customer: Customer) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.deleteCustomer(
          customerId = customer.id,
          ownerUid = customer.ownerUid,
          isOnline = isOnline.value,
          allowOfflineQueue = true
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "HAPUS_PELANGGAN", "customers", customer.id,
          "Hapus pelanggan ${customer.noMeter} - ${customer.nama}"
        )
        _feedbackMessage.value = formatWriteFeedback(
          "Pelanggan \"${customer.nama}\" beserta data terkaitnya berhasil dihapus",
          status
        )
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menghapus pelanggan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun loadImportPreviewFromUri(uri: Uri, fileName: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val preview = withContext(Dispatchers.IO) {
          appContext.contentResolver.openInputStream(uri)?.use { stream ->
            ExcelUtils.parseCustomerImportStream(stream, fileName, customers.value)
          } ?: throw IllegalStateException("Gagal membuka file yang dipilih.")
        }
        _importPreview.value = preview
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal membaca file impor: ${e.localizedMessage ?: "Format tidak sesuai"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun previewBundled170Customers() {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val preview = withContext(Dispatchers.IO) {
          ExcelUtils.parseBundled170Customers(appContext, customers.value)
        }
        _importPreview.value = preview
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal memuat data 170 pelanggan: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun confirmImportCustomers(preview: ParsedImportPreview) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val report = repository.importCustomersBatch(
          rows = preview.rows,
          existingCustomers = customers.value,
          allowOfflineQueue = true
        )
        _importPreview.value = null
        _lastImportReport.value = report
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "IMPOR_EXCEL_PELANGGAN", "customers", "batch",
          "Sheet=${preview.sheetName}, Masuk=${report.importedCount}, Lewat=${report.skippedDuplicateCount}, Gagal=${report.failedCount}"
        )
        _feedbackMessage.value = "Impor selesai: ${report.importedCount} pelanggan berhasil dimasukkan (${report.skippedDuplicateCount} dilewati)."
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mengimpor pelanggan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- METER READINGS & BILLS ---

  fun recordMeterAndBill(
    customer: Customer,
    periode: String,
    meterAwal: Long,
    meterAkhir: Long,
    catatan: String,
    namaPetugas: String = currentAdminName,
    tanggalCatat: String = TariffCalculator.currentIsoDate(),
    isKoreksi: Boolean = false,
    catatanAudit: String = ""
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val txId = offlineSyncStore.buildUniqueTxId("MTR")
      try {
        val settings = appSettings.value
        val calc = TariffCalculator.calculate(
          meterAwal = meterAwal,
          meterAkhir = meterAkhir,
          settings = settings,
          periode = periode,
          customerGolongan = customer.golongan,
          allowCorrectionDecrease = isKoreksi,
          tanggalCatat = tanggalCatat
        )
        if (!isOnline.value) {
          offlineSyncStore.enqueueOrUpdate(
            SyncQueueItem(
              txId = txId,
              jenisOperasi = "CATAT_METER",
              targetCollection = "bills",
              targetId = "${customer.id}_$periode",
              summary = "${customer.noMeter} ${customer.nama} ($periode): ${calc.pemakaian} m³ = ${TariffCalculator.formatRupiah(calc.totalTagihan)}",
              expectedRemoteUpdatedAtMillis = customer.updatedAt?.toDate()?.time ?: 0L,
              status = "pending",
              createdAtMillis = System.currentTimeMillis()
            )
          )
        }
        val (docId, status) = repository.recordMeterAndCreateBill(
          customer = customer,
          periode = periode,
          meterAwal = meterAwal,
          meterAkhir = meterAkhir,
          catatan = catatan,
          settings = settings,
          namaPetugas = namaPetugas,
          tanggalCatat = tanggalCatat,
          isKoreksi = isKoreksi,
          catatanAudit = catatanAudit,
          allowOfflineQueue = true
        )
        if (status == WriteResultStatus.SYNCED_ONLINE) offlineSyncStore.markSynced(txId)
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "CATAT_METER_TAGIHAN", "bills", docId,
          "${customer.noMeter} ${customer.nama} ($periode) ${calc.pemakaian} m3 = ${TariffCalculator.formatRupiah(calc.totalTagihan)}"
        )
        _feedbackMessage.value = formatWriteFeedback(
          "Meteran ${customer.nama} (${calc.pemakaian} m³ = ${TariffCalculator.formatRupiah(calc.totalTagihan)}) tersimpan",
          status
        )
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mencatat meteran: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun generateBatchBillsForPeriod(periode: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val (created, skipped) = repository.generateBatchMonthlyBillsFromReadings(
          customers = customers.value,
          readings = readings.value,
          existingBills = bills.value,
          periode = periode,
          settings = appSettings.value
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "BUAT_TAGIHAN_MASSAL", "bills", periode,
          "Terbit=$created tagihan, Dilewati=$skipped"
        )
        _feedbackMessage.value = if (created > 0) {
          "Berhasil menerbitkan $created tagihan dari catatan meter ${TariffCalculator.formatPeriode(periode)} ($skipped dilewati/sudah ada)."
        } else {
          "Tidak ada catatan meter baru tanpa tagihan pada ${TariffCalculator.formatPeriode(periode)}."
        }
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menerbitkan tagihan massal: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun editBill(
    bill: Bill,
    meterAwal: Long,
    meterAkhir: Long,
    tarifPerM3: Long,
    biayaTambahan: Long,
    jatuhTempo: String,
    alasan: String
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.editBill(
          bill = bill,
          meterAwal = meterAwal,
          meterAkhir = meterAkhir,
          tarifPerM3 = tarifPerM3,
          biayaTambahan = biayaTambahan,
          jatuhTempo = jatuhTempo,
          alasanPerubahan = alasan.ifBlank { "Penyesuaian Admin" },
          adminName = currentAdminName
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "EDIT_TAGIHAN", "bills", bill.id,
          "Edit tagihan ${bill.noMeter} (${bill.periode}): $alasan"
        )
        _feedbackMessage.value = formatWriteFeedback("Tagihan ${bill.customerNama} berhasil diperbarui", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mengubah tagihan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- PAYMENTS ---

  fun recordPayment(
    bill: Bill,
    jumlahBayar: Long,
    metode: String,
    jenisPembayaran: String,
    catatan: String
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val txId = offlineSyncStore.buildUniqueTxId("PAY")
      try {
        if (!isOnline.value) {
          offlineSyncStore.enqueueOrUpdate(
            SyncQueueItem(
              txId = txId,
              jenisOperasi = "PEMBAYARAN",
              targetCollection = "bills",
              targetId = bill.id,
              summary = "Bayar ${bill.noMeter} ${bill.customerNama}: ${TariffCalculator.formatRupiah(jumlahBayar)} ($metode)",
              expectedRemoteUpdatedAtMillis = bill.updatedAt?.toDate()?.time ?: 0L,
              status = "pending",
              createdAtMillis = System.currentTimeMillis()
            )
          )
        }
        val (receiptNo, status) = repository.recordAdminPayment(
          bill = bill,
          jumlahBayar = jumlahBayar,
          metode = metode,
          jenisPembayaran = jenisPembayaran,
          adminName = currentAdminName,
          catatan = catatan,
          clientTxId = txId,
          allowOfflineQueue = true
        )
        if (status == WriteResultStatus.SYNCED_ONLINE) offlineSyncStore.markSynced(txId)
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "INPUT_PEMBAYARAN", "payments", receiptNo,
          "${bill.noMeter} ${bill.customerNama} ${TariffCalculator.formatRupiah(jumlahBayar)} [$metode/$jenisPembayaran]"
        )
        _feedbackMessage.value = formatWriteFeedback(
          "Pembayaran ${TariffCalculator.formatRupiah(jumlahBayar)} tercatat • Kuitansi $receiptNo",
          status
        )
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mencatat pembayaran: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun recordCashPayment(bill: Bill) {
    val remaining = bill.effectiveSisaTagihan.takeIf { it > 0L } ?: bill.totalTagihan
    recordPayment(
      bill = bill,
      jumlahBayar = remaining,
      metode = "tunai",
      jenisPembayaran = if (bill.jumlahDibayar > 0L) "tunggakan" else "penuh",
      catatan = "Pembayaran tunai di loket PAMSIMAS Weru Maju"
    )
  }

  fun verifyTransferPayment(bill: Bill, pendingPayment: Payment?) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val (receiptNo, status) = repository.verifyTransferPayment(
          bill = bill,
          pendingPayment = pendingPayment,
          adminName = currentAdminName,
          allowOfflineQueue = true
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "VERIFIKASI_TRANSFER", "bills", bill.id,
          "Verifikasi transfer ${bill.noMeter} Kuitansi $receiptNo"
        )
        _feedbackMessage.value = formatWriteFeedback("Transfer diverifikasi • Kuitansi $receiptNo", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal memverifikasi transfer: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun rejectTransferPayment(bill: Bill, pendingPayment: Payment?, reason: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.rejectTransferPayment(
          bill = bill,
          pendingPayment = pendingPayment,
          reason = reason,
          adminName = currentAdminName,
          allowOfflineQueue = true
        )
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "TOLAK_TRANSFER", "bills", bill.id,
          "Tolak transfer ${bill.noMeter}: $reason"
        )
        _feedbackMessage.value = formatWriteFeedback("Bukti transfer ditolak", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menolak transfer: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- REQUESTS ---

  fun approveRequest(request: CustomerRequest, existingCustomer: Customer?) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.approveRequestAndLinkCustomer(request, existingCustomer, allowOfflineQueue = true)
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "SETUJUI_AKTIVASI", "customer_requests", request.uid,
          "Tautkan ${request.nama} (${request.email})"
        )
        _feedbackMessage.value = formatWriteFeedback("Akun ${request.nama} berhasil ditautkan", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menyetujui pengajuan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun rejectRequest(request: CustomerRequest, reason: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = repository.rejectCustomerRequest(request, reason, allowOfflineQueue = true)
        _feedbackMessage.value = formatWriteFeedback("Pengajuan ditolak", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menolak pengajuan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- ADMIN SUPER SETTINGS & TARIFF ---

  fun saveTariffSettings(
    tiers: List<TariffTier>,
    biayaTambahanNolM3: Long,
    tanggalMulaiBerlakuTarif: String,
    tiersBerikutnya: List<TariffTier> = emptyList(),
    biayaTambahanNolM3Berikutnya: Long = 0L,
    tanggalBerikutnyaMulaiBerlaku: String = ""
  ) {
    if (!isSuperAdmin) {
      _feedbackMessage.value = "Hanya Admin Super yang berhak mengubah tarif air dan biaya tambahan."
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.saveTariffSettings(
          current = appSettings.value,
          tiers = tiers,
          biayaTambahanNolM3 = biayaTambahanNolM3,
          tanggalMulaiBerlakuTarif = tanggalMulaiBerlakuTarif,
          tiersBerikutnya = tiersBerikutnya,
          biayaTambahanNolM3Berikutnya = biayaTambahanNolM3Berikutnya,
          tanggalBerikutnyaMulaiBerlaku = tanggalBerikutnyaMulaiBerlaku,
          actorNama = currentAdminName
        )
        _feedbackMessage.value = formatWriteFeedback(
          "Tarif bertingkat disimpan (berlaku mulai $tanggalMulaiBerlakuTarif, tagihan lama tetap aman)",
          status
        )
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menyimpan tarif: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveGeneralSettings(
    namaBank: String,
    nomorRekening: String,
    atasNama: String,
    kontakAdmin: String,
    catatanPembayaran: String,
    tanggalJatuhTempo: Int,
    saldoAwal: Long
  ) {
    if (!isSuperAdmin) {
      _feedbackMessage.value = "Hanya Admin Super yang berhak mengubah pengaturan utama aplikasi."
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.saveGeneralSettings(
          current = appSettings.value,
          namaBank = namaBank,
          nomorRekening = nomorRekening,
          atasNama = atasNama,
          kontakAdmin = kontakAdmin,
          catatanPembayaran = catatanPembayaran,
          tanggalJatuhTempo = tanggalJatuhTempo,
          saldoAwal = saldoAwal,
          actorNama = currentAdminName
        )
        _feedbackMessage.value = formatWriteFeedback("Pengaturan aplikasi & kas awal disimpan", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menyimpan pengaturan: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- ADMIN SUPER: MANAGE ADMINS ---

  fun saveAdminUser(
    uid: String,
    email: String,
    nama: String,
    username: String,
    noHp: String,
    alamat: String,
    role: String,
    aktif: Boolean,
    izinKelolaPelanggan: Boolean,
    izinEditPelanggan: Boolean,
    izinHapusPelanggan: Boolean,
    izinCatatMeter: Boolean,
    izinBuatTagihan: Boolean,
    izinInputPembayaran: Boolean,
    izinLaporan: Boolean,
    izinKeuangan: Boolean
  ) {
    if (!isSuperAdmin) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val prev = admins.value.firstOrNull { it.uid == uid }
        repository.saveAdminUser(
          uid = uid,
          email = email,
          nama = nama,
          username = username,
          noHp = noHp,
          alamat = alamat,
          role = role,
          aktif = aktif,
          izinKelolaPelanggan = izinKelolaPelanggan,
          izinEditPelanggan = izinEditPelanggan,
          izinHapusPelanggan = izinHapusPelanggan,
          izinCatatMeter = izinCatatMeter,
          izinBuatTagihan = izinBuatTagihan,
          izinInputPembayaran = izinInputPembayaran,
          izinLaporan = izinLaporan,
          izinKeuangan = izinKeuangan
        )
        val aksi = if (prev != null && prev.aktif != aktif) {
          if (aktif) "AKTIFKAN_ADMIN" else "NONAKTIFKAN_ADMIN"
        } else {
          "KELOLA_ADMIN"
        }
        financeRepository.logActivity(
          currentAdminName, "admin_super", aksi, "admins", uid,
          "Simpan admin $nama (@${username.ifBlank { email.substringBefore("@") }}) role=$role aktif=$aktif"
        )
        _feedbackMessage.value = "Akun Admin \"$nama\" berhasil disimpan"
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menyimpan Admin: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteAdminUser(admin: AdminUser) {
    if (!isSuperAdmin) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.deleteAdminUser(admin.uid)
        financeRepository.logActivity(
          currentAdminName, "admin_super", "HAPUS_ADMIN", "admins", admin.uid,
          "Hapus akun admin ${admin.nama} (${admin.email})"
        )
        _feedbackMessage.value = "Akun Admin \"${admin.nama}\" berhasil dihapus"
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menghapus Admin: ${e.localizedMessage ?: "Terjadi kesalahan"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- FINANCE (INCOMES & EXPENSES) ---

  fun addManualIncome(nominal: Long, tanggal: String, keterangan: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.addManualIncome(nominal, tanggal, keterangan, currentAdminName)
        _feedbackMessage.value = formatWriteFeedback("Pemasukan kas berhasil dicatat", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mencatat pemasukan: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteIncome(incomeId: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.deleteIncome(incomeId, currentAdminName)
        _feedbackMessage.value = formatWriteFeedback("Pemasukan dihapus", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menghapus pemasukan: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun addExpense(kategori: String, nominal: Long, tanggal: String, keterangan: String, buktiBase64: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.addExpense(kategori, nominal, tanggal, keterangan, buktiBase64, currentAdminName)
        _feedbackMessage.value = formatWriteFeedback("Pengeluaran kas berhasil dicatat", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal mencatat pengeluaran: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteExpense(expenseId: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.deleteExpense(expenseId, currentAdminName)
        _feedbackMessage.value = formatWriteFeedback("Pengeluaran dihapus", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menghapus pengeluaran: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  // --- ANNOUNCEMENTS ---

  fun saveAnnouncement(judul: String, isi: String, prioritas: String) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val status = financeRepository.saveAnnouncement(judul, isi, prioritas, currentAdminName)
        _feedbackMessage.value = formatWriteFeedback("Pengumuman PAMSIMAS diterbitkan", status)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menerbitkan pengumuman: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun toggleAnnouncement(item: Announcement, aktif: Boolean) {
    viewModelScope.launch {
      try {
        financeRepository.toggleAnnouncementActive(item, aktif)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal memperbarui pengumuman: ${e.localizedMessage}"
      }
    }
  }

  fun deleteAnnouncement(id: String) {
    viewModelScope.launch {
      try {
        financeRepository.deleteAnnouncement(id)
        _feedbackMessage.value = "Pengumuman dihapus"
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal menghapus pengumuman: ${e.localizedMessage}"
      }
    }
  }

  // --- BACKUP & OFFLINE SYNC ---

  fun exportBackupJsonFile(onReady: (File) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val jsonStr = withContext(Dispatchers.IO) {
          financeRepository.buildBackupJson(appSettings.value)
        }
        val file = withContext(Dispatchers.IO) {
          val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
          val out = File(dir, "Backup_PAMSIMAS_Weru_${TariffCalculator.currentIsoDate()}.json")
          out.writeText(jsonStr)
          out
        }
        financeRepository.logActivity(
          currentAdminName, currentAdminRole.key, "BACKUP_DATA_JSON", "backup", file.name,
          "Ekspor cadangan data lengkap JSON"
        )
        onReady(file)
      } catch (e: Exception) {
        _feedbackMessage.value = "Gagal membuat cadangan data: ${e.localizedMessage}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun resolveSyncItemDismiss(txId: String) {
    offlineSyncStore.remove(txId)
    _feedbackMessage.value = "Antrean transaksi lokal dibersihkan."
  }

  fun resolveSyncItemMarkSynced(txId: String) {
    offlineSyncStore.markSynced(txId)
    _feedbackMessage.value = "Konflik ditandai selesai."
  }

  fun syncNow() {
    viewModelScope.launch {
      if (!isOnline.value) {
        _feedbackMessage.value = "Perangkat sedang offline. Sinkronisasi berjalan otomatis saat koneksi kembali."
        return@launch
      }
      _isBusy.value = true
      try {
        repository.syncPendingWrites()
        _feedbackMessage.value = "Semua data telah tersinkron dengan server Firebase."
      } catch (e: Exception) {
        _feedbackMessage.value = "Sinkronisasi tertunda: ${e.localizedMessage ?: "Periksa internet"}"
      } finally {
        _isBusy.value = false
      }
    }
  }

  private fun <T> handleUiStreamError(stream: String, error: Throwable): UiState<T> {
    val firestoreError = error.unwrapFirestoreException()
    if (firestoreError == null && error is CancellationException) throw error
    val rootError = firestoreError ?: error
    Log.w(TAG, "Error observing $stream", rootError)
    return UiState.Error(rootError.message ?: "Gagal memuat $stream")
  }

  private companion object {
    const val TAG = "AdminVM"
  }
}
