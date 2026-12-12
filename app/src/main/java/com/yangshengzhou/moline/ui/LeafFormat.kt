package com.yangshengzhou.moline.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 统一的记录时间格式化（yyyy-MM-dd HH:mm）。 */
private val recordTimeFormat = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
}

fun formatRecordTime(millis: Long): String =
    recordTimeFormat.get()!!.format(Date(millis))
