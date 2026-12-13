package com.yangshengzhou.moline.data

import android.content.Context
import com.yangshengzhou.moline.engine.Annotation
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 审图批注持久化：每份图纸一份 JSON（filesDir/annotations），世界坐标随图纸存储。 */
class AnnotationRepository(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "annotations")

    fun load(uri: String): List<Annotation> = runCatching {
        val file = fileOf(uri)
        if (!file.exists()) return emptyList()
        val array = JSONArray(file.readText())
        (0 until array.length()).mapNotNull { i ->
            val obj = array.getJSONObject(i)
            val pts = obj.optJSONArray("points") ?: return@mapNotNull null
            val points = FloatArray(pts.length()) { pts.getDouble(it).toFloat() }
            if (points.size < 2) return@mapNotNull null
            Annotation(
                type = obj.optInt("type", Annotation.TYPE_INK),
                points = points,
                text = obj.optString("text", ""),
                height = obj.optDouble("height", 0.0).toFloat(),
            )
        }
    }.getOrDefault(emptyList())

    fun save(uri: String, items: List<Annotation>) {
        runCatching {
            dir.mkdirs()
            val array = JSONArray()
            for (a in items) {
                val obj = JSONObject()
                obj.put("type", a.type)
                val pts = JSONArray()
                for (v in a.points) pts.put(v.toDouble())
                obj.put("points", pts)
                if (a.text.isNotEmpty()) obj.put("text", a.text)
                if (a.height != 0f) obj.put("height", a.height.toDouble())
                array.put(obj)
            }
            // 先写临时文件再改名，避免并发读取时拿到半截 JSON 静默丢批注
            val target = fileOf(uri)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(target)) {
                tmp.delete()
                target.writeText(array.toString())
            }
        }
    }

    private fun fileOf(uri: String): File {
        val name = Integer.toHexString(uri.hashCode()) + ".json"
        return File(dir, name)
    }
}
