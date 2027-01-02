package com.yangshengzhou.moline.modou

import android.graphics.Path

/**
 * 单笔画矢量字（Hershey romans，含定点数字宽的变体）。
 *
 * 这就是 ODA 渲染 `romans.shx / txt.shx` 的做法：字不是"位图化的轮廓填充"，
 * 而是一组折线。好处是无论缩到多小，每条笔画都只占一条 1px 的线——不会像
 * 6px 的 TrueType 那样糊成灰点；放大后也永远是干净的细线，而不是被位图放大。
 *
 * 数据：50 单位网格，基线在 y=9，字母高（cap）= 21，降部到 y=16。
 * 这里统一换算成"基线 y=0、y 向下为正"（即屏幕/Canvas 方向），
 * 每个字形的 x 从 0 起（左边界已扣除）。
 *
 * 数据来源：Hershey 字体由 Dr. A. V. Hershey 在美国国家标准局期间创作，
 * 属公有领域；此处的打包格式由 James Hurt（Cognition, Inc.）设计。
 */
object HersheyStroke {

    /** 字高（cap height）的单位数，用来把世界高度换算成缩放。 */
    const val CAP_UNITS = 21f

    /** 基线到降部底端的距离（g / p / y 之类），单位数。 */
    const val DESCENT_UNITS = 7f

    private const val BASE_Y = 9f

    /** 一个字形：前进宽度（单位）＋若干条折线（x, y 交替）。 */
    class Glyph(val advance: Float, val strokes: Array<FloatArray>)

    private val cache = HashMap<Char, Glyph>(128)
    private val empty = Glyph(0f, emptyArray())

    private val raw: Array<String> = arrayOf(
        "H\\", // 32 ' '
        "MWRFRT RRYQZR[SZRY", // 33 '!'
        "JZNFNM RVFVM", // 34 '"'
        "H]SBLb RYBRb RLOZO RKUYU", // 35 '#'
        "H\\PBP_ RTBT_ RYIWGTFPFMGKIKKLMMNOOUQWRXSYUYXWZT[P[MZKX", // 36 '$'
        "F^[FI[ RNFPHPJOLMMKMIKIIJGLFNFPGSHVHYG[F RWTUUTWTYV[X[ZZ[X[VYTWT", // 37 '%'
        "E_\\O\\N[MZMYNXPVUTXRZP[L[JZIYHWHUISJRQNRMSKSIRGPFNGMIMKNNPQUXWZY[", // 38 '&'
        "MWRHQGRFSGSIRKQL", // 39 '''
        "KYVBTDRGPKOPOTPYR]T`Vb", // 40 '('
        "KYNBPDRGTKUPUTTYR]P`Nb", // 41 ')'
        "JZRLRX RMOWU RWOMU", // 42 '*'
        "H\\RIR[ RIR[R", // 43 '+'
        "NVSWRXQWRVSWSYQ[", // 44 ','
        "H\\IR[R", // 45 '-'
        "H\\RVQWRXSWRV", // 46 '.'
        "G][BIb", // 47 '/'
        "H\\QFNGLJKOKRLWNZQ[S[VZXWYRYOXJVGSFQF", // 48 '0'
        "H\\NJPISFS[", // 49 '1'
        "H\\LKLJMHNGPFTFVGWHXJXLWNUQK[Y[", // 50 '2'
        "H\\MFXFRNUNWOXPYSYUXXVZS[P[MZLYKW", // 51 '3'
        "H\\UFKTZT RUFU[", // 52 '4'
        "H\\WFMFLOMNPMSMVNXPYSYUXXVZS[P[MZLYKW", // 53 '5'
        "H\\XIWGTFRFOGMJLOLTMXOZR[S[VZXXYUYTXQVOSNRNOOMQLT", // 54 '6'
        "H\\YFO[ RKFYF", // 55 '7'
        "H\\PFMGLILKMMONSOVPXRYTYWXYWZT[P[MZLYKWKTLRNPQOUNWMXKXIWGTFPF", // 56 '8'
        "H\\XMWPURRSQSNRLPKMKLLINGQFRFUGWIXMXRWWUZR[P[MZLX", // 57 '9'
        "NVROQPRQSPRO RRVQWRXSWRV", // 58 ':'
        "NVROQPRQSPRO RSWRXQWRVSWSYQ[", // 59 ';'
        "F^ZIJRZ[", // 60 '<'
        "E_IO[O RIU[U", // 61 '='
        "F^JIZRJ[", // 62 '>'
        "I[LKLJMHNGPFTFVGWHXJXLWNVORQRT RRYQZR[SZRY", // 63 '?'
        "E`WNVLTKQKOLNMMPMSNUPVSVUUVS RQKOMNPNSOUPV RWKVSVUXVZV\\T]Q]O\\L[J", // 64 '@'
        "I[RFJ[ RRFZ[ RMTWT", // 65 'A'
        "G\\KFK[ RKFTFWGXHYJYLXNWOTP RKPTPWQXRYTYWXYWZT[K[", // 66 'B'
        "H]ZKYIWGUFQFOGMILKKNKSLVMXOZQ[U[WZYXZV", // 67 'C'
        "G\\KFK[ RKFRFUGWIXKYNYSXVWXUZR[K[", // 68 'D'
        "H[LFL[ RLFYF RLPTP RL[Y[", // 69 'E'
        "HZLFL[ RLFYF RLPTP", // 70 'F'
        "H]ZKYIWGUFQFOGMILKKNKSLVMXOZQ[U[WZYXZVZS RUSZS", // 71 'G'
        "G]KFK[ RYFY[ RKPYP", // 72 'H'
        "NVRFR[", // 73 'I'
        "JZVFVVUYTZR[P[NZMYLVLT", // 74 'J'
        "G\\KFK[ RYFKT RPOY[", // 75 'K'
        "HYLFL[ RL[X[", // 76 'L'
        "F^JFJ[ RJFR[ RZFR[ RZFZ[", // 77 'M'
        "G]KFK[ RKFY[ RYFY[", // 78 'N'
        "G]PFNGLIKKJNJSKVLXNZP[T[VZXXYVZSZNYKXIVGTFPF", // 79 'O'
        "G\\KFK[ RKFTFWGXHYJYMXOWPTQKQ", // 80 'P'
        "G]PFNGLIKKJNJSKVLXNZP[T[VZXXYVZSZNYKXIVGTFPF RSWY]", // 81 'Q'
        "G\\KFK[ RKFTFWGXHYJYLXNWOTPKP RRPY[", // 82 'R'
        "H\\YIWGTFPFMGKIKKLMMNOOUQWRXSYUYXWZT[P[MZKX", // 83 'S'
        "JZRFR[ RKFYF", // 84 'T'
        "G]KFKULXNZQ[S[VZXXYUYF", // 85 'U'
        "I[JFR[ RZFR[", // 86 'V'
        "F^HFM[ RRFM[ RRFW[ R\\FW[", // 87 'W'
        "H\\KFY[ RYFK[", // 88 'X'
        "I[JFRPR[ RZFRP", // 89 'Y'
        "H\\YFK[ RKFYF RK[Y[", // 90 'Z'
        "KYOBOb RPBPb ROBVB RObVb", // 91 '['
        "KYKFY^", // 92 '\\'
        "KYTBTb RUBUb RNBUB RNbUb", // 93 ']'
        "JZRDJR RRDZR", // 94 '^'
        "I[Ib[b", // 95 '_'
        "NVSKQMQORPSORNQO", // 96 '`'
        "I\\XMX[ RXPVNTMQMONMPLSLUMXOZQ[T[VZXX", // 97 'a'
        "H[LFL[ RLPNNPMSMUNWPXSXUWXUZS[P[NZLX", // 98 'b'
        "I[XPVNTMQMONMPLSLUMXOZQ[T[VZXX", // 99 'c'
        "I\\XFX[ RXPVNTMQMONMPLSLUMXOZQ[T[VZXX", // 100 'd'
        "I[LSXSXQWOVNTMQMONMPLSLUMXOZQ[T[VZXX", // 101 'e'
        "MYWFUFSGRJR[ ROMVM", // 102 'f'
        "I\\XMX]W`VaTbQbOa RXPVNTMQMONMPLSLUMXOZQ[T[VZXX", // 103 'g'
        "I\\MFM[ RMQPNRMUMWNXQX[", // 104 'h'
        "NVQFRGSFREQF RRMR[", // 105 'i'
        "MWRFSGTFSERF RSMS^RaPbNb", // 106 'j'
        "IZMFM[ RWMMW RQSX[", // 107 'k'
        "NVRFR[", // 108 'l'
        "CaGMG[ RGQJNLMOMQNRQR[ RRQUNWMZM\\N]Q][", // 109 'm'
        "I\\MMM[ RMQPNRMUMWNXQX[", // 110 'n'
        "I\\QMONMPLSLUMXOZQ[T[VZXXYUYSXPVNTMQM", // 111 'o'
        "H[LMLb RLPNNPMSMUNWPXSXUWXUZS[P[NZLX", // 112 'p'
        "I\\XMXb RXPVNTMQMONMPLSLUMXOZQ[T[VZXX", // 113 'q'
        "KXOMO[ ROSPPRNTMWM", // 114 'r'
        "J[XPWNTMQMNNMPNRPSUTWUXWXXWZT[Q[NZMX", // 115 's'
        "MYRFRWSZU[W[ ROMVM", // 116 't'
        "I\\MMMWNZP[S[UZXW RXMX[", // 117 'u'
        "JZLMR[ RXMR[", // 118 'v'
        "G]JMN[ RRMN[ RRMV[ RZMV[", // 119 'w'
        "J[MMX[ RXMM[", // 120 'x'
        "JZLMR[ RXMR[P_NaLbKb", // 121 'y'
        "J[XMM[ RMMXM RM[X[", // 122 'z'
        "KYTBRCQDPFPHQJRKSMSOQQ RRCQEQGRISJTLTNSPORSTTVTXSZR[Q]Q_Ra RQSSU", // 123 '{'
        "NVRBRb", // 124 '|'
        "KYPBRCSDTFTHSJRKQMQOSQ RRCSESGRIQJPLPNQPURQTPVPXQZR[S]S_Ra RSSQU", // 125 '}'
        "F^IUISJPLONOPPTSVTXTZSQ RISJQLPNPPQTTVUXUZT[Q[O", // 126 '~'
    )

    /** 是否整段都落在可渲染范围内（ASCII 32..126，换行跳过）。 */
    fun supports(text: CharSequence): Boolean {
        if (text.isEmpty()) return false
        for (c in text) {
            if (c == '\n') continue
            if (c.code < 32 || c.code > 126) return false
        }
        return true
    }

    fun glyph(c: Char): Glyph {
        cache[c]?.let { return it }
        val i = c.code - 32
        if (i < 0 || i >= raw.size) {
            cache[c] = empty
            return empty
        }
        val g = decode(raw[i])
        cache[c] = g
        return g
    }

    /** 一行文字的宽度（单位数，不含字距微调）。 */
    fun width(text: CharSequence): Float {
        var w = 0f
        for (c in text) {
            if (c == '\n') continue
            w += glyph(c).advance
        }
        return w
    }

    /**
     * 把一行文字追加成折线路径：x 从 0 起，基线在 y=0，字形向上（y 为负，与 Canvas 一致）。
     */
    fun appendLine(path: Path, text: CharSequence) {
        var pen = 0f
        for (c in text) {
            if (c == '\n') continue
            val g = glyph(c)
            for (s in g.strokes) {
                var i = 0
                while (i + 1 < s.size) {
                    val x = s[i] + pen
                    val y = s[i + 1] - BASE_Y
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    i += 2
                }
            }
            pen += g.advance
        }
    }

    private fun decode(s: String): Glyph {
        if (s.length < 4) return empty
        val lm = (s[0].code - 82).toFloat()
        val rm = (s[1].code - 82).toFloat()
        val strokes = ArrayList<FloatArray>(4)
        var buf = ArrayList<Float>(16)
        var i = 2
        while (i + 1 < s.length) {
            val c0 = s[i]
            val c1 = s[i + 1]
            i += 2
            if (c0 == ' ' && c1 == 'R') {
                if (buf.size >= 4) strokes.add(buf.toFloatArray())
                buf = ArrayList(16)
                continue
            }
            buf.add((c0.code - 82) - lm)
            buf.add((c1.code - 82).toFloat())
        }
        if (buf.size >= 4) strokes.add(buf.toFloatArray())
        return Glyph((rm - lm).coerceAtLeast(1f), strokes.toTypedArray())
    }
}
