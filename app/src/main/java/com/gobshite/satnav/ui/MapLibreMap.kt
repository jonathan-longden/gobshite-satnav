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
import com.gobshite.satnav.roaddata.SpeedCamera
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
    const val DAY = "https://tiles.openfreemap.org/styles/liberty"
    const val NIGHT = "https://tiles.openfreemap.org/styles/dark"
}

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
) {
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
            m.uiSettings.isLogoEnabled = true
            map = m
        }
    }

    // (Re)load the style when day/night changes, then re-attach our layers + puck.
    LaunchedEffect(map, night) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (night) MapStyles.NIGHT else MapStyles.DAY)) { loaded ->
            loaded.addSource(GeoJsonSource(CAMERA_SOURCE))
            loaded.addLayer(
                CircleLayer(CAMERA_LAYER, CAMERA_SOURCE).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor("#FFC72C"),
                    PropertyFactory.circleStrokeColor("#000000"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                )
            )
            val lc = m.locationComponent
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, loaded)
                    .useDefaultLocationEngine(false) // we feed it our own fused-location fixes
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

    LaunchedEffect(style, recentreToken) {
        val m = map ?: return@LaunchedEffect
        if (style == null || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
        m.locationComponent.zoomWhileTracking(16.5)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
