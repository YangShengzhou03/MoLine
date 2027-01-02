package com.yangshengzhou.moline.core

import android.graphics.Color

/**
 * 标准 ACI 调色板（公开版）：1-9 基准色，10-249 按 24 色相 × 明度/饱和度档位，250-255 灰阶。
 *
 * 两套：白底画布用 [WHITE]，深色画布用 [DARK]（低亮度色向白色提亮，保证深色底可读）。
 * RenderPipeline 内部另有一份私有实现（历史原因），后续可收敛到本对象。
 */
object AciPalette {

    private const val DARK_LUM_THRESHOLD = 0.30f
    private const val DARK_LIFT = 0.65f

    /** 每档的 (比例, 加成)，与 AutoCAD 色轮逐档对齐；必须在 [WHITE] 之前初始化。 */
    private val RAMP_STEP = arrayOf(
        floatArrayOf(1f, 0f),
        floatArrayOf(1f / 2f, 255f / 2f),
        floatArrayOf(165f / 255f, 0f),
        floatArrayOf(165f / 510f, 82.5f),
        floatArrayOf(1f / 2f, 0f),
        floatArrayOf(1f / 4f, 63.75f),
        floatArrayOf(0.298f, 0f),
        floatArrayOf(0.149f, 38.25f),
        floatArrayOf(0.149f, 0f),
        floatArrayOf(0.0745f, 19.1f),
    )

    val WHITE: IntArray = buildWhite()

    val DARK: IntArray = IntArray(256) { i ->
        if (i in 1..255) brightenForDark(WHITE[i]) else 0
    }

    /** ACI 索引色 → 0xAARRGGBB（越界按 7 号白处理）。 */
    fun of(aci: Int, whiteCanvas: Boolean): Int {
        val idx = aci.coerceIn(0, 255)
        return if (whiteCanvas) WHITE[idx] else DARK[idx]
    }

    /**
     * 显示色：ACI 0（BYBLOCK）/7/255（白）统一替换为当前墨线色 [ink]，
     * 其余按白底/深色底取对应调色板。
     */
    fun display(aci: Int, whiteCanvas: Boolean, ink: Int): Int {
        if (aci == 0 || aci == 7 || aci == 255) return ink
        return of(aci, whiteCanvas)
    }

    private fun buildWhite(): IntArray {
        val p = IntArray(256)
        // 九个基色 + 六档灰阶：与 AutoCAD / 中望 / 浩辰一致的精确值
        p[1] = 0xFFFF0000.toInt()
        p[2] = 0xFFFFFF00.toInt()
        p[3] = 0xFF00FF00.toInt()
        p[4] = 0xFF00FFFF.toInt()
        p[5] = 0xFF0000FF.toInt()
        p[6] = 0xFFFF00FF.toInt()
        p[7] = 0xFFFFFFFF.toInt()
        p[8] = 0xFF808080.toInt()
        p[9] = 0xFFC0C0C0.toInt()
        // 10..249：24 个 15° 色相 × 10 级明度/饱和档。档位不是「色相→白→黑」的均匀插值，
        // 而是每档保持色相自身通道并按加成抬升暗部（红 3 档是 165,82,82 而不是更淡的红）。
        // 中间量按 63/127/191 截断，取整到 64/128/192 会把整张图的填充提亮一档
        // （canteen 的屋顶会由深绿变成荧光绿）。
        for (aci in 10..249) {
            val i = aci - 10
            p[aci] = rampAci((i / 10) * 15, i % 10)
        }
        p[250] = 0xFF333333.toInt()
        p[251] = 0xFF5B5B5B.toInt()
        p[252] = 0xFF848484.toInt()
        p[253] = 0xFFADADAD.toInt()
        p[254] = 0xFFD6D6D6.toInt()
        p[255] = 0xFFFFFFFF.toInt()
        return p
    }

    private fun rampAci(hueDeg: Int, shade: Int): Int {
        val h = hueDeg / 60f
        val x = Math.floor((255 * (1 - Math.abs((h % 2) - 1))).toDouble()).toInt()
        val base = when {
            h < 1 -> intArrayOf(255, x, 0)
            h < 2 -> intArrayOf(x, 255, 0)
            h < 3 -> intArrayOf(0, 255, x)
            h < 4 -> intArrayOf(0, x, 255)
            h < 5 -> intArrayOf(x, 0, 255)
            else -> intArrayOf(255, 0, x)
        }
        val step = RAMP_STEP[shade.coerceIn(0, RAMP_STEP.size - 1)]
        fun ch(v: Int): Int = Math.floor((v * step[0] + step[1]).toDouble()).toInt().coerceIn(0, 255)
        return android.graphics.Color.rgb(ch(base[0]), ch(base[1]), ch(base[2]))
    }

    private fun brightenForDark(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val lum = relativeLuminance(r, g, b)
        if (lum >= DARK_LUM_THRESHOLD) return color
        val mix = ((DARK_LUM_THRESHOLD - lum) / DARK_LUM_THRESHOLD) * DARK_LIFT
        return Color.rgb(
            (r + (255 - r) * mix).toInt().coerceIn(0, 255),
            (g + (255 - g) * mix).toInt().coerceIn(0, 255),
            (b + (255 - b) * mix).toInt().coerceIn(0, 255),
        ) or 0xFF000000.toInt()
    }

    private fun relativeLuminance(r: Int, g: Int, b: Int): Float {
        fun channel(v: Int): Float {
            val c = v / 255f
            return if (c <= 0.03928f) c / 12.92f else Math.pow(((c + 0.055) / 1.055).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * channel(r) + 0.7152f * channel(g) + 0.0722f * channel(b)
    }
}
