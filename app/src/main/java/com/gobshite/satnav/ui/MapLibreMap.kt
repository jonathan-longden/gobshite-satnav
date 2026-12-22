package com.gobshite.satnav.ui

import android.annotation.SuppressLint
import android.location.Location
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gobshite.satnav.roaddata.LatLon
import com.gobshite.satnav.roaddata.SpeedCamera
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.geojson.LineString
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** OpenFreeMap styles (OpenStreetMap data). Free, commercial use allowed, attribution shown by MapLibre. */
object MapStyles {
    /** Liberty: OpenFreeMap's colourful style — green parks, blue water, coloured roads. */
    const val DAY = "https://tiles.openfreemap.org/styles/liberty"
    /** Dark base, recoloured on the phone into Mouthy Maps' neon night look. */
    const val NIGHT = "https://tiles.openfreemap.org/styles/dark"
}

/**
 * Mouthy Maps night look: deep navy land, glowing pink motorways, amber A-roads, purple
 * B-roads, blue water. Works on whatever layers the style has; anything unexpected is left alone.
 */
private fun neonise(style: Style) {
    for (layer in style.layers) runCatching {
        val id = layer.id.lowercase()
        when (layer) {
            is org.maplibre.android.style.layers.BackgroundLayer ->
                layer.setProperties(PropertyFactory.backgroundColor("#0A0F24"))
            is org.maplibre.android.style.layers.FillLayer -> {
                val c = when {
                    layer.sourceLayer == "water" || "water" in id -> "#0B2C57"
                    layer.sourceLayer == "park" || "park" in id || "wood" in id || "grass" in id -> "#0E2B2B"
                    layer.sourceLayer == "building" || "building" in id -> "#1B2046"
                    layer.sourceLayer == "landcover" || layer.sourceLayer == "landuse" -> "#0D1430"
                    else -> null
                }
                if (c != null) layer.setProperties(PropertyFactory.fillColor(c))
            }
            is LineLayer -> when {
                layer.sourceLayer == "waterway" -> layer.setProperties(PropertyFactory.lineColor("#1E5AA0"))
                layer.sourceLayer == "transportation" -> {
                    val c = when {
                        "casing" in id || "outline" in id -> "#05070F"
                        "motorway" in id -> "#FF2E88"
                        "trunk" in id || "primary" in id -> "#FFB000"
                        "secondary" in id || "tertiary" in id -> "#9B6BFF"
                        "rail" in id -> "#2A3358"
                        else -> "#2B4F7A"
                    }
                    layer.setProperties(PropertyFactory.lineColor(c))
                }
            }
            is org.maplibre.android.style.layers.SymbolLayer ->
                layer.setProperties(PropertyFactory.textColor("#D8ECFF"), PropertyFactory.textHaloColor("#0A0F24"))
        }
    }
}

enum class MapCameraMode { FOLLOW, NAVIGATE, OVERVIEW }

private const val ROUTE_SOURCE = "gob-route"
private const val ROUTE_LAYER = "gob-route-layer"
private const val ROUTE_CASING_LAYER = "gob-route-casing"
private const val ALT_SOURCE = "gob-alt-routes"
private const val ALT_LAYER = "gob-alt-layer"
private const val DEST_SOURCE = "gob-dest"
private const val DEST_LAYER = "gob-dest-layer"
private const val CAMERA_SOURCE = "gob-cameras"
private const val CAMERA_LAYER = "gob-cameras-layer"

@SuppressLint("MissingPermission") // Only shown after location permission is granted.
@Composable
fun MapLibreMap(
    modifier: Modifier,
    night: Boolean,
    location: Location?,
    cameras: List<SpeedCamera>,
    recentreToken: Int,
    mainRoute: List<LatLon>? = null,
    altRoutes: List<List<LatLon>> = emptyList(),
    destination: LatLon? = null,
    cameraMode: MapCameraMode = MapCameraMode.FOLLOW,
    onLongPress: (LatLon) -> Unit = {},
) {
    val longPress = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = true
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isAttributionEnabled = true
            m.uiSettings.isLogoEnabled = false // logo isn't required; data attribution (ⓘ) stays
            m.uiSettings.attributionGravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            // Press and hold anywhere to go there.
            m.addOnMapLongClickListener { p ->
                mapView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                longPress.value(LatLon(p.latitude, p.longitude)); true
            }
            map = m
        }
    }

    // (Re)load the style when day/night changes, then re-attach our layers + puck.
    LaunchedEffect(map, night) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (night) MapStyles.NIGHT else MapStyles.DAY)) { loaded ->
            if (night) neonise(loaded)
            loaded.addSource(GeoJsonSource(ALT_SOURCE))
            loaded.addLayer(
                LineLayer(ALT_LAYER, ALT_SOURCE).withProperties(
                    PropertyFactory.lineColor("#3A3F4B"),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineOpacity(0.9f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            loaded.addSource(GeoJsonSource(ROUTE_SOURCE))
            loaded.addLayer(
                // Neon glow under the route line.
                LineLayer(ROUTE_CASING_LAYER, ROUTE_SOURCE).withProperties(
                    PropertyFactory.lineColor("#00E5FF"),
                    PropertyFactory.lineWidth(16f),
                    PropertyFactory.lineBlur(10f),
                    PropertyFactory.lineOpacity(0.35f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            loaded.addLayer(
                LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
                    PropertyFactory.lineColor("#00E5FF"),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            loaded.addSource(GeoJsonSource(DEST_SOURCE))
            loaded.addLayer(
                CircleLayer(DEST_LAYER, DEST_SOURCE).withProperties(
                    PropertyFactory.circleRadius(10f),
                    PropertyFactory.circleColor("#FF2D55"),
                    PropertyFactory.circleStrokeColor("#000000"),
                    PropertyFactory.circleStrokeWidth(3f),
                )
            )
            loaded.addSource(GeoJsonSource(CAMERA_SOURCE))
            loaded.addLayer(
                CircleLayer(CAMERA_LAYER, CAMERA_SOURCE).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor("#FFB300"),
                    PropertyFactory.circleStrokeColor("#000000"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                )
            )
            val lc = m.locationComponent
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, loaded)
                    .useDefaultLocationEngine(false) // we feed it our own fused-location fixes
                    .locationComponentOptions(
                        org.maplibre.android.location.LocationComponentOptions.builder(context)
                            .foregroundTintColor(0xFF00E5FF.toInt())
                            .bearingTintColor(0xFF00E5FF.toInt())
                            .accuracyColor(0xFF00E5FF.toInt())
                            .accuracyAlpha(0.12f)
                            .build()
                    )
                    .build()
            )
            lc.isLocationComponentEnabled = true
            lc.renderMode = RenderMode.GPS
            lc.cameraMode = CameraMode.TRACKING_GPS
            lc.zoomWhileTracking(16.5)
            style = loaded
        }
    }

    LaunchedEffect(style, cameras) {
        val s = style ?: return@LaunchedEffect
        val features = cameras.map { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) }
        s.getSourceAs<GeoJsonSource>(CAMERA_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(style, location) {
        val m = map ?: return@LaunchedEffect
        if (style == null || location == null) return@LaunchedEffect
        if (m.locationComponent.isLocationComponentActivated) {
            m.locationComponent.forceLocationUpdate(location)
        }
    }

    fun line(points: List<LatLon>) = LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })

    LaunchedEffect(style, mainRoute, altRoutes, destination) {
        val st = style ?: return@LaunchedEffect
        st.getSourceAs<GeoJsonSource>(ROUTE_SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(mainRoute?.takeIf { it.size > 1 }?.let { Feature.fromGeometry(line(it)) }))
        )
        st.getSourceAs<GeoJsonSource>(ALT_SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(altRoutes.filter { it.size > 1 }.map { Feature.fromGeometry(line(it)) })
        )
        st.getSourceAs<GeoJsonSource>(DEST_SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(destination?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) }))
        )
    }

    // Camera behaviour: follow (north-ish, flat), navigate (heading-up, tilted) or overview (fit routes).
    LaunchedEffect(style, cameraMode, recentreToken, mainRoute, altRoutes) {
        val m = map ?: return@LaunchedEffect
        if (style == null || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        val lc = m.locationComponent
        // Stop any running overview animation, otherwise it cancels tracking and the map stays zoomed out.
        m.cancelTransitions()
        fun snapTo(zoom: Double, tilt: Double) {
            val loc = location ?: return
            m.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    org.maplibre.android.camera.CameraPosition.Builder()
                        .target(LatLng(loc.latitude, loc.longitude))
                        .zoom(zoom)
                        .tilt(tilt)
                        .bearing(if (tilt > 0 && loc.hasBearing()) loc.bearing.toDouble() else m.cameraPosition.bearing)
                        .build()
                )
            )
        }
        when (cameraMode) {
            MapCameraMode.FOLLOW -> {
                snapTo(16.5, 0.0)
                lc.cameraMode = CameraMode.TRACKING_GPS
                lc.zoomWhileTracking(16.5)
                lc.tiltWhileTracking(0.0)
            }
            MapCameraMode.NAVIGATE -> {
                snapTo(17.0, 45.0)
                lc.cameraMode = CameraMode.TRACKING_GPS
                lc.zoomWhileTracking(17.0)
                lc.tiltWhileTracking(45.0)
            }
            MapCameraMode.OVERVIEW -> {
                lc.cameraMode = CameraMode.NONE
                val all = (listOfNotNull(mainRoute) + altRoutes).flatten()
                if (all.size >= 2) {
                    val b = LatLngBounds.Builder()
                    all.forEach { b.include(LatLng(it.lat, it.lon)) }
                    location?.let { b.include(LatLng(it.latitude, it.longitude)) }
                    runCatching { m.easeCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 120), 800) }
                }
            }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
