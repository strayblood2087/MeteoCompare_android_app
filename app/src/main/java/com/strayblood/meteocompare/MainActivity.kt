package com.strayblood.meteocompare

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import com.strayblood.meteocompare.data.*
import com.strayblood.meteocompare.viewmodel.WeatherViewModel
import com.strayblood.meteocompare.R
import com.strayblood.meteocompare.viewmodel.cityHour
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

val AccentColor = Color(0xFF00D2FF)
val GlassWhite = Color.White.copy(alpha = 0.15f)
val FavoriteColor = Color(0xFFFF4B81)
val BackgroundGradient = Brush.verticalGradient(listOf(Color(0xFF08203E), Color(0xFF1E293B)))

// Langue choisie dans les paramètres ; sinon celle du téléphone (français ou anglais)
fun appLanguage(context: Context): String =
    context.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE).getString("language", null)
        ?: if (Locale.getDefault().language == "fr") "fr" else "en"

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val locale = Locale.forLanguageTag(appLanguage(newBase))
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Icônes claires dans les barres système, adaptées au fond sombre
        val barStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent {
            val vm: WeatherViewModel = viewModel()
            MainScreen(vm)
        }
    }
}

@Composable
fun WeatherIcon(code: Int?, modifier: Modifier = Modifier, size: TextUnit = 24.sp) {
    val icon = when (code) {
        0 -> "☀️"
        1, 2, 3 -> "🌤️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57 -> "🌦️"
        61, 63, 65, 66, 67 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "❄️"
        80, 81, 82 -> "🌦️"
        95, 96, 99 -> "⛈️"
        else -> "🌡️"
    }
    Text(text = icon, fontSize = size, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: WeatherViewModel = viewModel()) {
    var input by remember { mutableStateOf("") }
    val city by vm.currentCityName.collectAsState()
    val loading by vm.isLoading.collectAsState()
    val error by vm.errorMessage.collectAsState()
    var selected by remember { mutableStateOf<WeatherSource?>(null) }
    val focusManager = LocalFocusManager.current
    var isSettingsOpen by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE) }
    var defaultSourceId by remember {
        mutableStateOf(prefs.getString("default_source_id", vm.sources.firstOrNull()?.id ?: "") ?: "")
    }

    BackHandler(enabled = isSettingsOpen || selected != null || city.isNotEmpty()) {
        if (isSettingsOpen) isSettingsOpen = false
        else if (selected != null) selected = null
        else { vm.resetSearch(); input = "" }
    }

    Box(modifier = Modifier.fillMaxSize().background(BackgroundGradient)) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MeteoCompare",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    modifier = Modifier.clickable { isSettingsOpen = false; vm.resetSearch(); input = "" }
                )
                IconButton(onClick = { isSettingsOpen = !isSettingsOpen }) {
                    Icon(imageVector = if (isSettingsOpen) Icons.Default.Home else Icons.Default.Settings, contentDescription = null, tint = Color.White)
                }
            }

            if (isSettingsOpen) {
                SettingsScreen(vm = vm, defaultSourceId = defaultSourceId, onSourceSelected = { id ->
                    defaultSourceId = id
                    prefs.edit().putString("default_source_id", id).apply()
                    vm.refreshFavorites(id)
                })
            } else {
                Row(modifier = Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(20.dp)).background(GlassWhite).border(1.dp, Color.White.copy(0.1f), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = Color.White.copy(0.6f))
                    TextField(value = input, onValueChange = { input = it }, placeholder = { Text(stringResource(R.string.search_hint), color = Color.White.copy(0.4f)) }, modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = AccentColor),
                        singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (input.isNotBlank()) { vm.searchAndFetch(input); focusManager.clearFocus() } }))
                }

                Spacer(modifier = Modifier.height(24.dp))
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)), color = AccentColor)
                error?.let { Text(stringResource(it), color = FavoriteColor, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp)) }

                if (city.isEmpty() && !loading) {
                    HomeScreen(vm) { input = it; vm.openCity(it) }
                } else if (city.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(city, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.toggleFavorite(city) }) {
                            Icon(if (vm.favorites.contains(city.uppercase())) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (vm.favorites.contains(city.uppercase())) FavoriteColor else Color.White)
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(vm.sources) { src ->
                            val res = vm.results[src.id]
                            val hourlyData = vm.hourlyDetails[src.id]?.hourly
                            val hourlyTemp = hourlyData?.temperature_2m?.getOrNull(cityHour(vm.hourlyDetails[src.id]?.utcOffsetSeconds ?: 0))?.roundToInt() ?: res?.temp
                            val hourlyCode = hourlyData?.weathercode?.getOrNull(cityHour(vm.hourlyDetails[src.id]?.utcOffsetSeconds ?: 0))
                            WeatherCard(src = src, temp = hourlyTemp, rain = res?.rain, code = hourlyCode) { selected = src }
                        }
                    }
                }
            }
        }
    }
    if (selected != null) {
        ModalBottomSheet(onDismissRequest = { selected = null }, containerColor = Color(0xFF0F172A)) {
            DetailSheet(selected!!, vm.hourlyDetails[selected!!.id])
        }
    }
}

@Composable
fun SettingsScreen(vm: WeatherViewModel, defaultSourceId: String, onSourceSelected: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.settings_title), color = AccentColor, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        val settingsContext = androidx.compose.ui.platform.LocalContext.current
        val currentLang = remember { appLanguage(settingsContext) }
        Text(stringResource(R.string.language), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 24.dp)) {
            listOf("fr" to "Français", "en" to "English").forEach { (code, label) ->
                FilterChip(
                    selected = currentLang == code,
                    onClick = {
                        if (code != currentLang) {
                            settingsContext.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE).edit().putString("language", code).apply()
                            settingsContext.findActivity()?.recreate()
                        }
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = AccentColor, selectedLabelColor = Color(0xFF08203E))
                )
            }
        }
        Text(stringResource(R.string.forecast_duration), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
        val forecastDays by vm.forecastDays.collectAsState()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 24.dp)) {
            listOf(3, 7).forEach { days ->
                FilterChip(
                    selected = forecastDays == days,
                    onClick = { vm.setForecastDays(days) },
                    label = { Text(stringResource(R.string.days_count, days)) },
                    colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = AccentColor, selectedLabelColor = Color(0xFF08203E))
                )
            }
        }
        Text(stringResource(R.string.default_model), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.default_model_hint), color = Color.White.copy(0.6f), fontSize = 13.sp, modifier = Modifier.padding(bottom = 16.dp))
        vm.sources.forEach { src ->
            val isSelected = src.id == defaultSourceId
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).clickable { onSourceSelected(src.id) },
                color = if (isSelected) AccentColor.copy(alpha = 0.15f) else GlassWhite.copy(alpha = 0.05f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isSelected) AccentColor else Color.White.copy(0.05f))
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(src.nameRes), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(src.sub, color = Color.White.copy(0.5f), fontSize = 12.sp)
                    }
                    RadioButton(selected = isSelected, onClick = { onSourceSelected(src.id) }, colors = RadioButtonDefaults.colors(selectedColor = AccentColor))
                }
            }
        }
        val uriHandler = LocalUriHandler.current
        Text(
            stringResource(R.string.weather_credit),
            color = AccentColor,
            fontSize = 12.sp,
            modifier = Modifier.clickable { uriHandler.openUri("https://open-meteo.com/") }.padding(vertical = 16.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(vm: WeatherViewModel, onCityClick: (String) -> Unit) {
    val baseSuggestions = listOf("Paris", "Lyon", "Marseille", "Lille", "Bordeaux")
    val filteredSuggestions = baseSuggestions.filter { city -> !vm.favorites.any { it.equals(city, true) } }
    val pagerState = rememberPagerState(pageCount = { vm.favorites.size })

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (vm.favorites.isNotEmpty()) {
            Text(stringResource(R.string.your_cities), color = AccentColor, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            HorizontalPager(state = pagerState, contentPadding = PaddingValues(end = 40.dp), pageSpacing = 16.dp, modifier = Modifier.padding(vertical = 16.dp)) { page ->
                val favCity = vm.favorites[page]
                val icon = vm.favoriteIcons[favCity]
                val temp = vm.favoritePreviews[favCity]
                Card(modifier = Modifier.fillMaxWidth().height(160.dp).clickable { onCityClick(favCity) }.border(1.dp, Color.White.copy(0.1f), RoundedCornerShape(28.dp)), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = GlassWhite)) {
                    Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(favCity, color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            WeatherIcon(code = icon, size = 32.sp)
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("${temp ?: "--"}°", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Black)
                            Spacer(modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.currently), color = Color.White.copy(0.4f), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                        }
                    }
                }
            }
            val currentCity = vm.favorites.getOrNull(pagerState.currentPage)
            val extras = vm.favoriteExtras[currentCity]
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DetailMiniCard(stringResource(R.string.wind), "${extras?.first ?: "--"} km/h", Modifier.weight(1f))
                DetailMiniCard(stringResource(R.string.humidity), "${extras?.second ?: "--"} %", Modifier.weight(1f))
            }
        }

        if (filteredSuggestions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(32.dp))
            Text(stringResource(R.string.suggestions), color = Color.White.copy(0.4f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
            filteredSuggestions.forEach { suggestion ->
                Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onCityClick(suggestion) }, color = GlassWhite.copy(alpha = 0.05f), shape = RoundedCornerShape(16.dp)) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(suggestion, color = Color.White, fontSize = 16.sp)
                        Spacer(modifier = Modifier.weight(1f))
                        Icon(Icons.Default.KeyboardArrowRight, null, tint = Color.White.copy(0.2f))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(50.dp))
    }
}

@Composable
fun DetailMiniCard(label: String, value: String, modifier: Modifier) {
    Surface(modifier = modifier.height(80.dp).border(1.dp, Color.White.copy(0.05f), RoundedCornerShape(20.dp)), color = GlassWhite, shape = RoundedCornerShape(20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.Center) {
            Text(label, color = Color.White.copy(0.5f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
fun WeatherCard(src: WeatherSource, temp: Int?, rain: Int?, code: Int?, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.height(140.dp).border(1.dp, Color.White.copy(0.05f), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = GlassWhite)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(src.nameRes), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                WeatherIcon(code = code)
            }
            Text(src.sub, color = Color.White.copy(0.5f), fontSize = 10.sp)
            Spacer(modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${temp ?: "--"}°", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                Spacer(modifier = Modifier.weight(1f))
                Text("💧${rain ?: "--"}%", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun DetailSheet(src: WeatherSource, data: WeatherResponse?) {
    var selectedDay by remember { mutableStateOf(0) }
    val currentHour = remember(data) { cityHour(data?.utcOffsetSeconds ?: 0) }
    val listState = rememberLazyListState()

    LaunchedEffect(selectedDay) {
        if (selectedDay == 0) listState.scrollToItem(index = currentHour, scrollOffset = -200)
        else listState.scrollToItem(index = 0)
    }

    Column(modifier = Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
        Text(stringResource(src.nameRes), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Text(src.sub, color = Color.White.copy(0.5f), fontSize = 14.sp)
        Spacer(modifier = Modifier.height(24.dp))

        Text(stringResource(R.string.forecast_for, dayName(selectedDay, data?.daily?.time?.getOrNull(selectedDay)).uppercase()), color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)

        LazyRow(state = listState, modifier = Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            data?.hourly?.let { h ->
                val startIndex = selectedDay * 24
                val availableHours = h.temperature_2m?.size ?: 0
                items(24) { i ->
                    val dataIndex = startIndex + i
                    if (dataIndex < availableHours) {
                        val isCurrentHour = selectedDay == 0 && i == currentHour
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(65.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isCurrentHour) AccentColor.copy(alpha = 0.2f) else GlassWhite)
                                .border(if (isCurrentHour) 2.dp else 0.dp, if (isCurrentHour) AccentColor else Color.Transparent, RoundedCornerShape(14.dp))
                                .padding(vertical = 12.dp)
                        ) {
                            Text("${i}h", color = if (isCurrentHour) Color.White else Color.Gray, fontSize = 11.sp)
                            WeatherIcon(code = h.weathercode?.getOrNull(dataIndex), size = 18.sp)
                            Text("${h.temperature_2m?.getOrNull(dataIndex)?.roundToInt() ?: "--"}°", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        val dayCount = data?.daily?.temperature_2m_max?.size ?: 0
        Text(stringResource(R.string.forecast_n_days, dayCount), color = Color.White.copy(0.4f), fontSize = 10.sp, fontWeight = FontWeight.Bold)

        data?.daily?.let { daily ->
            Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = GlassWhite)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    for (i in 0 until dayCount) {
                        val isDaySelected = selectedDay == i
                        val hasData = daily.temperature_2m_max?.getOrNull(i) != null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isDaySelected) Color.White.copy(0.05f) else Color.Transparent)
                                .clickable(enabled = hasData) { selectedDay = i }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = dayName(i, daily.time?.getOrNull(i)), color = if(isDaySelected) AccentColor else Color.White, modifier = Modifier.weight(1f), fontSize = 15.sp)
                            if (hasData) {
                                WeatherIcon(code = daily.weathercode?.getOrNull(i), modifier = Modifier.padding(horizontal = 12.dp))
                                Text(text = "${daily.temperature_2m_min?.getOrNull(i)?.roundToInt() ?: "--"}° / ${daily.temperature_2m_max?.getOrNull(i)?.roundToInt() ?: "--"}°", color = Color.White, fontWeight = FontWeight.Bold)
                            } else {
                                Text("--", color = Color.White.copy(0.4f))
                            }
                        }
                        if (i < dayCount - 1) HorizontalDivider(color = Color.White.copy(0.05f), modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(48.dp))
    }
}

// "Aujourd'hui" / "Today", "Demain" / "Tomorrow", puis le jour de la semaine
@Composable
fun dayName(index: Int, isoDate: String?): String = when (index) {
    0 -> stringResource(R.string.today)
    1 -> stringResource(R.string.tomorrow)
    else -> isoDate
        ?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it) }
        ?.let { SimpleDateFormat("EEEE d", Locale.getDefault()).format(it) }
        ?.replaceFirstChar { it.uppercase() }
        ?: stringResource(R.string.day_n, index + 1)
}
