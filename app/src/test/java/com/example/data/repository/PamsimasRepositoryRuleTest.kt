package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.model.AppSettings
import com.example.data.model.Bill
import com.example.data.model.TariffTier
import com.example.data.model.UserRole
import com.example.domain.TariffCalculator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID

class PamsimasRepositoryRuleTest : FirestoreEmulatorTestBase() {

  @Test
  fun admin_createCustomer_recordMeter_and_cashPayment_withRp1000Tariff_succeeds() = runBlocking {
    val customerEmail = "warga.${UUID.randomUUID().toString().take(6)}@weru.id"
    val customerUid = signInTestUser(customerEmail, markVerified = true)
    auth.signOut()

    signInTestUser(PamsimasRepository.BOOTSTRAP_ADMIN_EMAIL, markVerified = true)
    val repo = PamsimasRepository(firestore, auth)
    val financeRepo = PamsimasFinanceRepository(firestore, auth)

    val access = withTimeout(TIMEOUT_MS) { repo.resolveCurrentUserAccess() }
    assertEquals(UserRole.ADMIN_SUPER, access.role)

    withTimeout(TIMEOUT_MS) { financeRepo.ensureInitialSettings() }

    val meterCode = "P${UUID.randomUUID().toString().take(4).uppercase()}"
    val (customerId, _) = withTimeout(TIMEOUT_MS) {
      repo.createCustomer(
        nama = "Edi Inoma",
        noMeter = meterCode,
        alamat = "Weru RT/RW 02/02",
        rtRw = "RT 02 / RW 02",
        noHp = "081234567890",
        emailPelanggan = customerEmail,
        ownerUid = customerUid,
        meterAwal = 20L
      )
    }
    assertTrue(customerId.isNotBlank())

    val customers = withTimeout(FLOW_TIMEOUT_MS) {
      repo.observeAllCustomers().first { snap -> snap.data.any { it.id == customerId } }.data
    }
    val customer = customers.first { it.id == customerId }

    // Record 25 m3 (pemakaian 5 m3 * Rp2.000 + Rp5.000 = Rp15.000)
    val periode = "2026-11"
    val settings = AppSettings(
      tarifPerM3 = TariffCalculator.DEFAULT_TARIF_PER_M3,
      biayaTambahan = TariffCalculator.DEFAULT_BIAYA_TAMBAHAN,
      tariffTiers = TariffCalculator.defaultTiers(),
      tanggalMulaiBerlakuTarif = "2026-01-01",
      modeBiayaTambahan = "bertingkat",
      periodeMulaiBerlaku = "2026-01"
    )
    val (billId, _) = withTimeout(TIMEOUT_MS) {
      repo.recordMeterAndCreateBill(
        customer = customer,
        periode = periode,
        meterAwal = 20L,
        meterAkhir = 25L,
        catatan = "Pencatatan rutin",
        settings = settings
      )
    }

    val bills = withTimeout(FLOW_TIMEOUT_MS) {
      repo.observeAllBills().first { snap -> snap.data.any { it.id == billId } }.data
    }
    val createdBill = bills.first { it.id == billId }
    assertEquals(5L, createdBill.pemakaian)
    assertEquals(2000L, createdBill.tarifPerM3)
    assertEquals(10000L, createdBill.biayaPemakaian)
    assertEquals(5000L, createdBill.effectiveBiayaTambahan)
    assertEquals(15000L, createdBill.totalTagihan)
    assertEquals("belum_bayar", createdBill.status)

    // Pay cash -> automatically logs water-bill income & updates bill status to lunas
    val (receiptNo, _) = withTimeout(TIMEOUT_MS) {
      repo.recordCashPayment(createdBill, "Hendika WP")
    }
    assertTrue(receiptNo.startsWith("KW-"))
    val incomes = withTimeout(FLOW_TIMEOUT_MS) {
      financeRepo.observeIncomes().first { list -> list.any { it.billId == billId } }
    }
    assertEquals(15000L, incomes.first { it.billId == billId }.nominal)
  }

  @Test
  fun pelanggan_canReadOwnBillsAndSubmitTransferProof_andCrossUserBlocked() = runBlocking {
    val suffix = UUID.randomUUID().toString().take(6)
    val aliceEmail = "alice.$suffix@weru.id"
    val bobEmail = "bob.$suffix@weru.id"
    val aliceUid = signInTestUser(aliceEmail, markVerified = true)
    auth.signOut()
    signInTestUser(bobEmail, markVerified = true)
    auth.signOut()

    signInTestUser(PamsimasRepository.BOOTSTRAP_ADMIN_EMAIL, markVerified = true)
    val adminRepo = PamsimasRepository(firestore, auth)
    val (customerId, _) = withTimeout(TIMEOUT_MS) {
      adminRepo.createCustomer(
        nama = "Alice Weru",
        noMeter = "P-$suffix",
        alamat = "Dusun Weru",
        rtRw = "RT 01 / RW 01",
        noHp = "0811111111",
        emailPelanggan = aliceEmail,
        ownerUid = aliceUid,
        meterAwal = 10L
      )
    }
    val aliceCustomer = withTimeout(FLOW_TIMEOUT_MS) {
      adminRepo.observeAllCustomers().first { it.data.any { c -> c.id == customerId } }.data
        .first { it.id == customerId }
    }
    val (billId, _) = withTimeout(TIMEOUT_MS) {
      adminRepo.recordMeterAndCreateBill(
        customer = aliceCustomer,
        periode = "2026-10",
        meterAwal = 10L,
        meterAkhir = 20L,
        catatan = "Meter naik 10 m3",
        settings = AppSettings(
          tarifPerM3 = 2000L,
          biayaTambahan = 0L,
          tariffTiers = TariffCalculator.defaultTiers(),
          tanggalMulaiBerlakuTarif = "2026-01-01",
          modeBiayaTambahan = "bertingkat",
          periodeMulaiBerlaku = "2026-01"
        )
      )
    }
    auth.signOut()

    signInTestUser(aliceEmail, markVerified = true)
    val aliceRepo = PamsimasRepository(firestore, auth)
    val aliceBills = withTimeout(FLOW_TIMEOUT_MS) {
      aliceRepo.observeCustomerBills(aliceUid, aliceEmail)
        .first { it.data.any { b -> b.id == billId } }.data
    }
    val aliceBill: Bill = aliceBills.first { it.id == billId }
    assertEquals(10L, aliceBill.pemakaian)
    assertEquals(0L, aliceBill.effectiveBiayaTambahan)
    assertEquals(20000L, aliceBill.totalTagihan)

    withTimeout(TIMEOUT_MS) {
      aliceRepo.submitTransferProof(
        bill = aliceBill,
        namaPengirim = "Alice",
        bankPengirim = "BRI",
        catatan = "Transfer m-banking",
        proofImageBase64 = "ZHVtbXk="
      )
    }
    auth.signOut()

    signInTestUser(bobEmail, markVerified = true)
    val bobRepo = PamsimasRepository(firestore, auth)
    try {
      withTimeout(FLOW_TIMEOUT_MS) {
        bobRepo.observeAllCustomers().first()
      }
      fail("Expected PERMISSION_DENIED for Bob listing all customers")
    } catch (e: Exception) {
      val fsEx = e.findFirestoreException()
      assertNotNull("Expected nested FirebaseFirestoreException, got $e", fsEx)
      assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, fsEx!!.code)
    }
  }

  @Test
  fun bootstrapAdmin_login_registersSuperAdminAndBlocksRegularAdminFromTariffSettings() = runBlocking {
    val adminUid = signInTestUser(PamsimasRepository.BOOTSTRAP_ADMIN_EMAIL, markVerified = true)
    val adminRepo = PamsimasRepository(firestore, auth)

    val access = withTimeout(TIMEOUT_MS) { adminRepo.resolveCurrentUserAccess() }
    assertEquals(UserRole.ADMIN_SUPER, access.role)

    val adminDoc = withTimeout(TIMEOUT_MS) {
      firestore.collection("admins").document(adminUid).get().await()
    }
    assertTrue(adminDoc.exists())
    assertEquals("admin_super", adminDoc.getString("role"))

    // Create a Regular Admin
    val regularEmail = "petugas.${UUID.randomUUID().toString().take(6)}@weru.id"
    auth.signOut()
    val regularUid = signInTestUser(regularEmail, markVerified = true)
    auth.signOut()

    signInTestUser(PamsimasRepository.BOOTSTRAP_ADMIN_EMAIL, markVerified = true)
    withTimeout(TIMEOUT_MS) {
      adminRepo.saveAdminUser(
        uid = regularUid,
        email = regularEmail,
        nama = "Petugas Catat",
        role = "admin",
        aktif = true,
        izinKelolaPelanggan = true,
        izinEditPelanggan = true,
        izinHapusPelanggan = false,
        izinCatatMeter = true,
        izinBuatTagihan = true,
        izinInputPembayaran = true,
        izinLaporan = true,
        izinKeuangan = false
      )
    }
    auth.signOut()

    // Regular Admin signs in -> role is ADMIN, but saving tariff settings MUST fail with PERMISSION_DENIED
    signInTestUser(regularEmail, markVerified = true)
    val regularRepo = PamsimasRepository(firestore, auth)
    val regFinance = PamsimasFinanceRepository(firestore, auth)
    val regAccess = withTimeout(TIMEOUT_MS) { regularRepo.resolveCurrentUserAccess() }
    assertEquals(UserRole.ADMIN, regAccess.role)

    try {
      withTimeout(TIMEOUT_MS) {
        regFinance.saveTariffSettings(
          current = AppSettings(),
          tiers = listOf(
            TariffTier("Golongan 1", 1L, 7L, 3000L, 10000L),
            TariffTier("Golongan 2", 8L, null, 3000L, 0L)
          ),
          biayaTambahanNolM3 = 0L,
          tanggalMulaiBerlakuTarif = "2027-01-01",
          tiersBerikutnya = emptyList(),
          biayaTambahanNolM3Berikutnya = 0L,
          tanggalBerikutnyaMulaiBerlaku = "",
          actorNama = "Petugas Catat",
          allowOfflineQueue = false
        )
      }
      fail("Expected PERMISSION_DENIED when regular admin tries to change tariff settings")
    } catch (e: Exception) {
      val fsEx = e.findFirestoreException()
      assertNotNull("Expected nested FirebaseFirestoreException, got $e", fsEx)
      assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, fsEx!!.code)
    }
  }

  @Test
  fun emailPreFilledCustomer_autoActivatesAndLoadsBillsWithoutActivationRequest() = runBlocking {
    val suffix = UUID.randomUUID().toString().take(6)
    val samirahEmail = "samirah.$suffix@gmail.com"
    val samirahUid = signInTestUser(samirahEmail, markVerified = true)
    auth.signOut()

    signInTestUser(PamsimasRepository.BOOTSTRAP_ADMIN_EMAIL, markVerified = true)
    val adminRepo = PamsimasRepository(firestore, auth)
    val (customerId, _) = withTimeout(TIMEOUT_MS) {
      adminRepo.createCustomer(
        nama = "Samirah",
        noMeter = "001",
        alamat = "Dusun Weru",
        rtRw = "RT 01 / RW 01",
        noHp = "08123456789",
        emailPelanggan = samirahEmail,
        ownerUid = "",
        meterAwal = 10L
      )
    }
    val createdCustomer = withTimeout(FLOW_TIMEOUT_MS) {
      adminRepo.observeAllCustomers().first { it.data.any { c -> c.id == customerId } }.data
        .first { it.id == customerId }
    }
    val (billId, _) = withTimeout(TIMEOUT_MS) {
      adminRepo.recordMeterAndCreateBill(
        customer = createdCustomer,
        periode = "2026-11",
        meterAwal = 10L,
        meterAkhir = 20L,
        catatan = "Tagihan awal Samirah",
        settings = AppSettings(tarifPerM3 = 1000L, biayaTambahan = 5000L, modeBiayaTambahan = "semua")
      )
    }
    auth.signOut()

    signInTestUser(samirahEmail, markVerified = true)
    val samirahRepo = PamsimasRepository(firestore, auth)

    val matchedCustomer = withTimeout(FLOW_TIMEOUT_MS) {
      samirahRepo.observeMyCustomerProfile(samirahUid, samirahEmail)
        .first { it.data != null }.data!!
    }
    assertEquals("Samirah", matchedCustomer.nama)
    assertEquals("001", matchedCustomer.noMeter)
    assertEquals("", matchedCustomer.ownerUid)

    withTimeout(TIMEOUT_MS) {
      samirahRepo.claimOrUpdateMyProfile(
        customer = matchedCustomer,
        noHp = matchedCustomer.noHp,
        alamat = matchedCustomer.alamat
      )
    }

    val samirahBills = withTimeout(FLOW_TIMEOUT_MS) {
      samirahRepo.observeCustomerBills(samirahUid, samirahEmail)
        .first { it.data.any { b -> b.id == billId } }.data
    }
    assertTrue(samirahBills.any { it.id == billId && it.customerNama == "Samirah" })
  }

  private companion object {
    const val TIMEOUT_MS = 6000L
    const val FLOW_TIMEOUT_MS = 4000L
  }
}
