package com.strayblood.meteocompare.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import com.strayblood.meteocompare.R
import com.strayblood.meteocompare.appLanguage
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.strayblood.meteocompare.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.roundToInt

// Heure actuelle (0-23) dans le fuseau de la ville consultée
fun cityHour(utcOffsetSeconds: Int): Int =
    (((System.currentTimeMillis() / 1000 + utcOffsetSeconds) / 3600) % 24).toInt()

class WeatherViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE)

    val sources = listOf(
        WeatherSource("icon", R.string.src_icon, "ICON-EU", "dwd_icon", false),
        WeatherSource("gfs", R.string.src_gfs, "GFS-Global", "gfs_seamless", false),
        WeatherSource("arome", R.string.src_meteofrance, "AROME-HD", "meteofrance_arome_france", true),
        WeatherSource("arpege", R.string.src_meteofrance, "ARPEGE", "meteofrance_arpege_world", true),
        WeatherSource("ecmwf", R.string.src_ecmwf, "ECMWF-IFS", "ecmwf_ifs", true),
        WeatherSource("gem", R.string.src_gem, "GEM-Global", "gem_seamless", false)
    )

    private val _currentCityName = MutableStateFlow("")
    val currentCityName = _currentCityName.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<Int?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    private var searchJob: Job? = null
    private var currentPlace: CityResult? = null

    // Nombre de jours de prévisions (3 ou 7), 3 par défaut
    private val _forecastDays = MutableStateFlow(prefs.getInt("forecast_days", 3))
    val forecastDays = _forecastDays.asStateFlow()

    fun setForecastDays(days: Int) {
        if (days == _forecastDays.value) return
        _forecastDays.value = days
        prefs.edit().putInt("forecast_days", days).apply()
        // Recharge la ville affichée avec la nouvelle durée
        currentPlace?.let { place -> startSearch { place } }
    }

    val results = mutableStateMapOf<String, ModelResult>()
    val hourlyDetails = mutableStateMapOf<String, WeatherResponse>()

    val favorites = mutableStateListOf<String>()
    val favoritePreviews = mutableStateMapOf<String, Int>()
    val favoriteIcons = mutableStateMapOf<String, Int>()
    val favoriteExtras = mutableStateMapOf<String, Pair<Double?, Int?>>()

    init {
        val savedFavs = prefs.getStringSet("fav_cities", emptySet())
        favorites.addAll(savedFavs.orEmpty().sorted())

        val defaultSourceId = prefs.getString("default_source_id", sources.firstOrNull()?.id ?: "") ?: ""
        refreshFavorites(defaultSourceId)
    }

    fun refreshFavorites(defaultSourceId: String) {
        val source = sources.firstOrNull { it.id == defaultSourceId } ?: sources.firstOrNull()
        val modelParam = source?.modelParam ?: "best_match"

        favorites.forEach { fetchWeatherForFavorite(it, modelParam) }
    }

    fun toggleFavorite(city: String) {
        val upperCity = city.uppercase()
        val defaultSourceId = prefs.getString("default_source_id", sources.firstOrNull()?.id ?: "") ?: ""
        val source = sources.firstOrNull { it.id == defaultSourceId } ?: sources.firstOrNull()
        val modelParam = source?.modelParam ?: "best_match"

        if (favorites.contains(upperCity)) {
            favorites.remove(upperCity)
            favoritePreviews.remove(upperCity)
            favoriteIcons.remove(upperCity)
            favoriteExtras.remove(upperCity)
            prefs.edit().remove("coords_$upperCity").apply()
        } else {
            favorites.add(upperCity)
            currentPlace?.takeIf { it.name.uppercase() == upperCity }?.let { saveCoords(upperCity, it) }
            fetchWeatherForFavorite(upperCity, modelParam)
        }
        prefs.edit().putStringSet("fav_cities", favorites.toSet()).apply()
    }

    private fun fetchWeatherForFavorite(cityName: String, modelParam: String) {
        viewModelScope.launch {
            try {
                val first = savedPlace(cityName)
                    ?: geocode(cityName)?.also { saveCoords(cityName.uppercase(), it) }
                    ?: return@launch

                val res = RetrofitClient.api.getStandardWeather(first.latitude, first.longitude, modelParam, forecastDays = 1)
                val upper = cityName.uppercase()

                val currentHour = cityHour(res.utcOffsetSeconds)
                val temp = res.hourly.temperature_2m?.getOrNull(currentHour)?.roundToInt()
                val icon = res.hourly.weathercode?.getOrNull(currentHour)
                val wind = res.hourly.windspeed_10m?.getOrNull(currentHour)
                val humidity = res.hourly.relative_humidity_2m?.getOrNull(currentHour)

                // Une valeur absente est retirée de la table : l'écran affiche "--"
                if (temp != null) favoritePreviews[upper] = temp else favoritePreviews.remove(upper)
                if (icon != null) favoriteIcons[upper] = icon else favoriteIcons.remove(upper)
                favoriteExtras[upper] = Pair(wind, humidity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MeteoCompare", "Échec du favori $cityName", e)
            }
        }
    }

    // Ajoute directement une ville en favori (écran de bienvenue) ; onResult reçoit le nom ajouté, ou null
    fun addFavoriteByName(name: String, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val place = try {
                geocode(name.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (place == null) {
                onResult(null)
                return@launch
            }
            val upper = place.name.uppercase()
            if (!favorites.contains(upper)) {
                favorites.add(upper)
                saveCoords(upper, place)
                prefs.edit().putStringSet("fav_cities", favorites.toSet()).apply()
                val sourceId = prefs.getString("default_source_id", "") ?: ""
                val source = sources.firstOrNull { it.id == sourceId } ?: sources.first()
                fetchWeatherForFavorite(upper, source.modelParam)
            }
            onResult(upper)
        }
    }

    // Recherche tapée par l'utilisateur
    fun searchAndFetch(city: String) = startSearch { geocode(city.trim()) }

    // Favori ou suggestion : on réutilise les coordonnées enregistrées si elles existent
    fun openCity(city: String) = startSearch { savedPlace(city) ?: geocode(city) }

    private suspend fun geocode(name: String): CityResult? =
        RetrofitClient.api.searchCity(name, language = appLanguage(getApplication())).results?.firstOrNull()

    private fun saveCoords(name: String, place: CityResult) {
        prefs.edit().putString("coords_$name", "${place.latitude};${place.longitude}").apply()
    }

    private fun savedPlace(name: String): CityResult? {
        val upper = name.uppercase()
        val parts = prefs.getString("coords_$upper", null)?.split(";") ?: return null
        val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val lon = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return CityResult(upper, lat, lon)
    }

    private fun startSearch(findPlace: suspend () -> CityResult?) {
        // Une nouvelle recherche annule la précédente
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            try {
                _isLoading.value = true
                _errorMessage.value = null

                val place = findPlace()
                if (place == null) {
                    _errorMessage.value = R.string.err_city_not_found
                    return@launch
                }
                currentPlace = place
                _currentCityName.value = place.name.uppercase()
                results.clear()
                hourlyDetails.clear()
                val days = _forecastDays.value

                // coroutineScope attend la fin de tous les modèles
                coroutineScope {
                    sources.forEach { src ->
                        launch {
                            try {
                                val resp = RetrofitClient.api.getStandardWeather(place.latitude, place.longitude, src.modelParam, days)
                                hourlyDetails[src.id] = resp

                                val currentHour = cityHour(resp.utcOffsetSeconds)
                                results[src.id] = ModelResult(
                                    src,
                                    resp.hourly.temperature_2m?.getOrNull(currentHour)?.roundToInt(),
                                    resp.hourly.precipitation_probability?.getOrNull(currentHour)
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // Un modèle en échec ne doit pas bloquer les autres
                                Log.w("MeteoCompare", "Échec du modèle ${src.id}", e)
                            }
                        }
                    }
                }
                if (hourlyDetails.isEmpty()) _errorMessage.value = R.string.err_no_forecast
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                _errorMessage.value = R.string.err_offline
            } catch (e: Exception) {
                Log.w("MeteoCompare", "Échec de la recherche", e)
                _errorMessage.value = R.string.err_search_failed
            } finally {
                // Une recherche annulée ne doit pas masquer le chargement de la suivante
                if (searchJob === currentCoroutineContext()[Job]) _isLoading.value = false
            }
        }
    }

    fun resetSearch() {
        searchJob?.cancel()
        searchJob = null
        currentPlace = null
        _currentCityName.value = ""
        _errorMessage.value = null
        results.clear()
        hourlyDetails.clear()
        _isLoading.value = false
    }
}