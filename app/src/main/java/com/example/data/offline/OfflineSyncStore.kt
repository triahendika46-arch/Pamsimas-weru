package com.example.data.offline

import android.content.Context
import com.example.data.model.SyncQueueItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class OfflineSyncStore(context: Context) {

  private val ledgerFile = File(context.applicationContext.filesDir, "pamsimas_offline_sync.json")
  private val lock = Any()

  private val _items = MutableStateFlow<List<SyncQueueItem>>(loadFromDisk())
  val items: StateFlow<List<SyncQueueItem>> = _items.asStateFlow()

  fun buildUniqueTxId(prefix: String): String {
    return "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
  }

  fun enqueueOrUpdate(item: SyncQueueItem) {
    synchronized(lock) {
      val current = _items.value.toMutableList()
      val existingIdx = current.indexOfFirst { it.txId == item.txId }
      if (existingIdx >= 0) {
        current[existingIdx] = item
      } else {
        current.add(0, item)
      }
      val bounded = current.take(200)
      _items.value = bounded
      saveToDisk(bounded)
    }
  }

  fun markSynced(txId: String) {
    synchronized(lock) {
      val updated = _items.value.map {
        if (it.txId == txId) it.copy(status = "synced", conflictNote = "") else it
      }
      _items.value = updated
      saveToDisk(updated)
    }
  }

  fun markAllPendingSynced() {
    synchronized(lock) {
      val updated = _items.value.map {
        if (it.status == "pending") it.copy(status = "synced") else it
      }
      _items.value = updated
      saveToDisk(updated)
    }
  }

  fun markConflict(txId: String, remoteSummary: String, note: String) {
    synchronized(lock) {
      val updated = _items.value.map {
        if (it.txId == txId) {
          it.copy(status = "conflict", remoteSummary = remoteSummary, conflictNote = note)
        } else {
          it
        }
      }
      _items.value = updated
      saveToDisk(updated)
    }
  }

  fun remove(txId: String) {
    synchronized(lock) {
      val updated = _items.value.filterNot { it.txId == txId }
      _items.value = updated
      saveToDisk(updated)
    }
  }

  fun clearSynced() {
    synchronized(lock) {
      val updated = _items.value.filterNot { it.status == "synced" }
      _items.value = updated
      saveToDisk(updated)
    }
  }

  private fun loadFromDisk(): List<SyncQueueItem> {
    return try {
      if (!ledgerFile.exists()) return emptyList()
      val text = ledgerFile.readText()
      if (text.isBlank()) return emptyList()
      val arr = JSONArray(text)
      val out = mutableListOf<SyncQueueItem>()
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        out.add(
          SyncQueueItem(
            id = obj.optString("txId"),
            txId = obj.optString("txId"),
            actorUid = obj.optString("actorUid"),
            jenisOperasi = obj.optString("jenisOperasi"),
            targetCollection = obj.optString("targetCollection"),
            targetId = obj.optString("targetId"),
            summary = obj.optString("summary"),
            expectedRemoteUpdatedAtMillis = obj.optLong("expectedRemoteUpdatedAtMillis", 0L),
            payloadJson = obj.optString("payloadJson"),
            status = obj.optString("status", "pending"),
            conflictNote = obj.optString("conflictNote"),
            remoteSummary = obj.optString("remoteSummary"),
            createdAtMillis = obj.optLong("createdAtMillis", 0L)
          )
        )
      }
      out
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun saveToDisk(list: List<SyncQueueItem>) {
    try {
      val arr = JSONArray()
      list.forEach { item ->
        arr.put(
          JSONObject().apply {
            put("txId", item.txId)
            put("actorUid", item.actorUid)
            put("jenisOperasi", item.jenisOperasi)
            put("targetCollection", item.targetCollection)
            put("targetId", item.targetId)
            put("summary", item.summary)
            put("expectedRemoteUpdatedAtMillis", item.expectedRemoteUpdatedAtMillis)
            put("payloadJson", item.payloadJson)
            put("status", item.status)
            put("conflictNote", item.conflictNote)
            put("remoteSummary", item.remoteSummary)
            put("createdAtMillis", item.createdAtMillis)
          }
        )
      }
      ledgerFile.writeText(arr.toString())
    } catch (_: Exception) {
      // Best-effort local persistence
    }
  }
}
