package com.yangshengzhou.moline.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 最近打开记录 + 收藏的本地仓库。 */
class DrawingRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("leafcad_records", Context.MODE_PRIVATE)

    fun all(): List<DrawingRecord> = read()

    fun touch(uri: String, name: String) {
        val list = read().toMutableList()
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
        val list = read().toMutableList()
        val index = list.indexOfFirst { it.uri == uri }
        if (index >= 0) {
            list[index] = list[index].copy(favorite = favorite)
            write(list)
        }
    }

    /** 从记录中移除一条（不影响本地文件本身）。 */
    fun remove(uri: String) {
        write(read().filterNot { it.uri == uri })
    }

    fun clearHistory() {
        write(read().filter { it.favorite })
    }

    private fun read(): List<DrawingRecord> = runCatching {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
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
    }.getOrDefault(emptyList())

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
