package com.omrade.alarmin.expressive

import android.content.Context
import android.content.SharedPreferences
import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone as IcuZone
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import com.omrade.alarmin.R
import com.omrade.alarmin.clock.WorldTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val CITIES = "cities"
internal data class City(val id: String, val name: String, val country: String, val search: String) {
    val zone get() = id.substringBefore('#')
}

// CLDR provides the region, localized exemplar city and canonical IDs. A few major cities
// share another city's rules, so they get distinct stable keys with the same IANA prefix.
internal fun catalog(context: Context, locale: Locale): List<City> {
    val resources = context.resources
    val localized = TimeZoneNames.getInstance(locale)
    val ids = ZoneId.getAvailableZoneIds()
    val cities = mutableListOf<City>()
    fun add(key: String, name: String) {
        val zone = key.substringBefore('#')
        if (zone != "UTC" && zone !in ids) return
        val region = if (zone == "UTC") "" else runCatching { IcuZone.getRegion(zone) }.getOrNull().orEmpty()
        val country = if (region.length == 2) Locale.Builder().setRegion(region).build() else null
        val label = country?.getDisplayCountry(locale).orEmpty()
        val spelling = if ('#' in key) key.substringAfter('#') else key
        val search = WorldTime.normalize(listOf(name, spelling, label,
            country?.getDisplayCountry(Locale.ENGLISH).orEmpty(), region).joinToString(" "))
        cities += City(key, name, label, search)
    }
    add("UTC", context.getString(R.string.world_utc))
    val locations = if (android.os.Build.VERSION.SDK_INT >= 28) {
        IcuZone.getAvailableIDs(IcuZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null)
    } else {
        // Android 8 exposes canonical IDs without the location enum constant.
        ids.filter { '/' in it && IcuZone.getCanonicalID(it) == it && !it.startsWith("SystemV/") }
    }
    for (zone in locations) {
        if ('/' !in zone || zone.startsWith("Etc/")) continue
        val name = localized.getExemplarLocationName(zone) ?: zone.substringAfterLast('/').replace('_', ' ')
        add(zone, name)
    }
    val keys = resources.getStringArray(R.array.world_alias_ids)
    val names = resources.getStringArray(R.array.world_alias_names)
    keys.zip(names).forEach { (key, name) -> add(key, name) }
    val collator = Collator.getInstance(locale)
    return cities.sortedWith { a, b -> collator.compare(a.name, b.name) }
}

private fun SharedPreferences.savedCities(): List<String> =
    getString(CITIES, "").orEmpty().split(',').filter(String::isNotBlank).distinct()

@Composable
internal fun WorldTimeScreen() {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val prefs = remember(context) { context.getSharedPreferences("world_clock", Context.MODE_PRIVATE) }
    var order by remember(prefs) { mutableStateOf(prefs.savedCities()) }
    LifecycleStartEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == CITIES || key == null) order = prefs.savedCities()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        order = prefs.savedCities()
        onStopOrDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val catalog by produceState<List<City>?>(null, locale, context) {
        value = withContext(Dispatchers.Default) { catalog(context, locale) }
    }
    val byKey = remember(catalog) { catalog?.associateBy(City::id).orEmpty() }
    // A settings or zone change invalidates both the local row and every comparison.
    // The existing lifecycle-aware receiver handles minute ticks without a service or polling.
    val clock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val revision by featureRevision(minuteClock = clock)
    val localZone = remember(revision, clock.longValue) { ZoneId.systemDefault() }
    val local = remember(localZone, clock.longValue) { WorldTime.at(clock.longValue, localZone.id) }
    val h24 = remember(context, revision) { DateFormat.is24HourFormat(context) }
    val time = remember(locale, h24) {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, if (h24) "Hm" else "hm"), locale)
    }
    val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val classic = LocalClassicClock.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val state = rememberLazyListState()
    var reveal by remember { mutableStateOf<String?>(null) }
    fun save(items: List<String>, target: String? = null) {
        order = items
        prefs.edit().putString(CITIES, items.joinToString(",")).apply()
        reveal = target
    }
    fun move(key: String, delta: Int) {
        val from = order.indexOf(key)
        val to = from + delta
        if (from >= 0 && to in order.indices) {
            save(order.toMutableList().apply { add(to, removeAt(from)) }, key)
        }
    }
    LaunchedEffect(reveal, order) {
        val target = reveal ?: return@LaunchedEffect
        val index = order.indexOf(target)
        if (index >= 0) state.animateScrollToItem(index + 1)
        reveal = null
    }
    Column(Modifier.fillMaxSize()) {
        Button(onClick = { adding = true },
            modifier = Modifier.align(Alignment.End).padding(horizontal = 16.dp, vertical = 4.dp),
            shape = if (classic) MaterialTheme.shapes.small else ButtonDefaults.shape) {
            Icon(painterResource(R.drawable.ex_symbol_add), null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.world_add))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state,
            contentPadding = PaddingValues(if (classic) 8.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (classic) 2.dp else 8.dp)) {
            item {
                CityRow(stringResource(R.string.world_local), local, local, locale, time, date)
            }
            itemsIndexed(order, key = { _, key -> key }) { index, key ->
                val city = byKey[key]
                // A tzdata update can change canonical aliases. Retain the stored key and try its
                // original IANA rules even if the ID has disappeared from the picker.
                val moment = remember(key, clock.longValue) {
                    runCatching { WorldTime.at(clock.longValue, key.substringBefore('#')) }.getOrNull()
                }
                val name = city?.name ?: key.substringAfterLast('/').replace('_', ' ')
                CityRow(name, moment, local, locale, time, date) {
                    IconButton(onClick = { move(key, -1) }, enabled = index > 0) {
                        Icon(painterResource(R.drawable.ex_symbol_expand),
                            stringResource(R.string.world_up, name), Modifier.rotate(180f))
                    }
                    IconButton(onClick = { move(key, 1) }, enabled = index < order.lastIndex) {
                        Icon(painterResource(R.drawable.ex_symbol_expand), stringResource(R.string.world_down, name))
                    }
                    IconButton(onClick = { removing = key }) {
                        Icon(painterResource(R.drawable.ex_symbol_trash), stringResource(R.string.world_remove, name))
                    }
                }
            }
        }
    }
    if (adding) {
        CityPicker(catalog, order, close = { adding = false }) { city ->
            if (city.id !in order) save(order + city.id, city.id)
            adding = false
        }
    }
    removing?.let { key ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.world_remove, byKey[key]?.name ?: key)) },
            confirmButton = {
                TextButton(onClick = { save(order - key); removing = null }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            }, dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(android.R.string.cancel)) }
            })
    }
}

@Composable
private fun CityRow(name: String, moment: ZonedDateTime?, local: ZonedDateTime, locale: Locale,
                    time: SimpleDateFormat, date: DateTimeFormatter, controls: (@Composable () -> Unit)? = null) {
    val palette = MaterialTheme.colorScheme
    val classic = LocalClassicClock.current
    val background = when {
        classic -> palette.surface
        controls == null -> palette.primaryContainer
        else -> palette.surfaceContainer
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = background) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(name, Modifier.alignByBaseline().padding(end = 12.dp), style = MaterialTheme.typography.titleLarge)
                if (moment != null) {
                    val text = remember(moment, time) {
                        time.timeZone = TimeZone.getTimeZone(moment.zone.id)
                        time.format(Date.from(moment.toInstant()))
                    }
                    Text(text, Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineMedium)
                }
            }
            if (moment == null) Text(stringResource(R.string.world_unknown))
            else {
                val parts = if (controls == null) local.zone.id.replace('_', ' ') else
                    stringResource(R.string.world_difference, WorldTime.difference(local, moment, locale))
                Text(date.format(moment) + " · " + parts, style = MaterialTheme.typography.bodyMedium)
            }
            if (controls != null) Row(Modifier.align(Alignment.End)) { controls() }
        }
    }
    if (classic) HorizontalDivider()
}

@Composable
internal fun CityPicker(cities: List<City>?, order: List<String>, close: () -> Unit, choose: (City) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val filtered = remember(search, cities, order) {
        val words = WorldTime.normalize(search).split(' ')
        val known = order.toSet()
        cities?.filter { it.id !in known && words.all(it.search::contains) }
    }
    val list = rememberLazyListState()
    LaunchedEffect(search) { list.scrollToItem(0) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.safeDrawingPadding().imePadding().padding(12.dp).widthIn(max = 540.dp)
            .fillMaxWidth().fillMaxHeight(.95f), shape = MaterialTheme.shapes.extraLarge) {
            Column {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) {
                        Icon(painterResource(R.drawable.ex_symbol_back), stringResource(R.string.world_close))
                    }
                    OutlinedTextField(search, { search = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.world_search)) },
                        trailingIcon = {
                            if (search.isNotEmpty()) IconButton(onClick = { search = "" }) {
                                Icon(painterResource(R.drawable.ex_symbol_clear), stringResource(R.string.world_clear))
                            }
                        })
                }
                if (filtered == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                else if (filtered.isEmpty()) Text(stringResource(R.string.world_empty), Modifier.padding(16.dp))
                else LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
                    items(filtered, key = City::id) { city ->
                        val detail = city.country.ifBlank { city.zone }
                        val action = stringResource(R.string.world_choose, city.name, detail)
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { choose(city) }
                            .semantics { contentDescription = action }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            Text(city.name, style = MaterialTheme.typography.titleMedium)
                            Text(detail, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
