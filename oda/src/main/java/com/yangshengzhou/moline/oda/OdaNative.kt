package com.yangshengzhou.moline.oda

/**
 * 内核调用的原生外壳（liboda_safe.so）。
 *
 * 内核把失败写成 C++ 异常抛出（授权校验不过即 `throw OdError`），直接从 Kotlin 调
 * [com.modouengine.cadview.ModouDwgJni.init] 会让异常穿透到 `std::terminate`，整个进程 abort。
 * 这里在 native 层接住，成功返回 "active"，失败返回 null，由 [OdaKernel] 降级成「打开失败」。
 */
internal object OdaNative {

    init {
        System.loadLibrary("oda_safe")
    }

    /** 初始化内核，成功返回 "active"，失败返回 null。 */
    external fun initSafe(dataDir: String): String?
}
