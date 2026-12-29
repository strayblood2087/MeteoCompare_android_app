package com.strayblood.meteocompare.data

import com.strayblood.meteocompare.viewmodel.cityHour
import kotlin.math.roundToInt

enum class AlertKind { WIND, THUNDER, RAIN, SNOW, ICE }

data class WeatherAlert(
    val kind: AlertKind,
    val level: Int,
    val gustKmh: Int?,
    val dayIndex: Int,
    val hour: Int
)

fun computeAlerts(data: WeatherResponse?, windowHours: Int = 48): List<WeatherAlert> {
    if (data == null) return emptyList()
    val start = cityHour(data.utcOffsetSeconds)
    val gusts = data.hourly.windgusts_10m.orEmpty()
    val codes = data.hourly.weathercode.orEmpty()
    val end = minOf(start + windowHours, maxOf(gusts.size, codes.size))
    val alerts = mutableListOf<WeatherAlert>()

    fun alertAt(kind: AlertKind, level: Int, index: Int, gust: Int? = null) =
        WeatherAlert(kind, level, gust, index / 24, index % 24)

    var maxGust = 0.0
    var maxIndex = -1
    for (i in start until minOf(end, gusts.size)) {
        val g = gusts[i] ?: continue
        if (g > maxGust) { maxGust = g; maxIndex = i }
    }
    val windLevel = when {
        maxGust >= 100 -> 3
        maxGust >= 80 -> 2
        maxGust >= 60 -> 1
        else -> 0
    }
    if (windLevel > 0) alerts += alertAt(AlertKind.WIND, windLevel, maxIndex, maxGust.roundToInt())

    val rules = listOf(
        AlertKind.THUNDER to mapOf(95 to 1, 96 to 2, 99 to 2),
        AlertKind.RAIN to mapOf(65 to 1, 82 to 1),
        AlertKind.SNOW to mapOf(75 to 1, 86 to 1),
        AlertKind.ICE to mapOf(56 to 1, 57 to 1, 66 to 2, 67 to 2)
    )
    for ((kind, levels) in rules) {
        var firstIndex = -1
        var level = 0
        for (i in start until minOf(end, codes.size)) {
            val l = levels[codes[i] ?: continue] ?: continue
            if (firstIndex == -1) firstIndex = i
            if (l > level) level = l
        }
        if (firstIndex != -1) alerts += alertAt(kind, level, firstIndex)
    }
    return alerts.sortedWith(compareByDescending<WeatherAlert> { it.level }.thenBy { it.dayIndex * 24 + it.hour }).take(3)
}
