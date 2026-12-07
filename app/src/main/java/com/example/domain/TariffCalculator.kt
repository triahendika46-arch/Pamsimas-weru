package com.example.domain

import com.example.data.model.AppSettings
import com.example.data.model.TariffTier
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class BillCalculation(
  val meterAwal: Long,
  val meterAkhir: Long,
  val pemakaian: Long,
  val tarifPerM3: Long,
  val biayaPemakaian: Long,
  val biayaTambahan: Long,
  val totalTagihan: Long,
  val namaGolonganTarif: String = "",
  val effectiveDateApplied: String = ""
)

data class TransactionPaymentCalc(
  val totalTagihan: Long,
  val existingPaidBefore: Long,
  val remainingBeforePayment: Long,
  val creditApplied: Long,
  val cashOrTransferPaid: Long,
  val newBillPaidTotal: Long,
  val remainingAfterPayment: Long,
  val overpaymentCredit: Long,
  val newCustomerCreditBalance: Long,
  val incomeToRecognize: Long,
  val status: String
)

object TariffCalculator {
  const val DEFAULT_TARIF_PER_M3 = 2000L
  const val DEFAULT_BIAYA_TAMBAHAN = 5000L
  const val DEFAULT_BATAS_BEBAN_M3 = 8L
  const val DEFAULT_JATUH_TEMPO_TANGGAL = 15

  fun defaultTiers(): List<TariffTier> = listOf(
    TariffTier(
      namaGolongan = "Golongan 1",
      minM3 = 1L,
      maxM3 = 7L,
      tarifPerM3 = DEFAULT_TARIF_PER_M3,
      biayaTambahan = DEFAULT_BIAYA_TAMBAHAN
    ),
    TariffTier(
      namaGolongan = "Golongan 2",
      minM3 = 8L,
      maxM3 = null,
      tarifPerM3 = DEFAULT_TARIF_PER_M3,
      biayaTambahan = 0L
    )
  )

  fun formatTierRangeLabel(tier: TariffTier): String {
    val range = if (tier.maxM3 == null) {
      "≥ ${tier.minM3} m³"
    } else {
      "${tier.minM3}–${tier.maxM3} m³"
    }
    return "${tier.namaGolongan.ifBlank { "Golongan" }} ($range)"
  }

  fun defaultCustomerUsername(noPelanggan: String): String {
    return noPelanggan.trim()
      .lowercase()
      .replace(Regex("[^a-z0-9._\\-]"), "")
      .take(40)
  }

  fun validateTiers(tiers: List<TariffTier>): String? {
    if (tiers.isEmpty()) return "Minimal harus ada 1 golongan tarif."
    tiers.forEachIndexed { idx, tier ->
      if (tier.namaGolongan.trim().isEmpty()) {
        return "Nama golongan ke-${idx + 1} wajib diisi."
      }
      if (tier.minM3 < 1L) {
        return "${tier.namaGolongan}: Batas minimum pemakaian minimal 1 m³."
      }
      if (tier.maxM3 != null && tier.maxM3 < tier.minM3) {
        return "${tier.namaGolongan}: Batas maksimum (${tier.maxM3} m³) harus >= batas minimum (${tier.minM3} m³)."
      }
      if (tier.tarifPerM3 < 0L) {
        return "${tier.namaGolongan}: Tarif per m³ tidak boleh negatif."
      }
      if (tier.biayaTambahan < 0L) {
        return "${tier.namaGolongan}: Biaya tambahan tidak boleh negatif."
      }
    }
    val sorted = tiers.sortedBy { it.minM3 }
    if (sorted.first().minM3 != 1L) {
      return "Golongan pertama harus dimulai dari 1 m³."
    }
    for (i in 0 until sorted.lastIndex) {
      val curr = sorted[i]
      val next = sorted[i + 1]
      val currMax = curr.maxM3
        ?: return "${curr.namaGolongan}: Hanya golongan terakhir yang boleh tanpa batas maksimum (ke atas)."
      if (next.minM3 <= currMax) {
        return "${next.namaGolongan} (mulai ${next.minM3} m³) tumpang tindih dengan ${curr.namaGolongan} (maks $currMax m³)."
      }
      if (next.minM3 != currMax + 1L) {
        return "${next.namaGolongan} harus dimulai dari ${currMax + 1} m³ agar tidak ada pemakaian yang terlewat."
      }
    }
    return null
  }

  data class EffectiveTierSet(
    val tiers: List<TariffTier>,
    val biayaTambahanNolM3: Long,
    val effectiveDate: String,
    val isScheduledOverride: Boolean = false
  )

  data class EffectiveTariff(
    val tarifPerM3: Long,
    val biayaTambahan: Long,
    val modeBiayaTambahan: String,
    val golonganTarget: List<String>,
    val batasPemakaianBeban: Long,
    val periodeMulaiBerlaku: String,
    val isScheduledOverride: Boolean = false
  )

  private fun normalizeReferenceIsoDate(periode: String, tanggalCatat: String?): String {
    val cleanDate = tanggalCatat?.trim().orEmpty()
    if (cleanDate.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) return cleanDate
    val cleanPeriode = periode.trim()
    if (cleanPeriode.matches(Regex("^\\d{4}-\\d{2}$"))) return "$cleanPeriode-01"
    return currentIsoDate()
  }

  private fun normalizeEffectiveIsoDate(rawDate: String, fallbackPeriode: String = "2026-01"): String {
    val clean = rawDate.trim()
    if (clean.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) return clean
    if (clean.matches(Regex("^\\d{4}-\\d{2}$"))) return "$clean-01"
    val cleanFallback = fallbackPeriode.trim()
    if (cleanFallback.matches(Regex("^\\d{4}-\\d{2}$"))) return "$cleanFallback-01"
    return "2026-01-01"
  }

  fun resolveEffectiveTierSet(
    settings: AppSettings,
    periode: String = currentPeriode(),
    tanggalCatat: String? = null
  ): EffectiveTierSet {
    val refDate = normalizeReferenceIsoDate(periode, tanggalCatat)

    // 1. Check scheduled future tariff (by ISO date or legacy YYYY-MM period)
    val scheduledDateRaw = settings.tanggalBerikutnyaMulaiBerlaku.trim()
      .ifBlank { settings.periodeBerikutnyaMulaiBerlaku.trim() }
    if (scheduledDateRaw.isNotBlank()) {
      val scheduledIso = normalizeEffectiveIsoDate(scheduledDateRaw)
      val scheduledTiers = when {
        settings.tariffTiersBerikutnya.isNotEmpty() -> settings.tariffTiersBerikutnya
        settings.tarifBerikutnyaPerM3 > 0L -> listOf(
          TariffTier("Golongan 1", 1L, 7L, settings.tarifBerikutnyaPerM3, settings.biayaTambahanBerikutnya),
          TariffTier("Golongan 2", 8L, null, settings.tarifBerikutnyaPerM3, 0L)
        )
        else -> emptyList()
      }
      if (scheduledTiers.isNotEmpty() && refDate >= scheduledIso) {
        return EffectiveTierSet(
          tiers = scheduledTiers.sortedBy { it.minM3 },
          biayaTambahanNolM3 = settings.biayaTambahanNolM3Berikutnya.coerceAtLeast(0L),
          effectiveDate = scheduledIso,
          isScheduledOverride = true
        )
      }
    }

    val activeEffectiveIso = normalizeEffectiveIsoDate(
      settings.tanggalMulaiBerlakuTarif.ifBlank { settings.periodeMulaiBerlaku },
      settings.periodeMulaiBerlaku
    )

    // 2. If refDate is earlier than current active tariff's start date, inspect historical snapshots
    if (refDate < activeEffectiveIso && settings.riwayatTarif.isNotEmpty()) {
      val historicalMatch = settings.riwayatTarif
        .mapNotNull { parseTariffHistoryLine(it) }
        .filter { normalizeEffectiveIsoDate(it.periodeMulai) <= refDate }
        .maxByOrNull { normalizeEffectiveIsoDate(it.periodeMulai) }
      if (historicalMatch != null) {
        val histTiers = if (historicalMatch.tiers.isNotEmpty()) {
          historicalMatch.tiers
        } else {
          listOf(
            TariffTier("Golongan 1", 1L, 7L, historicalMatch.tarifPerM3, historicalMatch.biayaTambahan),
            TariffTier(
              "Golongan 2",
              8L,
              null,
              historicalMatch.tarifPerM3,
              if (historicalMatch.mode == "semua") historicalMatch.biayaTambahan else 0L
            )
          )
        }
        return EffectiveTierSet(
          tiers = histTiers.sortedBy { it.minM3 },
          biayaTambahanNolM3 = historicalMatch.biayaNolM3,
          effectiveDate = normalizeEffectiveIsoDate(historicalMatch.periodeMulai),
          isScheduledOverride = false
        )
      }
    }

    // 3. Active tiered settings
    val activeTiers = settings.tariffTiers.ifEmpty { defaultTiers() }.sortedBy { it.minM3 }
    return EffectiveTierSet(
      tiers = activeTiers,
      biayaTambahanNolM3 = settings.biayaTambahanNolM3.coerceAtLeast(0L),
      effectiveDate = activeEffectiveIso,
      isScheduledOverride = false
    )
  }

  fun resolveEffectiveTariff(periode: String, settings: AppSettings): EffectiveTariff {
    val tierSet = resolveEffectiveTierSet(settings, periode)
    val primary = tierSet.tiers.firstOrNull() ?: defaultTiers().first()
    val hasDifferentSecond = tierSet.tiers.size > 1 && tierSet.tiers[1].biayaTambahan == 0L
    val modeLabel = if (hasDifferentSecond) {
      "bertingkat (${tierSet.tiers.size} golongan)"
    } else {
      settings.modeBiayaTambahan.ifBlank { "bertingkat" }
    }
    return EffectiveTariff(
      tarifPerM3 = primary.tarifPerM3,
      biayaTambahan = primary.biayaTambahan,
      modeBiayaTambahan = modeLabel,
      golonganTarget = settings.golonganTargetBiaya,
      batasPemakaianBeban = (primary.maxM3 ?: 7L) + 1L,
      periodeMulaiBerlaku = tierSet.effectiveDate,
      isScheduledOverride = tierSet.isScheduledOverride
    )
  }

  fun calculate(
    meterAwal: Long,
    meterAkhir: Long,
    tiers: List<TariffTier> = defaultTiers(),
    biayaTambahanNolM3: Long = 0L,
    allowCorrectionDecrease: Boolean = false,
    effectiveDateApplied: String = currentIsoDate()
  ): BillCalculation {
    require(meterAwal >= 0L) { "Meter awal tidak boleh negatif" }
    require(biayaTambahanNolM3 >= 0L) { "Biaya tambahan 0 m³ tidak boleh negatif" }
    if (!allowCorrectionDecrease) {
      require(meterAkhir >= meterAwal) {
        "Meter akhir ($meterAkhir) harus >= meter awal ($meterAwal)"
      }
    } else {
      require(meterAkhir >= 0L) { "Meter akhir koreksi tidak boleh negatif" }
    }

    val pemakaian = (meterAkhir - meterAwal).coerceAtLeast(0L)
    val sortedTiers = tiers.ifEmpty { defaultTiers() }.sortedBy { it.minM3 }

    if (pemakaian == 0L) {
      val baseRate = sortedTiers.first().tarifPerM3.coerceAtLeast(0L)
      val nolFee = biayaTambahanNolM3.coerceAtLeast(0L)
      return BillCalculation(
        meterAwal = meterAwal,
        meterAkhir = meterAkhir,
        pemakaian = 0L,
        tarifPerM3 = baseRate,
        biayaPemakaian = 0L,
        biayaTambahan = nolFee,
        totalTagihan = nolFee,
        namaGolonganTarif = if (nolFee == 0L) "Pemakaian 0 m³ (Bebas Biaya Tambahan)" else "Pemakaian 0 m³",
        effectiveDateApplied = effectiveDateApplied
      )
    }

    val matchedTier = sortedTiers.firstOrNull { tier ->
      pemakaian >= tier.minM3 && (tier.maxM3 == null || pemakaian <= tier.maxM3)
    } ?: if (pemakaian < sortedTiers.first().minM3) {
      sortedTiers.first()
    } else {
      sortedTiers.last()
    }

    val rate = matchedTier.tarifPerM3.coerceAtLeast(0L)
    val extra = matchedTier.biayaTambahan.coerceAtLeast(0L)
    val biayaPemakaian = pemakaian * rate
    val totalTagihan = biayaPemakaian + extra

    return BillCalculation(
      meterAwal = meterAwal,
      meterAkhir = meterAkhir,
      pemakaian = pemakaian,
      tarifPerM3 = rate,
      biayaPemakaian = biayaPemakaian,
      biayaTambahan = extra,
      totalTagihan = totalTagihan,
      namaGolonganTarif = formatTierRangeLabel(matchedTier),
      effectiveDateApplied = effectiveDateApplied
    )
  }

  fun calculate(
    meterAwal: Long,
    meterAkhir: Long,
    settings: AppSettings,
    periode: String = currentPeriode(),
    tanggalCatat: String? = null,
    customerGolongan: String = "rumah_tangga",
    allowCorrectionDecrease: Boolean = false
  ): BillCalculation {
    val effectiveSet = resolveEffectiveTierSet(settings, periode, tanggalCatat)
    return calculate(
      meterAwal = meterAwal,
      meterAkhir = meterAkhir,
      tiers = effectiveSet.tiers,
      biayaTambahanNolM3 = effectiveSet.biayaTambahanNolM3,
      allowCorrectionDecrease = allowCorrectionDecrease,
      effectiveDateApplied = effectiveSet.effectiveDate
    )
  }

  // Legacy flat calculation helper preserved for callers needing explicit flat parameters
  fun calculateFlat(
    meterAwal: Long,
    meterAkhir: Long,
    tarifPerM3: Long = DEFAULT_TARIF_PER_M3,
    biayaTambahanSetting: Long = DEFAULT_BIAYA_TAMBAHAN,
    allowCorrectionDecrease: Boolean = false
  ): BillCalculation {
    require(meterAwal >= 0L) { "Meter awal tidak boleh negatif" }
    require(tarifPerM3 >= 0L) { "Tarif air per m³ tidak boleh negatif" }
    require(biayaTambahanSetting >= 0L) { "Biaya tambahan tidak boleh negatif" }
    if (!allowCorrectionDecrease) {
      require(meterAkhir >= meterAwal) { "Meter akhir ($meterAkhir) harus >= meter awal ($meterAwal)" }
    } else {
      require(meterAkhir >= 0L) { "Meter akhir koreksi tidak boleh negatif" }
    }
    val pemakaian = (meterAkhir - meterAwal).coerceAtLeast(0L)
    val biayaPemakaian = pemakaian * tarifPerM3
    val extra = if (pemakaian == 0L) 0L else biayaTambahanSetting
    return BillCalculation(
      meterAwal = meterAwal,
      meterAkhir = meterAkhir,
      pemakaian = pemakaian,
      tarifPerM3 = tarifPerM3,
      biayaPemakaian = biayaPemakaian,
      biayaTambahan = extra,
      totalTagihan = biayaPemakaian + extra
    )
  }

  fun isSettledStatus(status: String): Boolean = status == "lunas" || status == "lebih_bayar"

  fun calculateTransactionPayment(
    totalTagihan: Long,
    existingPaid: Long,
    customerCreditBefore: Long,
    paymentInput: Long,
    useCredit: Boolean
  ): TransactionPaymentCalc {
    require(totalTagihan >= 0L) { "Total tagihan tidak boleh negatif" }
    require(existingPaid >= 0L) { "Jumlah sudah dibayar tidak boleh negatif" }
    require(customerCreditBefore >= 0L) { "Saldo kredit tidak boleh negatif" }
    require(paymentInput >= 0L) { "Jumlah pembayaran tidak boleh negatif" }

    val remainingBefore = (totalTagihan - existingPaid).coerceAtLeast(0L)
    val creditApplied = if (useCredit) minOf(customerCreditBefore, remainingBefore) else 0L
    val afterCreditRemaining = (remainingBefore - creditApplied).coerceAtLeast(0L)
    val cashAppliedToBill = minOf(paymentInput, afterCreditRemaining)
    val overpaymentCredit = (paymentInput - cashAppliedToBill).coerceAtLeast(0L)
    val newBillPaidTotal = (existingPaid + creditApplied + cashAppliedToBill).coerceAtMost(totalTagihan)
    val remainingAfter = (totalTagihan - newBillPaidTotal).coerceAtLeast(0L)
    val newCreditBalance = (customerCreditBefore - creditApplied + overpaymentCredit).coerceAtLeast(0L)
    // Only recognize income for what actually settles the water bill (applied credit + applied cash/transfer).
    // Unapplied overpayment remains in customer's saldoKredit until applied to a future bill.
    val incomeToRecognize = (creditApplied + cashAppliedToBill).coerceAtLeast(0L)

    val status = when {
      overpaymentCredit > 0L -> "lebih_bayar"
      totalTagihan == 0L -> "lunas"
      newBillPaidTotal == 0L -> "belum_lunas"
      remainingAfter > 0L -> "kurang_bayar"
      else -> "lunas"
    }

    return TransactionPaymentCalc(
      totalTagihan = totalTagihan,
      existingPaidBefore = existingPaid,
      remainingBeforePayment = remainingBefore,
      creditApplied = creditApplied,
      cashOrTransferPaid = paymentInput,
      newBillPaidTotal = newBillPaidTotal,
      remainingAfterPayment = remainingAfter,
      overpaymentCredit = overpaymentCredit,
      newCustomerCreditBalance = newCreditBalance,
      incomeToRecognize = incomeToRecognize,
      status = status
    )
  }

  data class ParsedTariffHistory(
    val periodeMulai: String,
    val tarifPerM3: Long,
    val biayaTambahan: Long,
    val mode: String,
    val golonganList: List<String>,
    val actorNama: String,
    val tanggal: String,
    val biayaNolM3: Long = 0L,
    val tiers: List<TariffTier> = emptyList()
  )

  fun encodeTieredHistoryEntry(
    effectiveDate: String,
    biayaNolM3: Long,
    tiers: List<TariffTier>,
    actorNama: String,
    savedOnDate: String = currentIsoDate()
  ): String {
    val encodedTiers = tiers.joinToString(";") { t ->
      val cleanName = t.namaGolongan.replace("|", " ").replace("~", " ").replace(";", ",").trim().ifBlank { "Golongan" }
      val maxToken = t.maxM3?.toString() ?: "*"
      "$cleanName~${t.minM3}~$maxToken~${t.tarifPerM3}~${t.biayaTambahan}"
    }
    val cleanActor = actorNama.replace("|", " ").trim().take(30).ifBlank { "Admin Super" }
    return "TIERED|${effectiveDate.trim()}|$biayaNolM3|$cleanActor|$savedOnDate|$encodedTiers".take(580)
  }

  fun parseTariffHistoryLine(line: String): ParsedTariffHistory? {
    val parts = line.split("|")
    if (parts.firstOrNull() == "TIERED" && parts.size >= 6) {
      val effectiveDate = parts[1].trim()
      val nolM3 = parts[2].toLongOrNull() ?: 0L
      val actor = parts[3].trim().ifBlank { "Admin Super" }
      val savedDate = parts[4].trim().ifBlank { effectiveDate }
      val tiers = parts[5].split(";").mapNotNull { token ->
        val segs = token.split("~")
        if (segs.size < 5) null else {
          val min = segs[1].toLongOrNull() ?: 1L
          val max = if (segs[2] == "*" || segs[2].isBlank()) null else segs[2].toLongOrNull()
          val rate = segs[3].toLongOrNull() ?: DEFAULT_TARIF_PER_M3
          val extra = segs[4].toLongOrNull() ?: 0L
          TariffTier(segs[0], min, max, rate, extra)
        }
      }
      val first = tiers.firstOrNull()
      return ParsedTariffHistory(
        periodeMulai = effectiveDate,
        tarifPerM3 = first?.tarifPerM3 ?: DEFAULT_TARIF_PER_M3,
        biayaTambahan = first?.biayaTambahan ?: 0L,
        mode = "bertingkat (${tiers.size} gol)",
        golonganList = tiers.map { formatTierRangeLabel(it) },
        actorNama = actor,
        tanggal = savedDate,
        biayaNolM3 = nolM3,
        tiers = tiers
      )
    }

    if (parts.size < 4) return null
    val periode = parts[0].trim()
    val tarif = parts[1].toLongOrNull() ?: return null
    val biaya = parts[2].toLongOrNull() ?: return null
    val mode = parts.getOrElse(3) { "semua" }
    val golongan = parts.getOrElse(4) { "" }.split(",").map { it.trim() }.filter { it.isNotBlank() }
    val actor = parts.getOrElse(5) { "Admin Super" }
    val tanggal = parts.getOrElse(6) { "-" }
    return ParsedTariffHistory(periode, tarif, biaya, mode, golongan, actor, tanggal)
  }

  fun formatEffectiveDateLabel(dateStr: String): String {
    val clean = dateStr.trim()
    if (clean.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
      val parts = clean.split("-")
      return "${parts[2]} ${monthName(parts[1])} ${parts[0]}"
    }
    if (clean.matches(Regex("^\\d{4}-\\d{2}$"))) {
      return formatPeriode(clean)
    }
    return clean.ifBlank { "-" }
  }

  fun formatRupiah(amount: Long): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"))
    val prefix = if (amount < 0L) "-Rp" else "Rp"
    return "$prefix${formatter.format(kotlin.math.abs(amount))}"
  }

  fun currentPeriode(): String {
    val cal = Calendar.getInstance()
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    return "%04d-%02d".format(year, month)
  }

  fun currentDateId(): String {
    val sdf = SimpleDateFormat("dd MMMM yyyy", Locale.forLanguageTag("id-ID"))
    return sdf.format(Date())
  }

  fun currentIsoDate(): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    return sdf.format(Date())
  }

  fun formatDateId(date: Date): String {
    val sdf = SimpleDateFormat("dd MMMM yyyy", Locale.forLanguageTag("id-ID"))
    return sdf.format(date)
  }

  fun dueDateString(periode: String, dueDay: Int = DEFAULT_JATUH_TEMPO_TANGGAL): String {
    val parts = periode.split("-")
    val year = parts.getOrNull(0)?.toIntOrNull() ?: return "Tanggal $dueDay"
    val month = parts.getOrNull(1)?.toIntOrNull() ?: return "Tanggal $dueDay"
    val safeDay = dueDay.coerceIn(1, 28)
    return "%04d-%02d-%02d".format(year, month, safeDay)
  }

  fun isOverdue(periode: String, status: String, dueDay: Int = DEFAULT_JATUH_TEMPO_TANGGAL): Boolean {
    if (isSettledStatus(status)) return false
    val parts = periode.split("-")
    val billYear = parts.getOrNull(0)?.toIntOrNull() ?: return false
    val billMonth = parts.getOrNull(1)?.toIntOrNull() ?: return false
    val now = Calendar.getInstance()
    val curYear = now.get(Calendar.YEAR)
    val curMonth = now.get(Calendar.MONTH) + 1
    val curDay = now.get(Calendar.DAY_OF_MONTH)
    return when {
      billYear < curYear -> true
      billYear == curYear && billMonth < curMonth -> true
      billYear == curYear && billMonth == curMonth && curDay > dueDay.coerceIn(1, 28) -> true
      else -> false
    }
  }

  fun formatPeriode(periode: String): String {
    val parts = periode.split("-")
    if (parts.size != 2) return periode
    val year = parts[0]
    val monthName = monthName(parts[1])
    return "$monthName $year"
  }

  fun monthName(monthMm: String): String = when (monthMm.padStart(2, '0')) {
    "01" -> "Januari"
    "02" -> "Februari"
    "03" -> "Maret"
    "04" -> "April"
    "05" -> "Mei"
    "06" -> "Juni"
    "07" -> "Juli"
    "08" -> "Agustus"
    "09" -> "September"
    "10" -> "Oktober"
    "11" -> "November"
    "12" -> "Desember"
    else -> monthMm
  }
}
