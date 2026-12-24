package com.bayride.app.ui.screens

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bayride.app.model.TelemetrySample
import com.bayride.app.model.TrailRoute
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.max
import kotlin.math.min

private const val ROUTES_SOURCE_ID = "bayride-routes-source"
private const val ROUTES_LINE_LAYER_ID = "bayride-routes-line-layer"
private const val ROUTE_PINS_SOURCE_ID = "bayride-route-pins-source"
private const val ROUTE_PINS_LAYER_ID = "bayride-route-pins-layer"
private const val ROUTE_PINS_CENTER_LAYER_ID = "bayride-route-pins-center-layer"

private const val MINI_ROUTE_SOURCE_ID = "bayride-mini-route-source"
private const val MINI_ROUTE_LINE_LAYER_ID = "bayride-mini-route-line-layer"
private const val MINI_ROUTE_ENDPOINTS_SOURCE_ID = "bayride-mini-endpoints-source"
private const val MINI_ROUTE_ENDPOINTS_LAYER_ID = "bayride-mini-endpoints-layer"

private const val PROP_ROUTE_ID = "routeId"
private const val PROP_COLOR = "color"

internal const val ESRI_HYBRID_STYLE_JSON: String = """
{
  "version": 8,
  "name": "BayRide Esri Hybrid",
  "sources": {
    "esri-imagery": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "Esri, Maxar, Earthstar Geographics"
    },
    "esri-transportation": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 19
    },
    "esri-boundaries": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 19
    }
  },
  "layers": [
    {
      "id": "bayride-bg",
      "type": "background",
      "paint": {
        "background-color": "#0A0F1C"
      }
    },
    {
      "id": "esri-imagery-layer",
      "type": "raster",
      "source": "esri-imagery",
      "minzoom": 0,
      "maxzoom": 22
    },
    {
      "id": "esri-transportation-layer",
      "type": "raster",
      "source": "esri-transportation",
      "minzoom": 0,
      "maxzoom": 22
    },
    {
      "id": "esri-boundaries-layer",
      "type": "raster",
      "source": "esri-boundaries",
      "minzoom": 0,
      "maxzoom": 22
    }
  ]
}
"""

private val DEFAULT_BAY_AREA_CENTER = LatLng(37.64, -122.24)
private const val DEFAULT_BAY_AREA_ZOOM = 8.4

@SuppressLint("ClickableViewAccessibility")
@Composable
fun BayAreaOverviewMap(
    routes: List<TrailRoute>,
    selectedRegionKey: String,
    onRouteTap: (TrailRoute) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tapRadiusPx = remember(density) { with(density) { 24f * this.density } }

    val latestRoutes by rememberUpdatedState(routes)
    val latestOnRouteTap by rememberUpdatedState(onRouteTap)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var lastFittedKey by remember { mutableStateOf<String?>(null) }

    val mapView = remember {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .attributionEnabled(false)
            .logoEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    BindMapViewLifecycle(mapView)

    DisposableEffect(mapView) {
        val clickListener = MapLibreMap.OnMapClickListener { latLng ->
            val map = mapLibreRef ?: return@OnMapClickListener false
            val screenPoint: PointF = map.projection.toScreenLocation(latLng)
            val tapRect = RectF(
                screenPoint.x - tapRadiusPx,
                screenPoint.y - tapRadiusPx,
                screenPoint.x + tapRadiusPx,
                screenPoint.y + tapRadiusPx
            )
            val hitPin = map.queryRenderedFeatures(tapRect, ROUTE_PINS_LAYER_ID)
            val hitLine = if (hitPin.isEmpty()) {
                map.queryRenderedFeatures(tapRect, ROUTES_LINE_LAYER_ID)
            } else {
                emptyList()
            }
            val feature = hitPin.firstOrNull() ?: hitLine.firstOrNull()
            val routeId = feature?.getStringProperty(PROP_ROUTE_ID)
            if (routeId != null) {
                val matched = latestRoutes.firstOrNull { it.id == routeId }
                if (matched != null) {
                    latestOnRouteTap(matched)
                    return@OnMapClickListener true
                }
            }
            false
        }

        mapView.getMapAsync { map ->
            mapLibreRef = map
            map.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(DEFAULT_BAY_AREA_CENTER)
                        .zoom(DEFAULT_BAY_AREA_ZOOM)
                        .build()
                )
            )
            map.addOnMapClickListener(clickListener)
            map.setStyle(Style.Builder().fromJson(ESRI_HYBRID_STYLE_JSON)) { style ->
                if (style.getSource(ROUTES_SOURCE_ID) == null) {
                    style.addSource(GeoJsonSource(ROUTES_SOURCE_ID, buildRoutesLineCollection(latestRoutes)))
                }
                if (style.getLayer(ROUTES_LINE_LAYER_ID) == null) {
                    style.addLayer(
                        LineLayer(ROUTES_LINE_LAYER_ID, ROUTES_SOURCE_ID).withProperties(
                            PropertyFactory.lineColor(Expression.get(PROP_COLOR)),
                            PropertyFactory.lineWidth(3.5f),
                            PropertyFactory.lineOpacity(0.92f),
                            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                        )
                    )
                }
                if (style.getSource(ROUTE_PINS_SOURCE_ID) == null) {
                    style.addSource(GeoJsonSource(ROUTE_PINS_SOURCE_ID, buildRoutePinsCollection(latestRoutes)))
                }
                if (style.getLayer(ROUTE_PINS_LAYER_ID) == null) {
                    style.addLayer(
                        CircleLayer(ROUTE_PINS_LAYER_ID, ROUTE_PINS_SOURCE_ID).withProperties(
                            PropertyFactory.circleRadius(8.0f),
                            PropertyFactory.circleColor(Expression.get(PROP_COLOR)),
                            PropertyFactory.circleStrokeWidth(2.0f),
                            PropertyFactory.circleStrokeColor("#0A0F1C")
                        )
                    )
                }
                if (style.getLayer(ROUTE_PINS_CENTER_LAYER_ID) == null) {
                    style.addLayer(
                        CircleLayer(ROUTE_PINS_CENTER_LAYER_ID, ROUTE_PINS_SOURCE_ID).withProperties(
                            PropertyFactory.circleRadius(2.6f),
                            PropertyFactory.circleColor("#0A0F1C")
                        )
                    )
                }
                styleReady = true
            }
        }

        onDispose {
            mapLibreRef?.removeOnMapClickListener(clickListener)
            mapLibreRef = null
            styleReady = false
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val map = mapLibreRef ?: return@AndroidView
            if (!styleReady) return@AndroidView
            val style = map.style ?: return@AndroidView

            (style.getSource(ROUTES_SOURCE_ID) as? GeoJsonSource)?.setGeoJson(
                buildRoutesLineCollection(routes)
            )
            (style.getSource(ROUTE_PINS_SOURCE_ID) as? GeoJsonSource)?.setGeoJson(
                buildRoutePinsCollection(routes)
            )

            val fitKey = "$selectedRegionKey:${routes.size}:${routes.firstOrNull()?.id.orEmpty()}"
            if (lastFittedKey != fitKey) {
                val isInitialFit = lastFittedKey == null
                lastFittedKey = fitKey
                view.post {
                    val shouldAnimate = !isInitialFit && view.width > 0 && view.height > 0
                    fitCameraToRoutes(map, routes, animate = shouldAnimate)
                }
            }
        }
    )
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun RideRouteMiniMap(
    samples: List<TelemetrySample>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestSamples by rememberUpdatedState(samples)
    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val mapView = remember {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .attributionEnabled(false)
            .logoEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    BindMapViewLifecycle(mapView)

    DisposableEffect(mapView) {
        mapView.getMapAsync { map ->
            mapLibreRef = map
            map.setStyle(Style.Builder().fromJson(ESRI_HYBRID_STYLE_JSON)) { style ->
                if (style.getSource(MINI_ROUTE_SOURCE_ID) == null) {
                    style.addSource(GeoJsonSource(MINI_ROUTE_SOURCE_ID, buildSamplesLineCollection(latestSamples)))
                }
                if (style.getLayer(MINI_ROUTE_LINE_LAYER_ID) == null) {
                    style.addLayer(
                        LineLayer(MINI_ROUTE_LINE_LAYER_ID, MINI_ROUTE_SOURCE_ID).withProperties(
                            PropertyFactory.lineColor("#00D4FF"),
                            PropertyFactory.lineWidth(4.0f),
                            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                        )
                    )
                }
                if (style.getSource(MINI_ROUTE_ENDPOINTS_SOURCE_ID) == null) {
                    style.addSource(GeoJsonSource(MINI_ROUTE_ENDPOINTS_SOURCE_ID, buildSampleEndpointsCollection(latestSamples)))
                }
                if (style.getLayer(MINI_ROUTE_ENDPOINTS_LAYER_ID) == null) {
                    style.addLayer(
                        CircleLayer(MINI_ROUTE_ENDPOINTS_LAYER_ID, MINI_ROUTE_ENDPOINTS_SOURCE_ID).withProperties(
                            PropertyFactory.circleRadius(6.0f),
                            PropertyFactory.circleColor(Expression.get(PROP_COLOR)),
                            PropertyFactory.circleStrokeWidth(2.0f),
                            PropertyFactory.circleStrokeColor("#0A0F1C")
                        )
                    )
                }
                styleReady = true
            }
        }
        onDispose {
            mapLibreRef = null
            styleReady = false
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val map = mapLibreRef ?: return@AndroidView
            if (!styleReady) return@AndroidView
            val style = map.style ?: return@AndroidView

            (style.getSource(MINI_ROUTE_SOURCE_ID) as? GeoJsonSource)?.setGeoJson(
                buildSamplesLineCollection(samples)
            )
            (style.getSource(MINI_ROUTE_ENDPOINTS_SOURCE_ID) as? GeoJsonSource)?.setGeoJson(
                buildSampleEndpointsCollection(samples)
            )

            view.post {
                fitCameraToSamples(map, samples)
            }
        }
    )
}

@Composable
private fun BindMapViewLifecycle(mapView: MapView) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() {
                mapView.onLowMemory()
            }

            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                    mapView.onLowMemory()
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        context.applicationContext.registerComponentCallbacks(callbacks)

        // Ensure map view matches the current lifecycle state if created while already resumed.
        when (lifecycleOwner.lifecycle.currentState) {
            Lifecycle.State.STARTED -> mapView.onStart()
            Lifecycle.State.RESUMED -> {
                mapView.onStart()
                mapView.onResume()
            }
            else -> Unit
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.applicationContext.unregisterComponentCallbacks(callbacks)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
}

private fun fitCameraToRoutes(
    map: MapLibreMap,
    routes: List<TrailRoute>,
    animate: Boolean
) {
    if (routes.isEmpty()) {
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(DEFAULT_BAY_AREA_CENTER)
                .zoom(DEFAULT_BAY_AREA_ZOOM)
                .build()
        )
        if (animate) map.animateCamera(update, 450) else map.moveCamera(update)
        return
    }

    var minLat = 90.0
    var maxLat = -90.0
    var minLon = 180.0
    var maxLon = -180.0
    var hasPoints = false

    for (route in routes) {
        for (p in route.points) {
            hasPoints = true
            minLat = min(minLat, p.latitude)
            maxLat = max(maxLat, p.latitude)
            minLon = min(minLon, p.longitude)
            maxLon = max(maxLon, p.longitude)
        }
    }

    if (!hasPoints) return

    val latDelta = max(maxLat - minLat, 0.01)
    val lonDelta = max(maxLon - minLon, 0.01)
    val bounds = LatLngBounds.Builder()
        .include(LatLng(minLat - latDelta * 0.14, minLon - lonDelta * 0.14))
        .include(LatLng(maxLat + latDelta * 0.14, maxLon + lonDelta * 0.14))
        .build()

    val update = CameraUpdateFactory.newLatLngBounds(bounds, 64)
    if (animate) map.animateCamera(update, 450) else map.moveCamera(update)
}

private fun fitCameraToSamples(map: MapLibreMap, samples: List<TelemetrySample>) {
    if (samples.size < 2) return
    var minLat = 90.0
    var maxLat = -90.0
    var minLon = 180.0
    var maxLon = -180.0
    for (s in samples) {
        minLat = min(minLat, s.latitude)
        maxLat = max(maxLat, s.latitude)
        minLon = min(minLon, s.longitude)
        maxLon = max(maxLon, s.longitude)
    }
    if (maxLat - minLat < 0.0002 && maxLon - minLon < 0.0002) {
        map.moveCamera(
            CameraUpdateFactory.newLatLngZoom(
                LatLng((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0),
                14.0
            )
        )
        return
    }
    val bounds = LatLngBounds.Builder()
        .include(LatLng(minLat, minLon))
        .include(LatLng(maxLat, maxLon))
        .build()
    map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 48))
}

private fun buildRoutesLineCollection(routes: List<TrailRoute>): FeatureCollection {
    val features = routes.mapNotNull { route ->
        if (route.points.size < 2) return@mapNotNull null
        val step = max(1, route.points.size / 400)
        val coords = ArrayList<Point>(route.points.size / step + 2)
        var i = 0
        while (i < route.points.size) {
            val p = route.points[i]
            coords.add(Point.fromLngLat(p.longitude, p.latitude))
            i += step
        }
        val last = route.points.last()
        val lastPoint = Point.fromLngLat(last.longitude, last.latitude)
        if (coords.lastOrNull() != lastPoint) coords.add(lastPoint)
        Feature.fromGeometry(LineString.fromLngLats(coords)).apply {
            addStringProperty(PROP_ROUTE_ID, route.id)
            addStringProperty(PROP_COLOR, argbToHex(route.difficulty.colorArgb))
        }
    }
    return FeatureCollection.fromFeatures(features)
}

private fun buildRoutePinsCollection(routes: List<TrailRoute>): FeatureCollection {
    val features = routes.map { route ->
        val start = route.startCoordinate
        Feature.fromGeometry(Point.fromLngLat(start.longitude, start.latitude)).apply {
            addStringProperty(PROP_ROUTE_ID, route.id)
            addStringProperty(PROP_COLOR, argbToHex(route.difficulty.colorArgb))
        }
    }
    return FeatureCollection.fromFeatures(features)
}

private fun buildSamplesLineCollection(samples: List<TelemetrySample>): FeatureCollection {
    if (samples.size < 2) return FeatureCollection.fromFeatures(emptyList())
    val step = max(1, samples.size / 400)
    val coords = ArrayList<Point>(samples.size / step + 2)
    var i = 0
    while (i < samples.size) {
        val s = samples[i]
        coords.add(Point.fromLngLat(s.longitude, s.latitude))
        i += step
    }
    val last = samples.last()
    val lastPt = Point.fromLngLat(last.longitude, last.latitude)
    if (coords.lastOrNull() != lastPt) coords.add(lastPt)
    return FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(coords)))
}

private fun buildSampleEndpointsCollection(samples: List<TelemetrySample>): FeatureCollection {
    if (samples.isEmpty()) return FeatureCollection.fromFeatures(emptyList())
    val first = samples.first()
    val last = samples.last()
    val list = mutableListOf(
        Feature.fromGeometry(Point.fromLngLat(first.longitude, first.latitude)).apply {
            addStringProperty(PROP_COLOR, "#38D97A")
        }
    )
    if (samples.size >= 2) {
        list.add(
            Feature.fromGeometry(Point.fromLngLat(last.longitude, last.latitude)).apply {
                addStringProperty(PROP_COLOR, "#FF4F8B")
            }
        )
    }
    return FeatureCollection.fromFeatures(list)
}

private fun argbToHex(argb: Long): String = String.format("#%06X", argb and 0xFFFFFFL)
