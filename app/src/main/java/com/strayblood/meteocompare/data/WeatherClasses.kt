package com.strayblood.meteocompare.data

import com.google.gson.annotations.SerializedName

data class WeatherSource(
    val id: String,
    val nameRes: Int,
    val sub: String,
    val modelParam: String,
    val isFrench: Boolean
)

data class ModelResult(
    val source: WeatherSource,
    val temp: Int?,
    val rain: Int?
)

data class GeocodingResponse(
    @SerializedName("results") val results: List<CityResult>?
)

data class CityResult(
    @SerializedName("name") val name: String,
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double
)

data class WeatherResponse(
    @SerializedName("utc_offset_seconds") val utcOffsetSeconds: Int,
    @SerializedName("hourly") val hourly: HourlyData,
    @SerializedName("daily") val daily: DailyData?
)

data class HourlyData(
    @SerializedName("temperature_2m") val temperature_2m: List<Double?>?,
    @SerializedName("weathercode") val weathercode: List<Int?>?,
    @SerializedName("precipitation_probability") val precipitation_probability: List<Int?>?,
    @SerializedName("windspeed_10m") val windspeed_10m: List<Double?>?,
    @SerializedName("relative_humidity_2m") val relative_humidity_2m: List<Int?>?,
    @SerializedName("windgusts_10m") val windgusts_10m: List<Double?>?
)

data class DailyData(
    @SerializedName("time") val time: List<String>?,
    @SerializedName("temperature_2m_max") val temperature_2m_max: List<Double?>?,
    @SerializedName("temperature_2m_min") val temperature_2m_min: List<Double?>?,
    @SerializedName("weathercode") val weathercode: List<Int?>?
)