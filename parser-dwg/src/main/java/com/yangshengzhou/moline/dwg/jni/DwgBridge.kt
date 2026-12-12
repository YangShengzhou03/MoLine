package com.yangshengzhou.moline.dwg.jni

/**
 * JNI 桥：LibreDWG 解码 DWG 并输出 UTF-8 DXF，交由 DxfParser 统一建模。
 */
object DwgBridge {
    init {
        System.loadLibrary("leafcad_dwg")
    }

    /** 0 = 成功；非 0 = 失败（错误位，含 DWG_ERR_CRITICAL）。 */
    external fun nativeConvert(dwgPath: String, outDxfPath: String): Int

    external fun nativeClose()
}
