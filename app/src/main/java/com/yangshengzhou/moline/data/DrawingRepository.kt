package com.yangshengzhou.moline.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 最近打开记录 + 收藏的本地仓库。 */
class DrawingRepository(context: Context) {

    private val appContext = context.applicationContext

    private val prefs = appContext
        .getSharedPreferences("leafcad_records", Context.MODE_PRIVATE)

    /** 全部记录，按最近打开时间倒序（"最近"页签的语义就是最近打开优先）。 */
    fun all(): List<DrawingRecord> = (readRaw() ?: emptyList()).sortedByDescending { it.lastOpened }

    /**
     * 下拉刷新：重读记录表，并按磁盘现状校正文件体积（图纸可能在 App 外被改过）。
     * 查不到体积（权限失效等）时保留原值，返回按最近打开时间倒序的最新列表。
     */
    fun refresh(): List<DrawingRecord> {
        val list = readRaw() ?: return emptyList()
        var changed = false
        val measured = list.map { record ->
            val size = sizeOf(record.uri)
            if (size > 0L && size != record.sizeBytes) {
                changed = true
                record.copy(sizeBytes = size)
            } else {
                record
            }
        }
        if (changed) write(measured)
        return measured.sortedByDescending { it.lastOpened }
    }

    fun touch(uri: String, name: String) {
        // 记录数据损坏时拒绝写入，避免把整表清空（静默保留原数据）
        val list = readRaw()?.toMutableList() ?: return
        val index = list.indexOfFirst { it.uri == uri }
        val record = if (index >= 0) {
            list[index].copy(lastOpened = System.currentTimeMillis())
        } else {
            DrawingRecord(
                uri = uri,
                name = name,
                lastOpened = System.currentTimeMillis(),
                sizeBytes = sizeOf(uri),
            )
        }
        if (index >= 0) list[index] = record else list.add(record)
        write(list)
    }

    /** 文件体积：列表里要显示「2.50MB」，只在首次记录时查一次。 */
    private fun sizeOf(uri: String): Long = runCatching {
        val parsed = Uri.parse(uri)
        when (parsed.scheme) {
            "content" -> appContext.contentResolver
                .query(parsed, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
                ?: 0L

            "file" -> parsed.path?.let { File(it).length() } ?: 0L
            else -> 0L
        }
    }.getOrDefault(0L)

    /** 追加内置示例记录：已存在的 uri 保持原样，不覆盖用户的打开时间与收藏状态。 */
    fun merge(incoming: List<DrawingRecord>) {
        if (incoming.isEmpty()) return
        val list = readRaw()?.toMutableList() ?: return
        val known = list.mapTo(mutableSetOf()) { it.uri }
        list += incoming.filterNot { it.uri in known }
        write(list)
    }

    fun setFavorite(uri: String, favorite: Boolean) {
        val list = readRaw()?.toMutableList() ?: return
        val index = list.indexOfFirst { it.uri == uri }
        if (index >= 0) {
            list[index] = list[index].copy(favorite = favorite)
            write(list)
        }
    }

    /** 从记录中移除一条（不影响本地文件本身）。 */
    fun remove(uri: String) {
        readRaw()?.let { write(it.filterNot { r -> r.uri == uri }) }
    }

    fun clearHistory() {
        readRaw()?.let { write(it.filter { r -> r.favorite }) }
    }

    /** 读取记录；JSON 损坏返回 null（与“无记录”空列表区分，防止误清空）。 */
    private fun readRaw(): List<DrawingRecord>? {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                    val saved = obj.optLong("size", 0L)
                    DrawingRecord(
                        uri = obj.getString("uri"),
                        name = obj.optString("name", obj.getString("uri")),
                        lastOpened = obj.optLong("lastOpened", 0L),
                        favorite = obj.optBoolean("favorite", false),
                        // 老版本记录没存体积，这里补一次，保证列表始终能显示「2.50MB · …」
                        sizeBytes = if (saved > 0L) saved else sizeOf(obj.getString("uri")),
                    )
            }
        }.getOrNull()
            // 历史/损坏数据可能含重复 uri；渲染层以 uri 为 Compose key，重复会崩溃。
            ?.distinctBy { it.uri }
    }

    private fun write(list: List<DrawingRecord>) {
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("uri", item.uri)
            obj.put("name", item.name)
            obj.put("lastOpened", item.lastOpened)
            obj.put("favorite", item.favorite)
            obj.put("size", item.sizeBytes)
            array.put(obj)
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "records"
    }
}
