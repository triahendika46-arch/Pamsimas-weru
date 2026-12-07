package com.example.ui.admin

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AppSettings
import com.example.data.model.TariffTier
import com.example.domain.TariffCalculator
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LeafGreenSecondary
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingText
import com.example.ui.theme.WaterBlueContainer
import com.example.ui.theme.WaterBluePrimary

private data class EditableTierState(
  val namaGolongan: String,
  val minM3Text: String,
  val maxM3Text: String,
  val isUnlimited: Boolean,
  val tarifPerM3Text: String,
  val biayaTambahanText: String
) {
  fun toTariffTier(): TariffTier = TariffTier(
    namaGolongan = namaGolongan.trim().ifBlank { "Golongan" },
    minM3 = (minM3Text.toLongOrNull() ?: 1L).coerceAtLeast(1L),
    maxM3 = if (isUnlimited) null else maxM3Text.toLongOrNull()?.coerceAtLeast(1L),
    tarifPerM3 = (tarifPerM3Text.toLongOrNull() ?: 0L).coerceAtLeast(0L),
    biayaTambahan = (biayaTambahanText.toLongOrNull() ?: 0L).coerceAtLeast(0L)
  )

  companion object {
    fun fromTier(tier: TariffTier): EditableTierState = EditableTierState(
      namaGolongan = tier.namaGolongan,
      minM3Text = tier.minM3.toString(),
      maxM3Text = tier.maxM3?.toString() ?: "",
      isUnlimited = tier.maxM3 == null,
      tarifPerM3Text = tier.tarifPerM3.toString(),
      biayaTambahanText = tier.biayaTambahan.toString()
    )
  }
}

@Composable
fun AdminTariffSettingsSection(
  isSuperAdmin: Boolean,
  appSettings: AppSettings,
  onSaveTariffSettings: (List<TariffTier>, Long, String, List<TariffTier>, Long, String) -> Unit
) {
  val activeInitialTiers = remember(appSettings) {
    appSettings.tariffTiers.ifEmpty { TariffCalculator.defaultTiers() }
  }
  val editableTiers = remember(appSettings) {
    mutableStateListOf<EditableTierState>().apply {
      addAll(activeInitialTiers.map { EditableTierState.fromTier(it) })
    }
  }
  var biayaNolM3Text by remember(appSettings) { mutableStateOf(appSettings.biayaTambahanNolM3.toString()) }
  var tanggalMulai by remember(appSettings) {
    mutableStateOf(
      appSettings.tanggalMulaiBerlakuTarif.ifBlank {
        appSettings.periodeMulaiBerlaku.takeIf { it.length >= 7 }?.let { "$it-01" } ?: "2026-01-01"
      }
    )
  }

  var scheduledDate by remember(appSettings) { mutableStateOf(appSettings.tanggalBerikutnyaMulaiBerlaku) }
  var scheduledBiayaNolText by remember(appSettings) {
    mutableStateOf(appSettings.biayaTambahanNolM3Berikutnya.toString())
  }
  val scheduledTiers = remember(appSettings) {
    mutableStateListOf<EditableTierState>().apply {
      val list = appSettings.tariffTiersBerikutnya.ifEmpty { activeInitialTiers }
      addAll(list.map { EditableTierState.fromTier(it) })
    }
  }

  var showConfirmDialog by remember { mutableStateOf(false) }

  val effective = TariffCalculator.resolveEffectiveTierSet(
    periode = TariffCalculator.currentPeriode(),
    settings = appSettings,
    tanggalCatat = TariffCalculator.currentIsoDate()
  )
  val currentDraftTiers = editableTiers.map { it.toTariffTier() }
  val validationError = TariffCalculator.validateTiers(currentDraftTiers)
  val scheduledDraftTiers = if (scheduledDate.isNotBlank()) scheduledTiers.map { it.toTariffTier() } else emptyList()
  val scheduledError = if (scheduledDate.isNotBlank()) TariffCalculator.validateTiers(scheduledDraftTiers) else null
  val draftBiayaNol = biayaNolM3Text.toLongOrNull() ?: 0L

  val previewSettings = appSettings.copy(
    tariffTiers = currentDraftTiers,
    biayaTambahanNolM3 = draftBiayaNol,
    tanggalMulaiBerlakuTarif = tanggalMulai.ifBlank { "2026-01-01" },
    tariffTiersBerikutnya = emptyList(),
    tanggalBerikutnyaMulaiBerlaku = ""
  )

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = WaterBlueContainer)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = WaterBluePrimary)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Tarif Air Bertingkat Sedang Aktif", style = MaterialTheme.typography.titleMedium, color = WaterBluePrimary)
          }
          Text(
            text = "0 m³: Biaya tambahan ${TariffCalculator.formatRupiah(effective.biayaTambahanNolM3)}",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono)
          )
          effective.tiers.forEach { t ->
            Text(
              text = "${TariffCalculator.formatTierRangeLabel(t)}: ${TariffCalculator.formatRupiah(t.tarifPerM3)}/m³ + Tambahan ${TariffCalculator.formatRupiah(t.biayaTambahan)}",
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold)
            )
          }
          Text(
            text = "Mulai berlaku: ${effective.effectiveDate}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }

    if (!isSuperAdmin) {
      item {
        Surface(color = StatusPendingBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
          Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = StatusPendingText)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Mode Lihat Saja: Admin biasa hanya dapat melihat tarif. Hanya Admin Super yang dapat mengubah golongan tarif.",
              style = MaterialTheme.typography.bodySmall,
              color = StatusPendingText
            )
          }
        }
      }
    }

    item {
      Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Pengaturan Golongan Tarif & Biaya Tambahan", style = MaterialTheme.typography.titleMedium)

          OutlinedTextField(
            value = tanggalMulai,
            onValueChange = { tanggalMulai = it },
            label = { Text("Tanggal Mulai Berlaku Tarif (YYYY-MM-DD)") },
            enabled = isSuperAdmin,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("tariff_effective_date_input")
          )
          OutlinedTextField(
            value = biayaNolM3Text,
            onValueChange = { biayaNolM3Text = it.filter { c -> c.isDigit() } },
            label = { Text("Biaya Tambahan untuk 0 m³ (Rp)") },
            enabled = isSuperAdmin,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("tariff_zero_fee_input")
          )

          editableTiers.forEachIndexed { idx, tierState ->
            TierEditorCard(
              index = idx,
              state = tierState,
              enabled = isSuperAdmin,
              canDelete = isSuperAdmin && editableTiers.size > 1 && idx > 0,
              onChange = { editableTiers[idx] = it },
              onDelete = { editableTiers.removeAt(idx) }
            )
          }

          if (isSuperAdmin) {
            OutlinedButton(
              onClick = {
                val last = editableTiers.lastOrNull()?.toTariffTier()
                val nextMin = (last?.maxM3 ?: (last?.minM3 ?: 7L)) + 1L
                editableTiers.add(
                  EditableTierState(
                    namaGolongan = "Golongan ${editableTiers.size + 1}",
                    minM3Text = nextMin.toString(),
                    maxM3Text = "",
                    isUnlimited = true,
                    tarifPerM3Text = (last?.tarifPerM3 ?: TariffCalculator.DEFAULT_TARIF_PER_M3).toString(),
                    biayaTambahanText = "0"
                  )
                )
              },
              modifier = Modifier.fillMaxWidth().testTag("add_tariff_tier_button"),
              shape = RoundedCornerShape(10.dp)
            ) {
              Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("+ Tambah Golongan Tarif")
            }
          }

          val combinedErr = validationError ?: scheduledError
          if (combinedErr != null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
              Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(combinedErr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
              }
            }
          } else {
            Surface(color = WaterBlueContainer.copy(alpha = 0.5f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Simulasi Tagihan Otomatis", style = MaterialTheme.typography.labelLarge, color = WaterBluePrimary)
                listOf(0L, 1L, 7L, 8L, 9L).forEach { sampleUsage ->
                  val res = TariffCalculator.calculate(
                    meterAwal = 0L,
                    meterAkhir = sampleUsage,
                    settings = previewSettings,
                    periode = TariffCalculator.currentPeriode(),
                    tanggalCatat = tanggalMulai.ifBlank { TariffCalculator.currentIsoDate() }
                  )
                  Text(
                    text = "$sampleUsage m³ (${res.namaGolonganTarif}): ${TariffCalculator.formatRupiah(res.biayaPemakaian)} + ${TariffCalculator.formatRupiah(res.biayaTambahan)} = ${TariffCalculator.formatRupiah(res.totalTagihan)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono)
                  )
                }
              }
            }
          }

          HorizontalDivider()
          Text("Jadwal Tarif Berlaku Mendatang (Opsional)", style = MaterialTheme.typography.labelLarge)
          OutlinedTextField(
            value = scheduledDate,
            onValueChange = { scheduledDate = it },
            label = { Text("Tanggal Mulai Berlaku Berikutnya (YYYY-MM-DD)") },
            placeholder = { Text("Kosongkan jika tidak dijadwalkan") },
            enabled = isSuperAdmin,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          if (scheduledDate.isNotBlank()) {
            OutlinedTextField(
              value = scheduledBiayaNolText,
              onValueChange = { scheduledBiayaNolText = it.filter { c -> c.isDigit() } },
              label = { Text("Biaya 0 m³ Terjadwal (Rp)") },
              enabled = isSuperAdmin,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              singleLine = true,
              modifier = Modifier.fillMaxWidth()
            )
            scheduledTiers.forEachIndexed { idx, tierState ->
              TierEditorCard(
                index = idx,
                state = tierState,
                enabled = isSuperAdmin,
                canDelete = isSuperAdmin && scheduledTiers.size > 1 && idx > 0,
                onChange = { scheduledTiers[idx] = it },
                onDelete = { scheduledTiers.removeAt(idx) }
              )
            }
          }

          if (isSuperAdmin) {
            Text(
              text = "Penting: Perubahan tarif tidak mengubah tagihan lama yang sudah diterbitkan.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = {
                  editableTiers.clear()
                  editableTiers.addAll(activeInitialTiers.map { EditableTierState.fromTier(it) })
                  biayaNolM3Text = appSettings.biayaTambahanNolM3.toString()
                  tanggalMulai = appSettings.tanggalMulaiBerlakuTarif.ifBlank { "2026-01-01" }
                  scheduledDate = appSettings.tanggalBerikutnyaMulaiBerlaku
                  scheduledBiayaNolText = appSettings.biayaTambahanNolM3Berikutnya.toString()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
              ) {
                Text("Batalkan")
              }
              Button(
                onClick = { showConfirmDialog = true },
                enabled = validationError == null && scheduledError == null,
                modifier = Modifier.weight(1f).testTag("save_tariff_button"),
                colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary),
                shape = RoundedCornerShape(12.dp)
              ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Simpan Tarif")
              }
            }
          }
        }
      }
    }

    item {
      Text("Riwayat Perubahan Tarif (${appSettings.riwayatTarif.size})", style = MaterialTheme.typography.titleMedium)
    }
    items(appSettings.riwayatTarif) { line ->
      val parsed = TariffCalculator.parseTariffHistoryLine(line)
      Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
          if (parsed != null) {
            val summaryDesc = if (parsed.tiers.isNotEmpty()) {
              parsed.tiers.joinToString(" • ") { t ->
                "${TariffCalculator.formatTierRangeLabel(t)}: ${TariffCalculator.formatRupiah(t.tarifPerM3)}/m³ + ${TariffCalculator.formatRupiah(t.biayaTambahan)}"
              }
            } else {
              "${TariffCalculator.formatRupiah(parsed.tarifPerM3)}/m³ + ${TariffCalculator.formatRupiah(parsed.biayaTambahan)}"
            }
            Text(
              text = "Berlaku ${TariffCalculator.formatEffectiveDateLabel(parsed.periodeMulai)}: $summaryDesc",
              style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono)
            )
            Text(
              text = "Oleh: ${parsed.actorNama} (${parsed.tanggal})",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          } else {
            Text(line, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }
  }

  if (showConfirmDialog) {
    val tierSummary = currentDraftTiers.joinToString("\n") {
      "• ${TariffCalculator.formatTierRangeLabel(it)}: ${TariffCalculator.formatRupiah(it.tarifPerM3)}/m³ + Tambahan ${TariffCalculator.formatRupiah(it.biayaTambahan)}"
    }
    AlertDialog(
      onDismissRequest = { showConfirmDialog = false },
      title = { Text("Konfirmasi Perubahan Tarif") },
      text = {
        Text(
          "Simpan tarif bertingkat mulai $tanggalMulai?\n\n" +
            "• 0 m³: Tambahan ${TariffCalculator.formatRupiah(draftBiayaNol)}\n" +
            "$tierSummary\n\nTagihan bulan sebelumnya tetap menyimpan tarif lama."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onSaveTariffSettings(
              currentDraftTiers,
              draftBiayaNol,
              tanggalMulai.trim().ifBlank { TariffCalculator.currentIsoDate() },
              scheduledDraftTiers,
              scheduledBiayaNolText.toLongOrNull() ?: 0L,
              scheduledDate.trim()
            )
            showConfirmDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = LeafGreenSecondary)
        ) {
          Text("Ya, Simpan")
        }
      },
      dismissButton = { TextButton(onClick = { showConfirmDialog = false }) { Text("Batal") } }
    )
  }
}

@Composable
private fun TierEditorCard(
  index: Int,
  state: EditableTierState,
  enabled: Boolean,
  canDelete: Boolean,
  onChange: (EditableTierState) -> Unit,
  onDelete: () -> Unit
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    shape = RoundedCornerShape(12.dp),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = "Golongan #${index + 1}",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = WaterBluePrimary
        )
        if (canDelete) {
          IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Delete, contentDescription = "Hapus golongan", tint = MaterialTheme.colorScheme.error)
          }
        }
      }
      OutlinedTextField(
        value = state.namaGolongan,
        onValueChange = { onChange(state.copy(namaGolongan = it)) },
        label = { Text("Nama Golongan") },
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = state.minM3Text,
          onValueChange = { onChange(state.copy(minM3Text = it.filter { c -> c.isDigit() })) },
          label = { Text("Batas Min (m³)") },
          enabled = enabled,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
          value = if (state.isUnlimited) "∞" else state.maxM3Text,
          onValueChange = { onChange(state.copy(maxM3Text = it.filter { c -> c.isDigit() })) },
          label = { Text("Batas Max (m³)") },
          enabled = enabled && !state.isUnlimited,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text("Berlaku seterusnya (tanpa batas atas)", style = MaterialTheme.typography.bodySmall)
        Switch(
          checked = state.isUnlimited,
          onCheckedChange = { if (enabled) onChange(state.copy(isUnlimited = it)) },
          enabled = enabled
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = state.tarifPerM3Text,
          onValueChange = { onChange(state.copy(tarifPerM3Text = it.filter { c -> c.isDigit() })) },
          label = { Text("Tarif / m³ (Rp)") },
          enabled = enabled,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
          value = state.biayaTambahanText,
          onValueChange = { onChange(state.copy(biayaTambahanText = it.filter { c -> c.isDigit() })) },
          label = { Text("Biaya Tambahan (Rp)") },
          enabled = enabled,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
      }
    }
  }
}
