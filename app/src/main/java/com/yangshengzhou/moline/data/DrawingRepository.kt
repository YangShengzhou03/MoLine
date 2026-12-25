package com.yangshengzhou.moline.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 最近打开记录 + 收藏的本地仓库。 */
class DrawingRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("leafcad_records", Context.MODE_PRIVATE)

    /** 全部记录，按最近打开时间倒序（"最近"页签的语义就是最近打开优先）。 */
    fun all(): List<DrawingRecord> = (readRaw() ?: emptyList()).sortedByDescending { it.lastOpened }

    fun touch(uri: String, name: String) {
        // 记录数据损坏时拒绝写入，避免把整表清空（静默保留原数据）
        val list = readRaw()?.toMutableList() ?: return
        val index = list.indexOfFirst { it.uri == uri }
        val record = if (index >= 0) {
            list[index].copy(lastOpened = System.currentTimeMillis())
        } else {
            DrawingRecord(uri = uri, name = name, lastOpened = System.currentTimeMillis())
        }
        if (index >= 0) list[index] = record else list.add(record)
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
                DrawingRecord(
                    uri = obj.getString("uri"),
                    name = obj.optString("name", obj.getString("uri")),
                    lastOpened = obj.optLong("lastOpened", 0L),
                    favorite = obj.optBoolean("favorite", false),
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
            array.put(obj)
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "records"
    }
}
