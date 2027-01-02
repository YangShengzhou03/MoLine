package com.yangshengzhou.moline.data

import android.content.Context
import android.net.Uri
import com.yangshengzhou.moline.R
import java.io.File

/**
 * 内置默认示例图：首次启动复制到私有目录并写进记录表，
 * 只播种一次（`seeded` 标记），用户自行删除后不会再回来。
 */
object SampleDrawings {

    private class Sample(val asset: String, val nameRes: Int, val favorite: Boolean)

    private val samples = listOf(
        Sample("samples/sample_default.dwg", R.string.sample_drawing_default, true),
    )

    fun seed(context: Context, repo: DrawingRepository): List<DrawingRecord> {
        val prefs = context.getSharedPreferences("leafcad_samples", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_SEEDED, false)) {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val now = System.currentTimeMillis()
            val records = samples.mapIndexedNotNull { index, sample ->
                val out = File(dir, sample.asset.substringAfterLast('/'))
                // 复制失败就跳过这一条，不让整个首页卡在一次 IO 上
                if (out.length() == 0L && runCatching {
                        context.assets.open(sample.asset).use { input ->
                            out.outputStream().use { input.copyTo(it) }
                        }
                    }.isFailure
                ) {
                    return@mapIndexedNotNull null
                }
                DrawingRecord(
                    uri = Uri.fromFile(out).toString(),
                    name = context.getString(sample.nameRes),
                    // 依次往前推一分钟，保证列表里按清单顺序排列
                    lastOpened = now - index * 60_000L,
                    favorite = sample.favorite,
                    sizeBytes = out.length(),
                )
            }
            repo.merge(records)
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
        }
        return repo.all()
    }

    /**
     * 首次安装后的自动打开：返回默认示例图的文件 Uri；只触发一次，之后不再自动打开。
     */
    fun takeFirstLaunchDefault(context: Context): String? {
        val prefs = context.getSharedPreferences("leafcad_samples", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_AUTO_OPENED, false)) return null
        val file = File(context.filesDir, DIR).resolve(DEFAULT_SAMPLE_FILE)
        if (!file.isFile) return null
        prefs.edit().putBoolean(KEY_AUTO_OPENED, true).apply()
        return Uri.fromFile(file).toString()
    }

    private const val DIR = "samples"
    private const val KEY_SEEDED = "seeded"
    private const val KEY_AUTO_OPENED = "auto_opened_default"
    private const val DEFAULT_SAMPLE_FILE = "sample_default.dwg"
}
