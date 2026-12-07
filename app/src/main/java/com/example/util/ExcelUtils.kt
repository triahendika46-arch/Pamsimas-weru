package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.Customer
import com.example.data.model.CustomerImportRow
import org.w3c.dom.Element
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class ParsedImportPreview(
  val sheetName: String,
  val rows: List<CustomerImportRow>,
  val validCount: Int,
  val duplicateCount: Int,
  val errorCount: Int
)

object ExcelUtils {

  fun parseCustomerImportStream(
    inputStream: InputStream,
    fileName: String,
    existingCustomers: List<Customer>
  ): ParsedImportPreview {
    val bytes = inputStream.use { it.readBytes() }
    val trimmedTextStart = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart()
    val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
    val isJson = !isZip && (fileName.endsWith(".json", ignoreCase = true) || trimmedTextStart.startsWith("{") || trimmedTextStart.startsWith("["))
    val isCsv = !isZip && !isJson && (fileName.endsWith(".csv", ignoreCase = true) || fileName.endsWith(".txt", ignoreCase = true))

    if (isJson) {
      return parseCustomerJsonBytes(bytes, existingCustomers)
    }

    val (sheetName, rawTable) = when {
      isZip -> readXlsxCustomerSheet(bytes)
      isCsv -> "CSV" to readCsvTable(bytes)
      else -> throw IllegalArgumentException(
        "Format file tidak didukung. Gunakan file Excel (.xlsx), CSV (.csv), atau JSON (.json)."
      )
    }

    if (rawTable.isEmpty()) {
      throw IllegalArgumentException("File kosong atau tidak berisi baris data.")
    }

    val existingMeterNumbers = existingCustomers
      .map { normalizeNoPelanggan(it.noMeter) }
      .filter { it.isNotBlank() }
      .toSet()

    // Find header row in first 10 rows
    var headerIdx = -1
    var colNoPelanggan = -1
    var colNama = -1
    var colAlamat = -1
    var colNoHp = -1
    var colGolongan = -1

    for (i in 0 until minOf(10, rawTable.size)) {
      val row = rawTable[i].map { it.trim().lowercase() }
      val idxNoPel = row.indexOfFirst {
        it == "no pelanggan" || it == "no. pelanggan" || it == "nomor pelanggan" ||
          it == "no_pelanggan" || it == "no meter" || it == "no. meter" || it == "kode"
      }
      val idxNama = row.indexOfFirst {
        it == "nama" || it == "nama pelanggan" || it == "nama lengkap"
      }
      val idxAlamat = row.indexOfFirst {
        it == "alamat" || it == "alamat / blok" || it == "blok" || it == "wilayah"
      }
      if (idxNoPel >= 0 && idxNama >= 0) {
        headerIdx = i
        colNoPelanggan = idxNoPel
        colNama = idxNama
        colAlamat = idxAlamat
        colNoHp = row.indexOfFirst { it.contains("hp") || it.contains("wa") || it.contains("telp") }
        colGolongan = row.indexOfFirst { it.contains("golongan") }
        break
      }
    }

    // Fallback standard columns: No (0), No Pelanggan (1), Nama (2), Alamat (3)
    val startRow = if (headerIdx >= 0) headerIdx + 1 else 0
    if (headerIdx < 0) {
      val firstRowSize = rawTable.firstOrNull()?.size ?: 0
      if (firstRowSize >= 4) {
        colNoPelanggan = 1
        colNama = 2
        colAlamat = 3
      } else if (firstRowSize >= 2) {
        colNoPelanggan = 0
        colNama = 1
        colAlamat = if (firstRowSize >= 3) 2 else -1
      } else {
        throw IllegalArgumentException(
          "Kolom tidak dikenali. Pastikan tersedia kolom: No, No Pelanggan, Nama, Alamat."
        )
      }
    }

    val seenInFile = HashSet<String>()
    val resultRows = mutableListOf<CustomerImportRow>()

    for (r in startRow until rawTable.size) {
      val row = rawTable[r]
      if (row.all { it.isBlank() }) continue

      val rawNoPel = row.getOrElse(colNoPelanggan) { "" }.trim()
      val rawNama = row.getOrElse(colNama) { "" }.trim()
      val rawAlamat = if (colAlamat >= 0) row.getOrElse(colAlamat) { "" }.trim() else "Dusun Weru"
      val normalizedNoPel = normalizeNoPelanggan(rawNoPel)

      // Skip accidental secondary header
      if (normalizedNoPel.equals("NO PELANGGAN", ignoreCase = true) ||
        rawNama.equals("NAMA", ignoreCase = true)
      ) {
        continue
      }

      val (status, msg) = when {
        normalizedNoPel.length < 2 -> "ERROR" to "No Pelanggan wajib minimal 2 karakter"
        rawNama.length < 2 -> "ERROR" to "Nama pelanggan wajib minimal 2 karakter"
        normalizedNoPel in existingMeterNumbers -> "SUDAH_ADA" to "No Pelanggan $normalizedNoPel sudah terdaftar"
        !seenInFile.add(normalizedNoPel) -> "DUPLIKAT_FILE" to "Duplikat No Pelanggan $normalizedNoPel di file Excel"
        else -> "OK" to ""
      }

      resultRows.add(
        CustomerImportRow(
          rowNumber = r + 1,
          noPelanggan = normalizedNoPel.ifBlank { rawNoPel },
          nama = rawNama,
          alamat = rawAlamat.ifBlank { "Dusun Weru" },
          statusValidasi = status,
          pesanError = msg
        )
      )
    }

    if (resultRows.isEmpty()) {
      throw IllegalArgumentException("Tidak ada baris pelanggan ditemukan pada sheet '$sheetName'.")
    }

    return ParsedImportPreview(
      sheetName = sheetName,
      rows = resultRows,
      validCount = resultRows.count { it.statusValidasi == "OK" },
      duplicateCount = resultRows.count { it.statusValidasi == "DUPLIKAT_FILE" || it.statusValidasi == "SUDAH_ADA" },
      errorCount = resultRows.count { it.statusValidasi == "ERROR" }
    )
  }

  fun parseBundled170Customers(
    context: Context,
    existingCustomers: List<Customer>
  ): ParsedImportPreview {
    context.assets.open("pamsimas_weru_170_customers.json").use { stream ->
      return parseCustomerJsonBytes(stream.readBytes(), existingCustomers)
    }
  }

  fun parseCustomerJsonBytes(
    bytes: ByteArray,
    existingCustomers: List<Customer>
  ): ParsedImportPreview {
    val rawText = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
    val parsedTop = SimpleJsonParser(rawText).parseValue()
    val customerMaps: List<Map<String, Any?>>
    val sheetTitle: String
    when (parsedTop) {
      is List<*> -> {
        customerMaps = parsedTop.filterIsInstance<Map<String, Any?>>()
        sheetTitle = "JSON Pelanggan"
      }
      is Map<*, *> -> {
        val rawArr = parsedTop["customers"] as? List<*>
          ?: throw IllegalArgumentException("JSON tidak memiliki array 'customers'.")
        customerMaps = rawArr.filterIsInstance<Map<String, Any?>>()
        sheetTitle = (parsedTop["sheet"] as? String)?.ifBlank { null } ?: "Data Pelanggan"
      }
      else -> throw IllegalArgumentException("Format JSON pelanggan tidak valid.")
    }

    val existingMeterNumbers = existingCustomers
      .map { normalizeNoPelanggan(it.noMeter) }
      .filter { it.isNotBlank() }
      .toSet()

    val seenInFile = HashSet<String>()
    val resultRows = mutableListOf<CustomerImportRow>()

    customerMaps.forEachIndexed { i, obj ->
      val rawNoPel = ((obj["customerNumber"] as? String).orEmpty())
        .ifBlank { (obj["noPelanggan"] as? String).orEmpty() }
        .ifBlank { (obj["noMeter"] as? String).orEmpty() }
        .trim()
      val rawNama = ((obj["name"] as? String).orEmpty())
        .ifBlank { (obj["nama"] as? String).orEmpty() }
        .trim()
      val rawAlamat = ((obj["address"] as? String).orEmpty())
        .ifBlank { (obj["alamat"] as? String).orEmpty() }
        .trim()
        .ifBlank { "Dusun Weru" }
      val normalizedNoPel = normalizeNoPelanggan(rawNoPel)

      val (status, msg) = when {
        normalizedNoPel.length < 2 -> "ERROR" to "No Pelanggan wajib minimal 2 karakter"
        rawNama.length < 2 -> "ERROR" to "Nama pelanggan wajib minimal 2 karakter"
        normalizedNoPel in existingMeterNumbers -> "SUDAH_ADA" to "No Pelanggan $normalizedNoPel sudah terdaftar"
        !seenInFile.add(normalizedNoPel) -> "DUPLIKAT_FILE" to "Duplikat No Pelanggan $normalizedNoPel di JSON"
        else -> "OK" to ""
      }

      resultRows.add(
        CustomerImportRow(
          rowNumber = i + 1,
          noPelanggan = normalizedNoPel.ifBlank { rawNoPel },
          nama = rawNama,
          alamat = rawAlamat,
          statusValidasi = status,
          pesanError = msg
        )
      )
    }

    if (resultRows.isEmpty()) {
      throw IllegalArgumentException("Tidak ada data pelanggan di dalam file JSON.")
    }

    return ParsedImportPreview(
      sheetName = sheetTitle,
      rows = resultRows,
      validCount = resultRows.count { it.statusValidasi == "OK" },
      duplicateCount = resultRows.count { it.statusValidasi == "DUPLIKAT_FILE" || it.statusValidasi == "SUDAH_ADA" },
      errorCount = resultRows.count { it.statusValidasi == "ERROR" }
    )
  }

  private class SimpleJsonParser(private val src: String) {
    private var pos = 0

    fun parseValue(): Any? {
      skipWs()
      if (pos >= src.length) throw IllegalArgumentException("JSON tidak lengkap")
      return when (val c = src[pos]) {
        '{' -> parseObject()
        '[' -> parseArray()
        '"' -> parseString()
        't' -> { expect("true"); true }
        'f' -> { expect("false"); false }
        'n' -> { expect("null"); null }
        '-', in '0'..'9' -> parseNumber()
        else -> throw IllegalArgumentException("Karakter JSON tidak valid: $c pada posisi $pos")
      }
    }

    private fun parseObject(): Map<String, Any?> {
      pos++ // '{'
      val map = LinkedHashMap<String, Any?>()
      skipWs()
      if (pos < src.length && src[pos] == '}') {
        pos++
        return map
      }
      while (pos < src.length) {
        skipWs()
        val key = parseString()
        skipWs()
        if (pos >= src.length || src[pos] != ':') throw IllegalArgumentException("Diharapkan ':' pada JSON")
        pos++
        val value = parseValue()
        map[key] = value
        skipWs()
        if (pos < src.length && src[pos] == ',') {
          pos++
        } else if (pos < src.length && src[pos] == '}') {
          pos++
          return map
        } else {
          throw IllegalArgumentException("Diharapkan ',' atau '}' pada JSON")
        }
      }
      return map
    }

    private fun parseArray(): List<Any?> {
      pos++ // '['
      val list = ArrayList<Any?>()
      skipWs()
      if (pos < src.length && src[pos] == ']') {
        pos++
        return list
      }
      while (pos < src.length) {
        list.add(parseValue())
        skipWs()
        if (pos < src.length && src[pos] == ',') {
          pos++
        } else if (pos < src.length && src[pos] == ']') {
          pos++
          return list
        } else {
          throw IllegalArgumentException("Diharapkan ',' atau ']' pada JSON")
        }
      }
      return list
    }

    private fun parseString(): String {
      if (src[pos] != '"') throw IllegalArgumentException("Diharapkan '\"' pada JSON")
      pos++
      val sb = StringBuilder()
      while (pos < src.length) {
        val ch = src[pos++]
        when (ch) {
          '"' -> return sb.toString()
          '\\' -> {
            if (pos >= src.length) break
            when (val esc = src[pos++]) {
              '"' -> sb.append('"')
              '\\' -> sb.append('\\')
              '/' -> sb.append('/')
              'b' -> sb.append('\b')
              'f' -> sb.append('\u000C')
              'n' -> sb.append('\n')
              'r' -> sb.append('\r')
              't' -> sb.append('\t')
              'u' -> {
                if (pos + 4 <= src.length) {
                  val hex = src.substring(pos, pos + 4)
                  sb.append(hex.toInt(16).toChar())
                  pos += 4
                }
              }
              else -> sb.append(esc)
            }
          }
          else -> sb.append(ch)
        }
      }
      throw IllegalArgumentException("String JSON tidak ditutup")
    }

    private fun parseNumber(): Number {
      val start = pos
      while (pos < src.length && src[pos] in "-+0123456789.eE") pos++
      val raw = src.substring(start, pos)
      return raw.toLongOrNull() ?: raw.toDouble()
    }

    private fun expect(lit: String) {
      if (!src.startsWith(lit, pos)) throw IllegalArgumentException("Token JSON tidak valid")
      pos += lit.length
    }

    private fun skipWs() {
      while (pos < src.length && src[pos].isWhitespace()) pos++
    }
  }

  fun extractRtRwFromAddress(address: String): String {
    val match = Regex("RT\\s*/?\\s*RW\\s*(\\d{1,2})\\s*/\\s*(\\d{1,2})", RegexOption.IGNORE_CASE).find(address)
    if (match != null) {
      val rt = match.groupValues[1].padStart(2, '0')
      val rw = match.groupValues[2].padStart(2, '0')
      return "RT $rt / RW $rw"
    }
    return "Weru"
  }

  private fun normalizeNoPelanggan(raw: String): String {
    val trimmed = raw.trim().uppercase()
    // Strip trailing .0 if Excel stored numeric IDs as float string
    return if (trimmed.endsWith(".0") && trimmed.dropLast(2).all { it.isDigit() }) {
      trimmed.dropLast(2)
    } else {
      trimmed
    }
  }

  private fun readCsvTable(bytes: ByteArray): List<List<String>> {
    val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    val lines = text.lines().filter { it.isNotBlank() }
    if (lines.isEmpty()) return emptyList()
    val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
    return lines.map { parseCsvLine(it, delimiter) }
  }

  private fun parseCsvLine(line: String, delimiter: Char): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
      val ch = line[i]
      when {
        ch == '"' -> {
          if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
            current.append('"')
            i++
          } else {
            inQuotes = !inQuotes
          }
        }
        ch == delimiter && !inQuotes -> {
          result.add(current.toString().trim())
          current.clear()
        }
        else -> current.append(ch)
      }
      i++
    }
    result.add(current.toString().trim())
    return result
  }

  private fun readXlsxCustomerSheet(zipBytes: ByteArray): Pair<String, List<List<String>>> {
    val entries = HashMap<String, ByteArray>()
    ZipInputStream(BufferedInputStream(ByteArrayInputStream(zipBytes))).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          entries[entry.name] = zis.readBytes()
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
    val rels = entries["xl/_rels/workbook.xml.rels"]?.let { parseWorkbookRels(it) } ?: emptyMap()
    val sheets = entries["xl/workbook.xml"]?.let { parseWorkbookSheets(it) } ?: emptyList()

    val targetSheet = sheets.firstOrNull {
      it.first.trim().equals("Data Pelanggan", ignoreCase = true)
    } ?: sheets.firstOrNull()

    val sheetName = targetSheet?.first ?: "Sheet1"
    val sheetPath = if (targetSheet != null) {
      val relTarget = rels[targetSheet.second].orEmpty().trimStart('/')
      when {
        relTarget.startsWith("xl/") -> relTarget
        relTarget.isNotBlank() -> "xl/$relTarget"
        else -> "xl/worksheets/sheet1.xml"
      }
    } else {
      "xl/worksheets/sheet1.xml"
    }

    val sheetBytes = entries[sheetPath]
      ?: entries.entries.firstOrNull { it.key.startsWith("xl/worksheets/sheet") && it.key.endsWith(".xml") }?.value
      ?: throw IllegalArgumentException("Worksheet Excel tidak ditemukan dalam file .xlsx.")

    val rows = parseWorksheetXml(sheetBytes, sharedStrings)
    return sheetName to rows
  }

  private fun parseXmlRoot(xmlBytes: ByteArray): Element {
    val factory = DocumentBuilderFactory.newInstance().apply {
      isNamespaceAware = false
    }
    return factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes)).documentElement
  }

  private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
    val result = mutableListOf<String>()
    val root = parseXmlRoot(xmlBytes)
    val siNodes = root.getElementsByTagName("si")
    for (i in 0 until siNodes.length) {
      val siEl = siNodes.item(i) as? Element ?: continue
      val tNodes = siEl.getElementsByTagName("t")
      val sb = StringBuilder()
      for (j in 0 until tNodes.length) {
        sb.append(tNodes.item(j).textContent.orEmpty())
      }
      result.add(sb.toString())
    }
    return result
  }

  private fun parseWorkbookRels(xmlBytes: ByteArray): Map<String, String> {
    val map = HashMap<String, String>()
    val root = parseXmlRoot(xmlBytes)
    val relNodes = root.getElementsByTagName("Relationship")
    for (i in 0 until relNodes.length) {
      val el = relNodes.item(i) as? Element ?: continue
      val id = el.getAttribute("Id")
      val target = el.getAttribute("Target")
      if (id.isNotBlank() && target.isNotBlank()) {
        map[id] = target
      }
    }
    return map
  }

  private fun parseWorkbookSheets(xmlBytes: ByteArray): List<Pair<String, String>> {
    val list = mutableListOf<Pair<String, String>>()
    val root = parseXmlRoot(xmlBytes)
    val sheetNodes = root.getElementsByTagName("sheet")
    for (i in 0 until sheetNodes.length) {
      val el = sheetNodes.item(i) as? Element ?: continue
      val name = el.getAttribute("name").ifBlank { "Sheet1" }
      val rId = el.getAttribute("r:id").ifBlank { el.getAttribute("id") }
      list.add(name to rId)
    }
    return list
  }

  private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val root = parseXmlRoot(xmlBytes)
    val rowNodes = root.getElementsByTagName("row")
    for (r in 0 until rowNodes.length) {
      val rowEl = rowNodes.item(r) as? Element ?: continue
      val cellMap = HashMap<Int, String>()
      var maxCol = -1
      val cellNodes = rowEl.getElementsByTagName("c")
      for (c in 0 until cellNodes.length) {
        val cellEl = cellNodes.item(c) as? Element ?: continue
        val ref = cellEl.getAttribute("r")
        val colIdx = if (ref.isNotBlank()) columnIndexFromRef(ref) else (maxCol + 1)
        val cellType = cellEl.getAttribute("t")
        val raw = when {
          cellType == "inlineStr" -> {
            val tNodes = cellEl.getElementsByTagName("t")
            buildString {
              for (k in 0 until tNodes.length) append(tNodes.item(k).textContent.orEmpty())
            }
          }
          else -> {
            val vNodes = cellEl.getElementsByTagName("v")
            if (vNodes.length > 0) vNodes.item(0).textContent.orEmpty() else ""
          }
        }
        val resolved = when (cellType) {
          "s" -> raw.toIntOrNull()?.let { idx -> sharedStrings.getOrNull(idx) } ?: raw
          "b" -> if (raw == "1") "TRUE" else "FALSE"
          else -> raw
        }
        cellMap[colIdx] = resolved.trim()
        if (colIdx > maxCol) maxCol = colIdx
      }
      if (maxCol >= 0) {
        rows.add(MutableList(maxCol + 1) { col -> cellMap[col] ?: "" })
      }
    }
    return rows
  }

  private fun columnIndexFromRef(ref: String): Int {
    var col = 0
    for (ch in ref) {
      if (ch in 'A'..'Z') {
        col = col * 26 + (ch - 'A' + 1)
      } else if (ch in 'a'..'z') {
        col = col * 26 + (ch - 'a' + 1)
      } else {
        break
      }
    }
    return (col - 1).coerceAtLeast(0)
  }

  // --- EXPORT XLSX ---

  fun exportCustomersToXlsxFile(
    context: Context,
    customers: List<Customer>,
    fileName: String = "Data_Pelanggan_PAMSIMAS_Weru_Maju.xlsx"
  ): File {
    val headers = listOf("No", "No Pelanggan", "Nama", "Alamat", "RT/RW", "Golongan", "No HP", "Email", "Meter Terakhir", "Status")
    val rows = customers.mapIndexed { index, cust ->
      listOf(
        (index + 1).toString(),
        cust.noMeter,
        cust.nama,
        cust.alamat,
        cust.rtRw,
        cust.golongan,
        cust.noHp,
        cust.emailPelanggan,
        cust.meterTerakhir.toString(),
        if (cust.aktif) "Aktif" else "Nonaktif"
      )
    }
    return writeXlsxToCacheFile(
      context = context,
      fileName = fileName,
      sheetName = "Data Pelanggan",
      headers = headers,
      rows = rows
    )
  }

  fun writeXlsxToCacheFile(
    context: Context,
    fileName: String,
    sheetName: String,
    headers: List<String>,
    rows: List<List<String>>
  ): File {
    val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
    val outFile = File(exportsDir, safeName)
    FileOutputStream(outFile).use { fos ->
      writeXlsxToStream(fos, sheetName, headers, rows)
    }
    return outFile
  }

  fun writeXlsxToStream(
    outputStream: OutputStream,
    sheetName: String,
    headers: List<String>,
    rows: List<List<String>>
  ) {
    val safeSheetName = sheetName.replace(Regex("[\\\\/?*\\[\\]:]"), " ").trim().take(31).ifBlank { "Sheet1" }

    ZipOutputStream(outputStream).use { zos ->
      fun putXml(path: String, content: String) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
      }

      putXml(
        "[Content_Types].xml",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""
      )

      putXml(
        "_rels/.rels",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
      )

      putXml(
        "xl/_rels/workbook.xml.rels",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
      )

      putXml(
        "xl/workbook.xml",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${escapeXml(safeSheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
      )

      putXml(
        "xl/styles.xml",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0457C1"/><bgColor indexed="64"/></patternFill></fill>
  </fills>
  <borders count="1">
    <border><left/><right/><top/><bottom/><diagonal/></border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""
      )

      val sheetXml = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        append("""<row r="1">""")
        headers.forEachIndexed { colIdx, text ->
          val ref = "${colLetters(colIdx)}1"
          append("""<c r="$ref" t="inlineStr" s="1"><is><t>${escapeXml(text)}</t></is></c>""")
        }
        append("</row>")
        rows.forEachIndexed { rowIdx, row ->
          val excelRow = rowIdx + 2
          append("""<row r="$excelRow">""")
          row.forEachIndexed { colIdx, value ->
            val ref = "${colLetters(colIdx)}$excelRow"
            val trimmed = value.trim()
            val asLong = trimmed.toLongOrNull()
            if (asLong != null && !(trimmed.length > 1 && trimmed.startsWith("0"))) {
              append("""<c r="$ref"><v>$asLong</v></c>""")
            } else {
              append("""<c r="$ref" t="inlineStr"><is><t>${escapeXml(value)}</t></is></c>""")
            }
          }
          append("</row>")
        }
        append("</sheetData></worksheet>")
      }
      putXml("xl/worksheets/sheet1.xml", sheetXml)
    }
  }

  fun copyFileToUri(context: Context, sourceFile: File, destUri: Uri) {
    context.contentResolver.openOutputStream(destUri)?.use { out ->
      sourceFile.inputStream().use { inp -> inp.copyTo(out) }
    } ?: throw IllegalStateException("Gagal menulis file ke tujuan yang dipilih.")
  }

  fun getShareableUri(context: Context, file: File): Uri {
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
  }

  fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
    val uri = getShareableUri(context, file)
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = mimeType
      putExtra(Intent.EXTRA_STREAM, uri)
      putExtra(Intent.EXTRA_SUBJECT, chooserTitle)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
  }

  private fun colLetters(index: Int): String {
    var n = index + 1
    val sb = StringBuilder()
    while (n > 0) {
      val rem = (n - 1) % 26
      sb.append(('A' + rem))
      n = (n - 1) / 26
    }
    return sb.reverse().toString()
  }

  private fun escapeXml(raw: String): String = buildString(raw.length) {
    for (ch in raw) {
      when (ch) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&apos;")
        else -> if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
      }
    }
  }
}
