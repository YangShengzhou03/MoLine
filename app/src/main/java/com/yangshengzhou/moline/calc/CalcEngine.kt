package com.yangshengzhou.moline.calc

import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 纯 Kotlin 换算与工程计算（ADR-017），无 Android 依赖，可 JVM 单测。 */
object CalcEngine {

    enum class ConvertKind { LENGTH, AREA, ANGLE }

    // 每单位对应的基准单位数：长度→mm，面积→mm²，角度→度
    private val lengthFactors = linkedMapOf(
        "μm" to 0.001,
        "mm" to 1.0,
        "cm" to 10.0,
        "m" to 1000.0,
        "km" to 1_000_000.0,
        "in" to 25.4,
        "ft" to 304.8,
        "yd" to 914.4,
        "mi" to 1_609_344.0,
        "mil" to 0.0254,
    )
    private val areaFactors = linkedMapOf(
        "mm²" to 1.0,
        "cm²" to 100.0,
        "m²" to 1_000_000.0,
        "ha" to 10_000_000_000.0,
        "acre" to 4_046_856_422.4,
        "ft²" to 92_903.04,
        "in²" to 645.16,
        "mu" to 666_666_666_666.6667,
    )
    private val angleFactors = linkedMapOf(
        "deg" to 1.0,
        "rad" to 180.0 / PI,
        "grad" to 0.9,
        "mil" to 0.06,
    )

    fun units(kind: ConvertKind): List<String> = when (kind) {
        ConvertKind.LENGTH -> lengthFactors.keys.toList()
        ConvertKind.AREA -> areaFactors.keys.toList()
        ConvertKind.ANGLE -> angleFactors.keys.toList()
    }

    fun convert(value: Double, kind: ConvertKind, from: String, to: String): Double {
        val table = when (kind) {
            ConvertKind.LENGTH -> lengthFactors
            ConvertKind.AREA -> areaFactors
            ConvertKind.ANGLE -> angleFactors
        }
        val f = table[from] ?: return value
        val t = table[to] ?: return value
        return value * f / t
    }

    fun polarX(x: Double, y: Double, dist: Double, azimuthDeg: Double): Double =
        x + dist * sin(Math.toRadians(azimuthDeg))

    fun polarY(x: Double, y: Double, dist: Double, azimuthDeg: Double): Double =
        y + dist * cos(Math.toRadians(azimuthDeg))

    fun distance(x1: Double, y1: Double, x2: Double, y2: Double): Double {
        val dx = x2 - x1
        val dy = y2 - y1
        return sqrt(dx * dx + dy * dy)
    }

    fun azimuthDeg(x1: Double, y1: Double, x2: Double, y2: Double): Double {
        val deg = Math.toDegrees(kotlin.math.atan2(x2 - x1, y2 - y1))
        return (deg + 360.0) % 360.0
    }

    // ---- 比例尺换算（图纸 1:N）----

    /** 图上长度 → 实际长度（同单位）。 */
    fun scaleActual(mapLength: Double, ratio: Double): Double = mapLength * ratio

    /** 实际长度 → 图上长度（同单位）。 */
    fun scaleMap(actualLength: Double, ratio: Double): Double = actualLength / ratio

    /** 解析比例输入：支持 "500"、"1:500"、"1/500"，必须为正数。 */
    fun parseScaleRatio(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val m = Regex("^1\\s*[:/]\\s*([0-9]+(?:\\.[0-9]+)?)$").find(t)
        if (m != null) return m.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 }
        return t.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    // ---- 度分秒 ----

    data class Dms(val deg: Int, val min: Int, val sec: Double)

    fun dmsToDeg(d: Int, m: Int, s: Double): Double = dmsToDeg(d.toDouble(), m.toDouble(), s)

    /**
     * 度分秒 → 十进制度。符号由「度」决定（度为 0 时取分/秒中首个负值），
     * 分、秒按绝对值参与，避免 `-45°30′` 被算成 -44.5°。
     */
    fun dmsToDeg(d: Double, m: Double, s: Double): Double {
        val sign = when {
            d < 0.0 -> -1.0
            d > 0.0 -> 1.0
            m < 0.0 || s < 0.0 -> -1.0
            else -> 1.0
        }
        return sign * (abs(d) + abs(m) / 60.0 + abs(s) / 3600.0)
    }

    /** 十进制度 → 度分秒，秒按 59.9995 进位。 */
    fun degToDms(deg: Double): Dms {
        if (!deg.isFinite()) return Dms(0, 0, 0.0)
        val sign = if (deg < 0) -1 else 1
        var a = abs(deg)
        var d = a.toInt()
        a = (a - d) * 60.0
        var m = a.toInt()
        var s = (a - m) * 60.0
        if (s >= 59.9995) {
            s = 0.0
            m += 1
            if (m == 60) {
                m = 0
                d += 1
            }
        }
        return Dms(sign * d, m, s)
    }

    fun formatDms(deg: Double, decimals: Int): String {
        val d = degToDms(deg)
        val sec = String.format(Locale.US, "%.${decimals}f", d.sec)
        return "${d.deg}°${d.min}'${sec}\""
    }

    /** 解析 DMS 文本：支持 "45:30:20"、"45°30'20\""、"45 30 20"、"45.5°"、"-45:30"。 */
    fun parseDms(raw: String): Double? {
        var t = raw.trim()
        if (t.isEmpty()) return null
        t = t.replace("′", "'").replace("″", "\"")
        val negative = t.startsWith("-")
        t = t.removePrefix("-").removePrefix("+")
        val parts = t.split(":", "'", "\"", " ", "°").filter { it.isNotBlank() }
        val nums = parts.mapNotNull { it.toDoubleOrNull() }
        if (nums.size != parts.size || nums.isEmpty()) return null
        val deg = when (nums.size) {
            1 -> nums[0]
            2 -> nums[0] + nums[1] / 60.0
            3 -> nums[0] + nums[1] / 60.0 + nums[2] / 3600.0
            else -> return null
        }
        return if (negative) -deg else deg
    }

    // ---- 几何与结构小工具 ----

    /** 余弦定理：已知两边 a、b 及其夹角 C（度），求第三边 c。 */
    fun lawOfCosines(a: Double, b: Double, includedCDeg: Double): Double? {
        if (a <= 0.0 || b <= 0.0) return null
        val c2 = a * a + b * b - 2.0 * a * b * cos(Math.toRadians(includedCDeg))
        if (c2 < 0.0) return null
        return sqrt(c2)
    }

    /** 已知三边求角 A（对边 a，单位：度）。 */
    fun angleBySides(a: Double, b: Double, c: Double): Double? {
        if (a <= 0.0 || b <= 0.0 || c <= 0.0) return null
        val cosA = (b * b + c * c - a * a) / (2.0 * b * c)
        if (cosA < -1.0 || cosA > 1.0) return null
        return Math.toDegrees(acos(cosA))
    }

    /** 已知三边求面积（海伦公式）。 */
    fun triangleArea(a: Double, b: Double, c: Double): Double? {
        if (a <= 0.0 || b <= 0.0 || c <= 0.0) return null
        if (a + b <= c || a + c <= b || b + c <= a) return null
        val p = (a + b + c) / 2.0
        return sqrt(p * (p - a) * (p - b) * (p - c))
    }

    /** 已知两边及夹角求面积。 */
    fun triangleAreaSas(a: Double, b: Double, includedCDeg: Double): Double =
        0.5 * a * b * sin(Math.toRadians(includedCDeg))

    fun arcLength(radius: Double, angleDeg: Double): Double? =
        if (radius < 0.0) null else radius * Math.toRadians(angleDeg)

    fun sectorArea(radius: Double, angleDeg: Double): Double? =
        if (radius < 0.0) null else 0.5 * radius * radius * Math.toRadians(angleDeg)

    fun circleArea(radius: Double): Double = PI * radius * radius

    fun circleCircumference(radius: Double): Double = 2.0 * PI * radius

    // 钢材理论重量（密度 7.85 g/cm³ 的经验系数）
    /** 圆钢：直径 mm → kg/m。 */
    fun steelRoundKgPerM(diameterMm: Double): Double = 0.006165 * diameterMm * diameterMm

    /** 钢板：长×宽×厚（mm）→ 单张 kg。 */
    fun steelPlateKg(lengthMm: Double, widthMm: Double, thickMm: Double): Double =
        lengthMm * widthMm * thickMm * 7.85e-6

    /** 钢管：外径、壁厚（mm）→ kg/m。 */
    fun steelPipeKgPerM(outerMm: Double, wallMm: Double): Double =
        0.02466 * (outerMm - wallMm) * wallMm

    // ---- 科学表达式计算器 ----

    /** 计算中缀表达式；失败（语法错误、除零、定义域越界）返回 null。 */
    fun evalExpression(raw: String): Double? {
        val text = normalizeExpression(raw)
        if (text.isEmpty()) return null
        if (text.length > MAX_EXPR_LENGTH) return null
        return try {
            val parser = ExprParser(text)
            val value = parser.parseExpression()
            if (parser.isEnd()) value else null
        } catch (_: Throwable) {
            // 语法/定义域/数值异常统一降级为失败，绝不抛给调用方
            null
        }
    }

    private fun normalizeExpression(raw: String): String = raw
        .replace("×", "*")
        .replace("÷", "/")
        .replace("＋", "+")
        .replace("−", "-")
        .replace("–", "-")
        .replace("—", "-")
        .replace("（", "(")
        .replace("）", ")")
        .replace("，", ",")
        .replace("π", "pi")
        .replace("％", "%")
        .replace("！", "!")
        .replace(Regex("\\s+"), "")

    private class ExprException : RuntimeException()

    /** 表达式长度上限：防止超长输入放大解析成本。 */
    private const val MAX_EXPR_LENGTH = 4096

    /** 嵌套深度上限：防止深层括号/函数嵌套导致解析栈溢出。 */
    private const val MAX_EXPR_DEPTH = 200

    private class ExprParser(private val s: String) {
        private var i = 0
        private var depth = 0

        fun isEnd(): Boolean = i >= s.length

        fun parseExpression(): Double {
            if (depth >= MAX_EXPR_DEPTH) throw ExprException()
            depth++
            try {
                return parseExpressionInner()
            } finally {
                depth--
            }
        }

        private fun parseExpressionInner(): Double {
            var v = parseTerm()
            while (true) {
                when {
                    match("+") -> v += parseTerm()
                    match("-") -> v -= parseTerm()
                    else -> return v
                }
            }
        }

        private fun parseTerm(): Double {
            var v = parseUnary()
            while (true) {
                when {
                    match("*") -> v *= parseUnary()
                    match("/") -> {
                        val d = parseUnary()
                        if (d == 0.0) throw ExprException()
                        v /= d
                    }
                    isImplicitMulStart() -> v *= parseUnary()
                    else -> return v
                }
            }
        }

        /** 隐式乘法：2π、2(3+4)、(2)(3)、3sin(30)。 */
        private fun isImplicitMulStart(): Boolean {
            if (i >= s.length) return false
            val c = s[i]
            return c == '(' || c == '.' || c.isDigit() || c.isLetter()
        }

        private fun parseUnary(): Double {
            when {
                match("+") -> return parseUnary()
                match("-") -> return -parseUnary()
            }
            return parsePower()
        }

        private fun parsePower(): Double {
            val base = parsePostfix()
            if (match("^")) {
                val exp = parseUnary() // 右结合，支持 2^-3
                return base.pow(exp)
            }
            return base
        }

        private fun parsePostfix(): Double {
            var v = parsePrimary()
            while (true) {
                when {
                    match("%") -> v /= 100.0
                    match("!") -> v = factorial(v)
                    else -> return v
                }
            }
        }

        private fun parsePrimary(): Double {
            if (match("(")) {
                val v = parseExpression()
                if (!match(")")) throw ExprException()
                return v
            }
            if (i < s.length && (s[i].isDigit() || s[i] == '.')) return parseNumber()
            if (i < s.length && s[i].isLetter()) {
                val start = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                val name = s.substring(start, i)
                if (match("(")) {
                    val arg = parseExpression()
                    if (!match(")")) throw ExprException()
                    return applyFunction(name, arg)
                }
                return when (name) {
                    "pi" -> PI
                    "e" -> Math.E
                    else -> throw ExprException()
                }
            }
            throw ExprException()
        }

        /** 支持科学计数（1e3、2.5e-2）；"2e" 中的 e 视为常量。 */
        private fun parseNumber(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                val save = i
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                if (i < s.length && s[i].isDigit()) {
                    while (i < s.length && s[i].isDigit()) i++
                } else {
                    i = save
                }
            }
            return s.substring(start, i).toDoubleOrNull() ?: throw ExprException()
        }

        private fun applyFunction(name: String, arg: Double): Double = when (name) {
            "sin" -> sin(Math.toRadians(arg))
            "cos" -> cos(Math.toRadians(arg))
            "tan" -> {
                val v = kotlin.math.tan(Math.toRadians(arg))
                if (v.isInfinite() || v.isNaN()) throw ExprException() else v
            }
            "asin" -> {
                if (arg < -1.0 || arg > 1.0) throw ExprException()
                Math.toDegrees(kotlin.math.asin(arg))
            }
            "acos" -> {
                if (arg < -1.0 || arg > 1.0) throw ExprException()
                Math.toDegrees(kotlin.math.acos(arg))
            }
            "atan" -> Math.toDegrees(kotlin.math.atan(arg))
            "sqrt" -> {
                if (arg < 0.0) throw ExprException()
                sqrt(arg)
            }
            "cbrt" -> if (arg >= 0.0) Math.cbrt(arg) else -Math.cbrt(-arg)
            "ln" -> {
                if (arg <= 0.0) throw ExprException()
                kotlin.math.ln(arg)
            }
            "log" -> {
                if (arg <= 0.0) throw ExprException()
                kotlin.math.log10(arg)
            }
            "log2" -> {
                if (arg <= 0.0) throw ExprException()
                kotlin.math.log(arg, 2.0)
            }
            "abs" -> abs(arg)
            "exp" -> kotlin.math.exp(arg)
            "floor" -> kotlin.math.floor(arg)
            "ceil" -> kotlin.math.ceil(arg)
            "round" -> kotlin.math.round(arg)
            else -> throw ExprException()
        }

        private fun factorial(v: Double): Double {
            if (v < 0.0 || v > 170.0 || v != kotlin.math.floor(v)) throw ExprException()
            var r = 1.0
            for (k in 2..v.toInt()) r *= k
            return r
        }

        private fun match(token: String): Boolean {
            if (s.startsWith(token, i)) {
                i += token.length
                return true
            }
            return false
        }
    }
}
