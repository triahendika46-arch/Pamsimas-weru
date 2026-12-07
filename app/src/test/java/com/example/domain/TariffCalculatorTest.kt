package com.example.domain

import com.example.data.model.AppSettings
import com.example.data.model.Customer
import com.example.data.model.TariffTier
import com.example.util.ExcelUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class TariffCalculatorTest {
  @Test
  fun defaultTieredTariff_zeroIsZero_oneToSevenAdds5000_eightPlusNoExtraFee() {
    val zero = TariffCalculator.calculate(100L, 100L)
    assertEquals(0L, zero.pemakaian)
    assertEquals(2000L, zero.tarifPerM3)
    assertEquals(0L, zero.biayaPemakaian)
    assertEquals(0L, zero.biayaTambahan)
    assertEquals(0L, zero.totalTagihan)

    val one = TariffCalculator.calculate(100L, 101L)
    assertEquals(1L, one.pemakaian)
    assertEquals(2000L, one.biayaPemakaian)
    assertEquals(5000L, one.biayaTambahan)
    assertEquals(7000L, one.totalTagihan)
    assertTrue(one.namaGolonganTarif.contains("Golongan 1"))

    val seven = TariffCalculator.calculate(100L, 107L)
    assertEquals(7L, seven.pemakaian)
    assertEquals(14000L, seven.biayaPemakaian)
    assertEquals(5000L, seven.biayaTambahan)
    assertEquals(19000L, seven.totalTagihan)

    val eight = TariffCalculator.calculate(100L, 108L)
    assertEquals(8L, eight.pemakaian)
    assertEquals(16000L, eight.biayaPemakaian)
    assertEquals(0L, eight.biayaTambahan)
    assertEquals(16000L, eight.totalTagihan)
    assertTrue(eight.namaGolonganTarif.contains("Golongan 2"))

    val nine = TariffCalculator.calculate(100L, 109L)
    assertEquals(9L, nine.pemakaian)
    assertEquals(18000L, nine.biayaPemakaian)
    assertEquals(0L, nine.biayaTambahan)
    assertEquals(18000L, nine.totalTagihan)
  }

  @Test
  fun customThreeTiers_andValidation_workCorrectly() {
    val threeTiers = listOf(
      TariffTier("Golongan 1", 1L, 7L, 2000L, 5000L),
      TariffTier("Golongan 2", 8L, 15L, 2500L, 2000L),
      TariffTier("Golongan 3", 16L, null, 3000L, 0L)
    )
    assertNull(TariffCalculator.validateTiers(threeTiers))

    val tier3 = TariffCalculator.calculate(
      meterAwal = 10L,
      meterAkhir = 30L,
      tiers = threeTiers,
      biayaTambahanNolM3 = 0L
    )
    assertEquals(20L, tier3.pemakaian)
    assertEquals(3000L, tier3.tarifPerM3)
    assertEquals(60000L, tier3.biayaPemakaian)
    assertEquals(0L, tier3.biayaTambahan)
    assertEquals(60000L, tier3.totalTagihan)
    assertTrue(tier3.namaGolonganTarif.contains("Golongan 3"))

    val overlapping = listOf(
      TariffTier("Golongan 1", 1L, 7L, 2000L, 5000L),
      TariffTier("Golongan 2", 7L, null, 2000L, 0L)
    )
    assertNotNull(TariffCalculator.validateTiers(overlapping))

    val gapTiers = listOf(
      TariffTier("Golongan 1", 1L, 7L, 2000L, 5000L),
      TariffTier("Golongan 2", 10L, null, 2000L, 0L)
    )
    assertNotNull(TariffCalculator.validateTiers(gapTiers))
  }

  @Test
  fun scheduledTariffByIsoDate_doesNotMutatePreviousDates() {
    val activeTiers = listOf(
      TariffTier("Golongan 1", 1L, 7L, 2000L, 5000L),
      TariffTier("Golongan 2", 8L, null, 2000L, 0L)
    )
    val nextTiers = listOf(
      TariffTier("Golongan 1", 1L, 10L, 2500L, 6000L),
      TariffTier("Golongan 2", 11L, null, 3000L, 0L)
    )
    val settings = AppSettings(
      tariffTiers = activeTiers,
      tanggalMulaiBerlakuTarif = "2026-01-01",
      periodeMulaiBerlaku = "2026-01",
      tariffTiersBerikutnya = nextTiers,
      biayaTambahanNolM3Berikutnya = 0L,
      tanggalBerikutnyaMulaiBerlaku = "2027-01-01"
    )
    val prevEff = TariffCalculator.resolveEffectiveTierSet(settings, "2026-12", "2026-12-31")
    assertEquals(2000L, prevEff.tiers.first().tarifPerM3)
    assertEquals(5000L, prevEff.tiers.first().biayaTambahan)
    assertFalse(prevEff.isScheduledOverride)

    val nextEff = TariffCalculator.resolveEffectiveTierSet(settings, "2027-01", "2027-01-01")
    assertEquals(2500L, nextEff.tiers.first().tarifPerM3)
    assertEquals(6000L, nextEff.tiers.first().biayaTambahan)
    assertTrue(nextEff.isScheduledOverride)

    // Historical snapshot fallback when active tariff is newer than target date
    val encodedHist = TariffCalculator.encodeTieredHistoryEntry(
      effectiveDate = "2026-01-01",
      biayaNolM3 = 0L,
      tiers = activeTiers,
      actorNama = "Hendika WP",
      savedOnDate = "2026-01-01"
    )
    val updatedSettings = AppSettings(
      tariffTiers = nextTiers,
      tanggalMulaiBerlakuTarif = "2027-01-01",
      periodeMulaiBerlaku = "2027-01",
      riwayatTarif = listOf(encodedHist)
    )
    val oldBillCalc = TariffCalculator.calculate(
      meterAwal = 10L,
      meterAkhir = 15L,
      settings = updatedSettings,
      periode = "2026-11",
      tanggalCatat = "2026-11-10"
    )
    assertEquals(2000L, oldBillCalc.tarifPerM3)
    assertEquals(5000L, oldBillCalc.biayaTambahan)
    assertEquals(15000L, oldBillCalc.totalTagihan)
  }

  @Test
  fun bundled170CustomersJson_parsesP01ToP170_withoutDuplicates() {
    val assetFile = listOf(
      File("src/main/assets/pamsimas_weru_170_customers.json"),
      File("app/src/main/assets/pamsimas_weru_170_customers.json")
    ).first { it.exists() }
    val preview = ExcelUtils.parseCustomerJsonBytes(assetFile.readBytes(), emptyList())
    assertEquals(170, preview.rows.size)
    assertEquals(170, preview.validCount)
    assertEquals(0, preview.duplicateCount)
    assertEquals(0, preview.errorCount)
    assertEquals("P01", preview.rows.first().noPelanggan)
    assertEquals("Edi Inoma", preview.rows.first().nama)
    assertEquals("P170", preview.rows.last().noPelanggan)

    // Re-importing same customers detects all 170 as existing duplicates
    val existing = preview.rows.map {
      Customer(id = it.noPelanggan, noMeter = it.noPelanggan, nama = it.nama, alamat = it.alamat)
    }
    val secondPass = ExcelUtils.parseCustomerJsonBytes(assetFile.readBytes(), existing)
    assertEquals(0, secondPass.validCount)
    assertEquals(170, secondPass.duplicateCount)
  }

  @Test
  fun xlsxExportAndParse_roundTripSucceeds() {
    val out = ByteArrayOutputStream()
    ExcelUtils.writeXlsxToStream(
      outputStream = out,
      sheetName = "Data Pelanggan",
      headers = listOf("No", "No Pelanggan", "Nama", "Alamat"),
      rows = listOf(
        listOf("1", "P01", "Edi Inoma", "Weru RT/RW 02/02"),
        listOf("2", "P02", "Ita (Agus)", "Weru RT/RW 02/02")
      )
    )
    val parsed = ExcelUtils.parseCustomerImportStream(
      inputStream = ByteArrayInputStream(out.toByteArray()),
      fileName = "pelanggan.xlsx",
      existingCustomers = emptyList()
    )
    assertEquals("Data Pelanggan", parsed.sheetName)
    assertEquals(2, parsed.validCount)
    assertEquals("P01", parsed.rows[0].noPelanggan)
    assertEquals("Edi Inoma", parsed.rows[0].nama)
    assertEquals("P02", parsed.rows[1].noPelanggan)
  }
}
