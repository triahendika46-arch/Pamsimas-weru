package com.example.ui.admin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UserRole
import com.example.ui.components.SyncStatusBanner
import com.example.ui.viewmodel.AdminViewModel

private data class AdminTabItem(
  val title: String,
  val icon: ImageVector,
  val tag: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPortalScreen(
  viewModel: AdminViewModel,
  onSignOut: () -> Unit,
  onPreviewPelanggan: () -> Unit
) {
  val customers by viewModel.customers.collectAsStateWithLifecycle()
  val readings by viewModel.readings.collectAsStateWithLifecycle()
  val bills by viewModel.bills.collectAsStateWithLifecycle()
  val payments by viewModel.payments.collectAsStateWithLifecycle()
  val requests by viewModel.customerRequests.collectAsStateWithLifecycle()
  val admins by viewModel.admins.collectAsStateWithLifecycle()
  val userProfiles by viewModel.userProfiles.collectAsStateWithLifecycle()
  val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
  val incomes by viewModel.incomes.collectAsStateWithLifecycle()
  val expenses by viewModel.expenses.collectAsStateWithLifecycle()
  val announcements by viewModel.announcements.collectAsStateWithLifecycle()
  val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
  val offlineItems by viewModel.offlineItems.collectAsStateWithLifecycle()
  val syncState by viewModel.syncState.collectAsStateWithLifecycle()
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
  val feedback by viewModel.feedbackMessage.collectAsStateWithLifecycle()
  val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
  val lastImportReport by viewModel.lastImportReport.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(feedback) {
    if (feedback != null) {
      snackbarHostState.showSnackbar(feedback!!)
      viewModel.clearFeedback()
    }
  }

  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  var meterOrBillsSubTab by rememberSaveable { mutableIntStateOf(0) }
  val pendingCount = bills.count { it.status == "menunggu_verifikasi" }

  val tabs = listOf(
    AdminTabItem("Ringkasan", Icons.Rounded.Dashboard, "admin_tab_dashboard"),
    AdminTabItem("Pelanggan", Icons.Rounded.Group, "admin_tab_customers"),
    AdminTabItem("Meter & Tagih", Icons.Rounded.ReceiptLong, "admin_tab_meter_bills"),
    AdminTabItem("Tarif & Akun", Icons.Rounded.AccountBalanceWallet, "admin_tab_finance_settings"),
    AdminTabItem("Laporan", Icons.Rounded.Assessment, "admin_tab_reports")
  )

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 680.dp
    Scaffold(
      snackbarHost = { SnackbarHost(snackbarHostState) },
      topBar = {
        TopAppBar(
          title = {
            Column {
              Text(
                text = "PAMSIMAS WERU MAJU",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
              )
              Text(
                text = "${viewModel.currentAdminName} • ${
                  if (viewModel.currentAdminRole == UserRole.ADMIN_SUPER) "Admin Super" else "Admin Biasa"
                }",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          },
          actions = {
            IconButton(
              onClick = onSignOut,
              modifier = Modifier.testTag("admin_sign_out_button")
            ) {
              Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Keluar")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
          )
        )
      },
      bottomBar = {
        if (!useRail) {
          NavigationBar(modifier = Modifier.navigationBarsPadding()) {
            tabs.forEachIndexed { idx, item ->
              NavigationBarItem(
                selected = selectedTab == idx,
                onClick = { selectedTab = idx },
                modifier = Modifier.testTag(item.tag),
                icon = {
                  if (idx == 2 && pendingCount > 0) {
                    BadgedBox(badge = { Badge { Text("$pendingCount") } }) {
                      Icon(item.icon, contentDescription = item.title)
                    }
                  } else {
                    Icon(item.icon, contentDescription = item.title)
                  }
                },
                label = { Text(item.title, maxLines = 1) }
              )
            }
          }
        }
      }
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
      ) {
        if (useRail) {
          NavigationRail(modifier = Modifier.fillMaxHeight()) {
            tabs.forEachIndexed { idx, item ->
              NavigationRailItem(
                selected = selectedTab == idx,
                onClick = { selectedTab = idx },
                icon = { Icon(item.icon, contentDescription = item.title) },
                label = { Text(item.title) }
              )
            }
          }
        }

        Column(modifier = Modifier.fillMaxSize()) {
          SyncStatusBanner(
            syncState = syncState,
            onSyncClick = { viewModel.syncNow() },
            onConflictClick = { selectedTab = 3 },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
          )
          Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
              0 -> AdminDashboardTab(
                adminRole = viewModel.currentAdminRole,
                appSettings = appSettings,
                customers = customers,
                readings = readings,
                bills = bills,
                payments = payments,
                incomes = incomes,
                expenses = expenses,
                requests = requests,
                onNavigateTab = { selectedTab = it },
                onNavigateMeterSubTab = { sub ->
                  meterOrBillsSubTab = sub
                  selectedTab = 2
                },
                onApproveRequest = { req, cust -> viewModel.approveRequest(req, cust) },
                onRejectRequest = { req, reason -> viewModel.rejectRequest(req, reason) },
                onQuickVerifyBill = { bill, payment -> viewModel.verifyTransferPayment(bill, payment) }
              )
              1 -> AdminCustomersTab(
                customers = customers,
                bills = bills,
                payments = payments,
                canManage = viewModel.canManageCustomers,
                canEdit = viewModel.canEditCustomers,
                canDelete = viewModel.canDeleteCustomers,
                onCreateCustomer = { nama, noMeter, alamat, rtRw, noHp, email, meterAwal, golongan, username ->
                  viewModel.createCustomer(nama, noMeter, alamat, rtRw, noHp, email, meterAwal, golongan, username)
                },
                onUpdateCustomer = { cust, nama, noMeter, alamat, rtRw, noHp, email, uid, aktif, golongan, username ->
                  viewModel.updateCustomer(cust, nama, noMeter, alamat, rtRw, noHp, email, uid, aktif, golongan, username)
                },
                onToggleCustomerActive = { cust, aktif -> viewModel.toggleCustomerActive(cust, aktif) },
                onDeleteCustomer = { viewModel.deleteCustomer(it) },
                onPickImportFile = { uri, fileName -> viewModel.loadImportPreviewFromUri(uri, fileName) },
                onPreviewBundled170 = { viewModel.previewBundled170Customers() }
              )
              2 -> AdminMeterAndBillsCombinedTab(
                subTab = meterOrBillsSubTab,
                onSelectSubTab = { meterOrBillsSubTab = it },
                customers = customers,
                readings = readings,
                bills = bills,
                payments = payments,
                appSettings = appSettings,
                currentAdminName = viewModel.currentAdminName,
                canRecordMeter = viewModel.canRecordMeter,
                canCreateBills = viewModel.canCreateBills,
                canInputPayments = viewModel.canInputPayments,
                isBusy = isBusy,
                onRecordMeter = { cust, per, awal, akhir, cat, petugas, tgl, koreksi, audit ->
                  viewModel.recordMeterAndBill(cust, per, awal, akhir, cat, petugas, tgl, koreksi, audit)
                },
                onGenerateBatchBills = { per -> viewModel.generateBatchBillsForPeriod(per) },
                onEditBill = { bill, awal, akhir, tarif, tambah, tempo, alasan ->
                  viewModel.editBill(bill, awal, akhir, tarif, tambah, tempo, alasan)
                },
                onRecordPayment = { bill, jumlah, metode, jenis, note ->
                  viewModel.recordPayment(bill, jumlah, metode, jenis, note)
                },
                onVerifyTransfer = { bill, payment -> viewModel.verifyTransferPayment(bill, payment) },
                onRejectTransfer = { bill, payment, reason -> viewModel.rejectTransferPayment(bill, payment, reason) }
              )
              3 -> AdminFinanceAndSettingsTab(
                isSuperAdmin = viewModel.isSuperAdmin,
                canViewFinance = viewModel.canViewFinance,
                canManageCustomers = viewModel.canManageCustomers,
                currentAdminUid = viewModel.currentAdminProfile?.uid ?: "",
                appSettings = appSettings,
                admins = admins,
                customers = customers,
                userProfiles = userProfiles,
                incomes = incomes,
                expenses = expenses,
                announcements = announcements,
                activityLogs = activityLogs,
                offlineItems = offlineItems,
                onSaveTariffSettings = { tiers, nol, tgl, nextTiers, nextNol, nextTgl ->
                  viewModel.saveTariffSettings(tiers, nol, tgl, nextTiers, nextNol, nextTgl)
                },
                onSaveGeneralSettings = { bank, rek, an, hp, cat, tempo, saldoAwal ->
                  viewModel.saveGeneralSettings(bank, rek, an, hp, cat, tempo, saldoAwal)
                },
                onSaveAdminUser = { uid, email, nama, uname, hp, alm, role, aktif, p1, p2, p3, p4, p5, p6, p7, p8 ->
                  viewModel.saveAdminUser(uid, email, nama, uname, hp, alm, role, aktif, p1, p2, p3, p4, p5, p6, p7, p8)
                },
                onDeleteAdminUser = { viewModel.deleteAdminUser(it) },
                onLinkOrCreateCustomerAccount = { noMeter, nama, alamat, rtRw, noHp, uname, email, ownerUid, gol ->
                  viewModel.linkOrCreateCustomerAccount(noMeter, nama, alamat, rtRw, noHp, uname, email, ownerUid, gol)
                },
                onAddIncome = { nom, tgl, ket -> viewModel.addManualIncome(nom, tgl, ket) },
                onDeleteIncome = { viewModel.deleteIncome(it) },
                onAddExpense = { kat, nom, tgl, ket, b64 -> viewModel.addExpense(kat, nom, tgl, ket, b64) },
                onDeleteExpense = { viewModel.deleteExpense(it) },
                onSaveAnnouncement = { j, i, p -> viewModel.saveAnnouncement(j, i, p) },
                onToggleAnnouncement = { ann, a -> viewModel.toggleAnnouncement(ann, a) },
                onDeleteAnnouncement = { viewModel.deleteAnnouncement(it) },
                onExportBackupJson = { onReady -> viewModel.exportBackupJsonFile(onReady) },
                onResolveOfflineSync = { viewModel.resolveSyncItemMarkSynced(it) },
                onDismissOfflineSync = { viewModel.resolveSyncItemDismiss(it) },
                onPreviewPelanggan = onPreviewPelanggan
              )
              4 -> AdminReportsTab(
                canViewReports = viewModel.canViewReports,
                customers = customers,
                readings = readings,
                bills = bills,
                payments = payments,
                incomes = incomes,
                expenses = expenses,
                appSettings = appSettings
              )
            }
          }
        }
      }
    }
  }

  if (importPreview != null) {
    ImportPreviewDialog(
      preview = importPreview!!,
      isBusy = isBusy,
      onConfirmImport = { viewModel.confirmImportCustomers(importPreview!!) },
      onDismiss = { viewModel.dismissImportPreview() }
    )
  }

  if (lastImportReport != null) {
    ImportResultReportDialog(
      report = lastImportReport!!,
      onDismiss = { viewModel.dismissImportReport() }
    )
  }
}
