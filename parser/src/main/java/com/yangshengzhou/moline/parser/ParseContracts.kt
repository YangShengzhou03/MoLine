package com.yangshengzhou.moline.parser

/** 主进程与 :parser 进程之间的 Messenger 协议常量。 */
object ParseContracts {
    const val MSG_PARSE = 1
    const val MSG_RESULT = 2

    const val EXTRA_SOURCE = "source"
    const val EXTRA_OK = "ok"
    const val EXTRA_PATH = "path"
    const val EXTRA_ERROR = "error"

    /** 回传解析元信息：图纸格式（DWG/DXF）与总解析耗时，用于"文件信息"展示。 */
    const val EXTRA_FORMAT = "format"
    const val EXTRA_DURATION_MS = "duration_ms"

    /** 结果文件是否为小进程内的持久缓存：是则主进程读完后不得删除。 */
    const val EXTRA_KEEP = "keep"

    /** 解析超时：超时按"无法打开"降级（ADR-005）。大型 DWG 解析耗时可达数十秒，放宽到 2 分钟。 */
    const val TIMEOUT_MS = 120_000L

    /** 整份读入内存的格式（PLT / NC / PTS / 二进制 DXF）单文件上限：
     *  字节与转码文本各占一份，超限直接拒绝并说明原因，避免解析进程被大文件拖垮。 */
    const val MAX_IN_MEMORY_BYTES = 48L * 1024 * 1024
}
