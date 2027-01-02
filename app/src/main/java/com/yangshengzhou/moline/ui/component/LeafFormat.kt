package com.yangshengzhou.moline.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.yangshengzhou.moline.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 文件行的相对时间：「今天 22:00」「昨天 21:59」「12月28日 10:15」。 */
@Composable
fun formatRecordMoment(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val clock = remember(millis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
    }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return stringResource(R.string.time_today, clock)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val isYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    if (isYesterday) return stringResource(R.string.time_yesterday, clock)
    val pattern = stringResource(R.string.time_month_day)
    return remember(pattern, millis) {
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }
}

/** 文件行的元信息：`2.50MB · 打开于 今天 22:00`（体积缺失时只留时间）。 */
@Composable
fun formatRecordMeta(lastOpened: Long, sizeBytes: Long): String {
    val moment = formatRecordMoment(lastOpened)
    val tail = stringResource(R.string.home_new_added, moment)
    if (sizeBytes <= 0L) return tail
    return "${formatBytesCompact(sizeBytes)} · $tail"
}

/** 字节数格式化：B / KB / MB。 */
@Composable
fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 20 -> stringResource(R.string.settings_size_mb, bytes / 1048576f)
    bytes >= 1L shl 10 -> stringResource(R.string.settings_size_kb, bytes / 1024)
    else -> stringResource(R.string.settings_size_b, bytes)
}

/** 列表用紧凑体积：2.50MB / 1.0KB。 */
fun formatBytesCompact(bytes: Long): String {
    val mb = bytes / 1048576f
    val kb = bytes / 1024f
    return when {
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.2fMB", mb)
        bytes >= 1L shl 10 -> String.format(Locale.US, "%.1fKB", kb)
        else -> "${bytes}B"
    }
}
