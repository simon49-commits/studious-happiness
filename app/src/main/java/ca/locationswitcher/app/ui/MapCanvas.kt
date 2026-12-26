package ca.locationswitcher.app.ui

import android.annotation.SuppressLint
import android.graphics.PointF
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ca.locationswitcher.app.Camera
import ca.locationswitcher.app.FocusRequest
import ca.locationswitcher.app.R
import ca.locationswitcher.app.geo.Cities
import ca.locationswitcher.app.geo.LatLon
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/*
 * Map provider: MapLibre Native (open source) drawing OpenFreeMap tiles. Neither needs an API key.
 * To use another provider, replace these two addresses with its MapLibre style URLs. If that provider
 * needs a key, it normally goes in the URL, e.g. https://example.com/style.json?key=YOUR_KEY
 */
private const val STREET_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val STREET_DARK = "https://tiles.openfreemap.org/styles/dark"

private const val STREET_TIMEOUT_MS = 10_000L
private const val OUTLINE_MAX_ZOOM = 8.0

enum class MapMode { LOADING, STREET, OUTLINE, OUTLINE_FALLBACK }

/**
 * The interactive map. Tap to drop a pin; drag the pin to move it.
 * With [online] off, the map library is told it has no connection and only the bundled outline map is used.
 */
@SuppressLint("ClickableViewAccessibility") // Every pin position can also be entered as text.
@Composable
fun MapCanvas(
    pin: LatLon?,
    cities: Cities?,
    online: Boolean,
    startAt: Camera,
    focus: FocusRequest?,
    onFocusHandled: () -> Unit,
    onPin: (LatLon) -> Unit,
    onCamera: (Camera) -> Unit,
    onMode: (MapMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dark = isSystemInDarkTheme()
    val colors = LocalMapColors.current
    val currentPin by rememberUpdatedState(pin)
    val pinned by rememberUpdatedState(onPin)
    val moved by rememberUpdatedState(onCamera)
    val reportMode by rememberUpdatedState(onMode)

    var map by remember(online) { mutableStateOf<MapLibreMap?>(null) }
    // Bumped whenever the map moves, so the overlays below are placed again.
    var frame by remember(online) { mutableIntStateOf(0) }
    var outlineShown by remember(online) { mutableStateOf(false) }
    var fellBack by remember(online) { mutableStateOf(false) }

    val view = remember(online) {
        MapLibre.getInstance(context)
        // false = never touch the network. null = follow the phone's connection.
        MapLibre.setConnected(if (online) null else false)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(ca.locationswitcher.app.BuildConfig.TEXTURE_MAP)
            .logoEnabled(false)
            .compassEnabled(false)
            .attributionEnabled(false) // Shown as plain text by MapScreen instead.
            .camera(CameraPosition.Builder().target(startAt.point.toLatLng()).zoom(startAt.zoom).build())
        MapView(context, options).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { fellBack = true }
            getMapAsync { m ->
                m.uiSettings.isRotateGesturesEnabled = false
                m.uiSettings.isTiltGesturesEnabled = false
                m.addOnMapClickListener { p ->
                    pinned(LatLon.wrapped(p.latitude, p.longitude))
                    true
                }
                m.addOnCameraMoveListener { frame++ }
                m.addOnCameraIdleListener {
                    frame++
                    m.cameraPosition.target?.let { moved(Camera(LatLon.wrapped(it.latitude, it.longitude), m.cameraPosition.zoom)) }
                }
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> frame++ }
                map = m
            }
        }
    }

    // Dragging starts only when the finger lands on the pin; every other touch goes to the map.
    DisposableEffect(view) {
        val halfWidth = with(density) { 28.dp.toPx() }
        val height = with(density) { 60.dp.toPx() }
        val below = with(density) { 10.dp.toPx() }
        var grab: PointF? = null
        view.setOnTouchListener { _, e ->
            val m = map ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    grab = currentPin?.let { m.projection.toScreenLocation(it.toLatLng()) }
                        ?.takeIf { e.x in it.x - halfWidth..it.x + halfWidth && e.y in it.y - height..it.y + below }
                        ?.let { PointF(e.x - it.x, e.y - it.y) }
                    grab != null
                }
                MotionEvent.ACTION_MOVE -> grab?.let { g ->
                    val p = m.projection.fromScreenLocation(PointF(e.x - g.x, e.y - g.y))
                    pinned(LatLon.wrapped(p.latitude, p.longitude))
                    true
                } ?: false
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> (grab != null).also { grab = null }
                else -> grab != null
            }
        }
        onDispose { view.setOnTouchListener(null) }
    }

    // MapView needs every lifecycle call exactly once, including when the user just switches tabs.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { view.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) view.onPause()
            if (started) view.onStop()
            map = null
            view.onDestroy()
        }
    }

    val street = online && !fellBack
    LaunchedEffect(map, street, dark) {
        val m = map ?: return@LaunchedEffect
        var loaded = false
        reportMode(MapMode.LOADING)
        val builder = if (street) Style.Builder().fromUri(if (dark) STREET_DARK else STREET_LIGHT)
        else Style.Builder().fromJson(outlineStyle(colors))
        m.setMaxZoomPreference(if (street) 20.0 else OUTLINE_MAX_ZOOM)
        m.setStyle(builder) {
            loaded = true
            outlineShown = !street
            frame++
            reportMode(if (street) MapMode.STREET else if (online) MapMode.OUTLINE_FALLBACK else MapMode.OUTLINE)
        }
        if (street) {
            // With no connection the library waits silently, so give up after a while and show the outline map.
            delay(STREET_TIMEOUT_MS)
            if (!loaded) fellBack = true
        }
    }

    LaunchedEffect(map, focus) {
        val m = map ?: return@LaunchedEffect
        val f = focus ?: return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(f.point.toLatLng(), if (street) 14.0 else 6.0), 700)
        onFocusHandled()
    }

    // The pin and the offline city names are drawn over the map rather than in it, so they need no
    // downloaded fonts or icons and stay visible while tiles load.
    Box(modifier) {
        key(view) { AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
        val m = map
        if (m != null && outlineShown && cities != null) CityNames(m, cities) { frame }
        if (m != null && pin != null) {
            Image(
                painterResource(R.drawable.ic_pin), contentDescription = "Pin",
                Modifier.offset {
                    frame
                    val tip = m.projection.toScreenLocation(pin.toLatLng())
                    IntOffset((tip.x - PIN_WIDTH.toPx() / 2).roundToInt(), (tip.y - PIN_HEIGHT.toPx()).roundToInt())
                }.testTag("pinMark").size(PIN_WIDTH, PIN_HEIGHT),
            )
        }
    }
}

private val PIN_WIDTH = 44.dp
private val PIN_HEIGHT = 56.dp

/** Names the biggest cities in view, skipping any that would overlap one already drawn. */
@Composable
private fun CityNames(map: MapLibreMap, cities: Cities, frame: () -> Int) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val ink = MaterialTheme.colorScheme.onSurface
    val style = MaterialTheme.typography.bodySmall.copy(color = ink, fontWeight = FontWeight.Medium)
    Canvas(Modifier.fillMaxSize()) {
        frame()
        val topLeft = map.projection.fromScreenLocation(PointF(0f, 0f))
        val bottomRight = map.projection.fromScreenLocation(PointF(size.width, size.height))
        val lats = bottomRight.latitude..topLeft.latitude
        val lons = topLeft.longitude..bottomRight.longitude
        val placed = mutableListOf<Rect>()
        cities.all.asSequence()
            .filter { it.point.latitude in lats && it.point.longitude in lons }
            .take(60) // Sorted by population, so these are the biggest.
            .forEach { city ->
                val at = map.projection.toScreenLocation(city.point.toLatLng())
                val text = measurer.measure(city.name, style, maxLines = 1)
                val box = Rect(at.x - 6.dp.toPx(), at.y - text.size.height / 2f, at.x + 7.dp.toPx() + text.size.width, at.y + text.size.height / 2f)
                if (box.right > size.width || placed.any { it.overlaps(box.inflate(4.dp.toPx())) }) return@forEach
                placed += box
                drawCircle(ink, 2.5.dp.toPx(), Offset(at.x, at.y))
                drawText(text, topLeft = Offset(at.x + 6.dp.toPx(), box.top))
            }
    }
}

private fun LatLon.toLatLng() = LatLng(latitude, longitude)

private fun Color.css(): String = String.format(java.util.Locale.US, "#%06X", toArgb() and 0xFFFFFF)

/** A MapLibre style that uses only files inside the app. */
private fun outlineStyle(c: MapColors): String {
    fun source(name: String) = """"$name":{"type":"geojson","data":"asset://map_$name.geojson"}"""
    fun fill(name: String, color: Color) =
        """{"id":"$name","type":"fill","source":"$name","paint":{"fill-color":"${color.css()}"}}"""
    fun line(name: String, color: Color, width: Double) =
        """{"id":"$name","type":"line","source":"$name","paint":{"line-color":"${color.css()}","line-width":$width}}"""
    return """{"version":8,"sources":{${listOf("land", "lakes", "borders", "regions").joinToString(",") { source(it) }}},
        "layers":[{"id":"water","type":"background","paint":{"background-color":"${c.water.css()}"}},
        ${fill("land", c.land)},${line("regions", c.region, 1.0)},${fill("lakes", c.water)},${line("borders", c.border, 1.5)}]}"""
}
