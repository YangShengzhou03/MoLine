package com.yangshengzhou.moline.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.yangshengzhou.moline.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 统一的记录时间格式化（yyyy-MM-dd HH:mm）。 */
private val recordTimeFormat = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
}

fun formatRecordTime(millis: Long): String =
    recordTimeFormat.get()!!.format(Date(millis))

/** 字节数格式化：B / KB / MB。 */
@Composable
fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 20 -> stringResource(R.string.settings_size_mb, bytes / 1048576f)
    bytes >= 1L shl 10 -> stringResource(R.string.settings_size_kb, bytes / 1024)
    else -> stringResource(R.string.settings_size_b, bytes)
}
