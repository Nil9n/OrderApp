package com.example.orderapp.its_ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun formatRelativeTime(thenMillis: Long, nowMillis: Long): String {
    val minutes = (nowMillis - thenMillis) / 60_000
    if (minutes < 1) return "только что"
    if (minutes < 60) return "$minutes мин назад"

    fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    val then = Calendar.getInstance().apply { timeInMillis = thenMillis }
    val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
    if (sameDay(then, now)) return "${minutes / 60} ч назад"

    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (sameDay(then, yesterday)) return "вчера"

    return SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(thenMillis))
}
