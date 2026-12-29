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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.strayblood.meteocompare.data.AlertKind
import com.strayblood.meteocompare.data.WeatherAlert
import com.strayblood.meteocompare.data.computeAlerts
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch

val DefaultAccentColor = Color(0xFF00D2FF)
val ThemeColors = listOf(
    DefaultAccentColor,
    Color(0xFFD91EFF),
    Color(0xFF8E1BE8),
    Color(0xFF682BFF),
    Color(0xFF1E55FF),
    Color(0xFFE33030),
    Color(0xFFEB5F02),
    Color(0xFF4BF27D),
    Color(0xFF10C9A3)
)
val LocalAccentColor = staticCompositionLocalOf { DefaultAccentColor }
val AccentColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalAccentColor.current
val GlassWhite = Color.White.copy(alpha = 0.15f)
val FavoriteColor = Color(0xFFFF4B81)
val BackgroundGradient = Brush.verticalGradient(listOf(Color(0xFF08203E), Color(0xFF1E293B)))

fun loadAccentColor(context: Context): Color {
    val saved = context.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE).getString("theme_color", null)
    val color = saved?.toULongOrNull()?.let { Color(it) }
    return if (color != null && color in ThemeColors) color else DefaultAccentColor
}

fun saveAccentColor(context: Context, color: Color) {
    context.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE)
        .edit().putString("theme_color", color.value.toString()).apply()
}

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
        val barStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent {
            val vm: WeatherViewModel = viewModel()
            val context = LocalContext.current
            var accentColor by remember { mutableStateOf(loadAccentColor(context)) }
            CompositionLocalProvider(LocalAccentColor provides accentColor) {
                MainScreen(vm = vm, onThemeColorChange = { color ->
                    accentColor = color
                    saveAccentColor(context, color)
                })
            }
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
fun MainScreen(vm: WeatherViewModel = viewModel(), onThemeColorChange: (Color) -> Unit = {}) {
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

    var showWelcome by rememberSaveable { mutableStateOf(!prefs.getBoolean("onboarding_done", false)) }
    if (showWelcome) {
        WelcomeScreen(vm, onThemeColorChange) { id ->
            prefs.edit().putString("default_source_id", id).putBoolean("onboarding_done", true).apply()
            defaultSourceId = id
            vm.refreshFavorites(id)
            showWelcome = false
        }
        return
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
                    color = AccentColor,
                    modifier = Modifier.clickable { isSettingsOpen = false; vm.resetSearch(); input = "" }
                )
                IconButton(onClick = { isSettingsOpen = !isSettingsOpen }) {
                    Icon(imageVector = if (isSettingsOpen) Icons.Default.Home else Icons.Default.Settings, contentDescription = null, tint = Color.White)
                }
            }

            if (isSettingsOpen) {
                SettingsScreen(vm = vm, defaultSourceId = defaultSourceId, onThemeColorChange = onThemeColorChange, onSourceSelected = { id ->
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
                    // Bandeau d'alertes (vent violent, orages...) d'après le modèle par défaut
                    val alertData = vm.hourlyDetails[defaultSourceId] ?: vm.hourlyDetails.values.firstOrNull()
                    val alerts = remember(alertData) { computeAlerts(alertData) }
                    if (alerts.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            alerts.forEach { AlertBanner(it, alertData?.daily?.time) }
                            Text(stringResource(R.string.alert_disclaimer), color = Color.White.copy(0.4f), fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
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
fun SettingsScreen(
    vm: WeatherViewModel,
    defaultSourceId: String,
    onThemeColorChange: (Color) -> Unit,
    onSourceSelected: (String) -> Unit
) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val currentLang = remember { appLanguage(ctx) }
    val forecastDays by vm.forecastDays.collectAsState()
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }
    val siteBase = "https://strayblood2087.github.io/MeteoCompare_site/"
    val privacyUrl = siteBase + if (currentLang == "fr") "confidentialite.html" else "privacy.html"

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(stringResource(R.string.settings_title), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)

        SettingsSection(stringResource(R.string.settings_appearance)) {
            SettingsRow(stringResource(R.string.language)) {
                PillSelector(
                    options = listOf("fr" to "Français", "en" to "English"),
                    selected = currentLang,
                    onSelect = { code ->
                        if (code != currentLang) {
                            ctx.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE).edit().putString("language", code).apply()
                            ctx.findActivity()?.recreate()
                        }
                    }
                )
            }
            SettingsDivider()
            Text(stringResource(R.string.theme_color), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            ThemeColorPicker(current = AccentColor, onSelect = onThemeColorChange, modifier = Modifier.padding(top = 12.dp))
        }

        SettingsSection(stringResource(R.string.settings_forecasts)) {
            SettingsRow(stringResource(R.string.forecast_duration)) {
                PillSelector(
                    options = listOf(3, 7).map { it to stringResource(R.string.days_count, it) },
                    selected = forecastDays,
                    onSelect = { vm.setForecastDays(it) }
                )
            }
            SettingsDivider()
            Text(stringResource(R.string.default_model), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.default_model_hint), color = Color.White.copy(0.6f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            vm.sources.forEach { src ->
                val isSelected = src.id == defaultSourceId
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) AccentColor.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable { onSourceSelected(src.id) }
                        .padding(start = 12.dp, top = 2.dp, bottom = 2.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(src.nameRes), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(src.sub, color = Color.White.copy(0.5f), fontSize = 12.sp)
                    }
                    RadioButton(selected = isSelected, onClick = { onSourceSelected(src.id) }, colors = RadioButtonDefaults.colors(selectedColor = AccentColor, unselectedColor = Color.White.copy(0.5f)))
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_about)) {
            LinkRow(stringResource(R.string.privacy_policy)) { uriHandler.openUri(privacyUrl) }
            SettingsDivider()
            LinkRow(stringResource(R.string.source_code)) { uriHandler.openUri("https://github.com/strayblood2087/MeteoCompare_android_app") }
            SettingsDivider()
            LinkRow(stringResource(R.string.weather_credit)) { uriHandler.openUri("https://open-meteo.com/") }
            if (version.isNotEmpty()) {
                SettingsDivider()
                Text(stringResource(R.string.app_version, version), color = Color.White.copy(0.5f), fontSize = 13.sp)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title.uppercase(),
            color = AccentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Column(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(GlassWhite)
                .border(1.dp, Color.White.copy(0.1f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            content = content
        )
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(color = Color.White.copy(0.1f), modifier = Modifier.padding(vertical = 14.dp))
}

@Composable
fun SettingsRow(title: String, control: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        control()
    }
}

@Composable
fun <T> PillSelector(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(0.08f)).padding(3.dp)) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (isSelected) AccentColor else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (isSelected) Color(0xFF08203E) else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun LinkRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = Color.White.copy(0.5f))
    }
}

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
fun AlertBanner(alert: WeatherAlert, days: List<String>?) {
    val color = when (alert.level) { 1 -> Color(0xFFFFC107); 2 -> Color(0xFFFF9800); else -> Color(0xFFE53935) }
    val titleRes = when (alert.kind) {
        AlertKind.WIND -> when (alert.level) { 3 -> R.string.alert_storm; 2 -> R.string.alert_wind_violent; else -> R.string.alert_wind_strong }
        AlertKind.THUNDER -> R.string.alert_thunder
        AlertKind.RAIN -> R.string.alert_rain
        AlertKind.SNOW -> R.string.alert_snow
        AlertKind.ICE -> R.string.alert_ice
    }
    val whenText = stringResource(R.string.alert_when, dayName(alert.dayIndex, days?.getOrNull(alert.dayIndex)), alert.hour)
    val detail = if (alert.gustKmh != null) stringResource(R.string.alert_gusts, alert.gustKmh, whenText) else whenText
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⚠️", fontSize = 22.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(stringResource(titleRes), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Color.White.copy(0.8f), fontSize = 13.sp)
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
                        val isPast = selectedDay == 0 && i < currentHour
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .alpha(if (isPast) 0.35f else 1f)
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

private const val WELCOME_OPTION_STEPS = 5
private const val WELCOME_DONE_STEP = 5

@Composable
fun WelcomeProgress(current: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(WELCOME_OPTION_STEPS) { i ->
            Box(
                modifier = Modifier.padding(horizontal = 4.dp)
                    .size(if (i == current) 12.dp else 9.dp)
                    .clip(CircleShape)
                    .background(if (i <= current) AccentColor else Color.White.copy(0.25f))
            )
        }
    }
}

@Composable
fun StepHeader(title: String, subtitle: String) {
    Text(
        title.uppercase(),
        color = AccentColor,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Black,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        subtitle,
        color = Color.White.copy(0.7f),
        fontSize = 18.sp,
        lineHeight = 24.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 28.dp)
    )
}

@Composable
fun ChoiceTile(
    selected: Boolean,
    title: String,
    subtitle: String? = null,
    titleSize: TextUnit = 18.sp,
    subtitleSize: TextUnit = 14.sp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) AccentColor.copy(alpha = 0.2f) else GlassWhite)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) AccentColor else Color.White.copy(0.1f),
                RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = titleSize,
            textAlign = TextAlign.Center
        )
        subtitle?.let {
            Text(
                it,
                color = Color.White.copy(0.6f), fontSize = subtitleSize,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun ThemeColorPicker(current: Color, onSelect: (Color) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ThemeColors.chunked(5).forEach { rowColors ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowColors.forEach { color ->
                    val selected = current == color
                    Box(
                        modifier = Modifier.size(48.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) Color.White else Color.White.copy(0.15f),
                                CircleShape
                            )
                            .clickable { onSelect(color) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = if (color.luminance() > 0.5f) Color(0xFF08203E) else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WelcomeModelPage(vm: WeatherViewModel, sourceId: String, onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StepHeader(
            stringResource(R.string.default_model),
            stringResource(R.string.default_model_hint)
        )
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val spacing = 12.dp
            fun tileSizeFor(cols: Int, rows: Int): Dp = minOf(
                (maxWidth - spacing * (cols - 1)) / cols,
                (maxHeight - spacing * (rows - 1)) / rows
            )
            val useTwoColumns = tileSizeFor(2, 3) >= 96.dp
            val cols = if (useTwoColumns) 2 else 3
            val rows = if (useTwoColumns) 3 else 2
            val tile = tileSizeFor(cols, rows).coerceAtLeast(56.dp)
            val compact = tile < 112.dp

            Column(
                verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                vm.sources.chunked(cols).forEach { rowSources ->
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        rowSources.forEach { src ->
                            ChoiceTile(
                                selected = sourceId == src.id,
                                title = stringResource(src.nameRes),
                                subtitle = src.sub,
                                titleSize = if (compact) 15.sp else 18.sp,
                                subtitleSize = if (compact) 12.sp else 14.sp,
                                modifier = Modifier.size(tile)
                            ) { onSelect(src.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WelcomeScreen(
    vm: WeatherViewModel,
    onThemeColorChange: (Color) -> Unit,
    onDone: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { WELCOME_DONE_STEP + 1 })
    val page = pagerState.currentPage
    var sourceId by rememberSaveable { mutableStateOf(vm.sources.first().id) }
    var cityInput by rememberSaveable { mutableStateOf("") }
    var addedCity by rememberSaveable { mutableStateOf<String?>(null) }
    var cityFailed by rememberSaveable { mutableStateOf(false) }
    var currentLang by rememberSaveable { mutableStateOf(appLanguage(ctx)) }
    val days by vm.forecastDays.collectAsState()
    val buttonColors = ButtonDefaults.buttonColors(containerColor = AccentColor, contentColor = Color(0xFF08203E))

    BackHandler(enabled = page > 0) {
        scope.launch { pagerState.animateScrollToPage(page - 1) }
    }

    Box(modifier = Modifier.fillMaxSize().background(BackgroundGradient)) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            if (page < WELCOME_DONE_STEP) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    WelcomeProgress(page)
                    TextButton(
                        onClick = { scope.launch { pagerState.animateScrollToPage(WELCOME_DONE_STEP) } },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Text(
                            stringResource(R.string.welcome_skip),
                            color = Color.White.copy(0.65f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                pageSpacing = 24.dp
            ) { currentPage ->
                if (currentPage == 3) {
                    WelcomeModelPage(vm, sourceId) { sourceId = it }
                } else if (currentPage < WELCOME_DONE_STEP) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = maxHeight),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            when (currentPage) {
                                0 -> {
                                    StepHeader(
                                        stringResource(R.string.welcome_title),
                                        stringResource(R.string.welcome_subtitle)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        listOf("fr" to "Français", "en" to "English").forEach { (code, label) ->
                                            ChoiceTile(
                                                selected = currentLang == code,
                                                title = label,
                                                modifier = Modifier.weight(1f).height(120.dp)
                                            ) {
                                                if (code != currentLang) {
                                                    currentLang = code
                                                    ctx.getSharedPreferences("meteo_prefs", Context.MODE_PRIVATE)
                                                        .edit().putString("language", code).apply()
                                                    ctx.findActivity()?.recreate()
                                                }
                                            }
                                        }
                                    }
                                }

                                1 -> {
                                    StepHeader(
                                        stringResource(R.string.theme_color),
                                        stringResource(R.string.welcome_theme_subtitle)
                                    )
                                    ThemeColorPicker(current = AccentColor, onSelect = onThemeColorChange)
                                }

                                2 -> {
                                    StepHeader(
                                        stringResource(R.string.forecast_duration),
                                        stringResource(R.string.welcome_days_subtitle)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        listOf(3, 7).forEach { n ->
                                            ChoiceTile(
                                                selected = days == n,
                                                title = stringResource(R.string.days_count, n),
                                                modifier = Modifier.weight(1f).height(120.dp)
                                            ) { vm.setForecastDays(n) }
                                        }
                                    }
                                }

                                else -> {
                                    StepHeader(
                                        stringResource(R.string.welcome_add_city),
                                        stringResource(R.string.welcome_city_subtitle)
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TextField(
                                            value = cityInput,
                                            onValueChange = { cityInput = it; cityFailed = false },
                                            placeholder = {
                                                Text(
                                                    stringResource(R.string.welcome_city_hint),
                                                    color = Color.White.copy(0.4f),
                                                    fontSize = 17.sp
                                                )
                                            },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            colors = TextFieldDefaults.colors(
                                                focusedContainerColor = GlassWhite, unfocusedContainerColor = GlassWhite,
                                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                                focusedIndicatorColor = Color.Transparent,
                                                unfocusedIndicatorColor = Color.Transparent,
                                                cursorColor = AccentColor
                                            ),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                if (cityInput.isNotBlank()) vm.addFavoriteByName(cityInput) { name ->
                                                    if (name != null) {
                                                        addedCity = name; cityInput = ""; cityFailed = false
                                                    } else cityFailed = true
                                                }
                                            },
                                            colors = buttonColors
                                        ) { Text(stringResource(R.string.welcome_add), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                                    }
                                    addedCity?.let {
                                        Text(
                                            stringResource(R.string.welcome_city_added, it),
                                            color = AccentColor,
                                            fontSize = 16.sp,
                                            modifier = Modifier.padding(top = 10.dp)
                                        )
                                    }
                                    if (cityFailed) {
                                        Text(
                                            stringResource(R.string.err_city_not_found),
                                            color = FavoriteColor,
                                            fontSize = 16.sp,
                                            modifier = Modifier.padding(top = 10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("MeteoCompare", fontSize = 28.sp, fontWeight = FontWeight.Black, color = AccentColor)
                            val pulse by rememberInfiniteTransition(label = "halo").animateFloat(
                                initialValue = 0.35f, targetValue = 1f,
                                animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "pulse"
                            )
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier.size(84.dp)
                                        .graphicsLayer { scaleX = 0.8f + 0.4f * pulse; scaleY = 0.8f + 0.4f * pulse; alpha = pulse }
                                        .background(Brush.radialGradient(listOf(AccentColor.copy(alpha = 0.8f), Color.Transparent)), CircleShape)
                                )
                                Icon(imageVector = Icons.Default.Settings, contentDescription = null, tint = Color.White)
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                stringResource(R.string.welcome_done_title).uppercase(),
                                color = AccentColor,
                                fontSize = 32.sp,
                                lineHeight = 38.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                stringResource(R.string.welcome_done_text),
                                color = Color.White.copy(0.8f),
                                fontSize = 18.sp,
                                lineHeight = 24.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 12.dp, start = 16.dp, end = 16.dp)
                            )
                        }
                        Button(
                            onClick = { onDone(sourceId) },
                            colors = buttonColors,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) { Text(stringResource(R.string.welcome_start), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            if (page < WELCOME_DONE_STEP) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (page > 0) {
                        OutlinedButton(
                            onClick = { scope.launch { pagerState.animateScrollToPage(page - 1) } },
                            modifier = Modifier.weight(1f).height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) { Text(stringResource(R.string.welcome_back), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                    }
                    Button(
                        onClick = { scope.launch { pagerState.animateScrollToPage(page + 1) } },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = buttonColors
                    ) { Text(stringResource(R.string.welcome_next), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
