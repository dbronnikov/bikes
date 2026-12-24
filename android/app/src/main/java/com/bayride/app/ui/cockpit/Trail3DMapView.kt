package com.bayride.app.ui.cockpit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bayride.app.engine.RouteEngine
import com.bayride.app.model.GhostLiveState
import com.bayride.app.model.LatLon
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.RoutePosition
import com.bayride.app.model.TrailRoute
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.light.Position as LightPosition
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Verified MapLibre GL Android 13.8.0 camera presets.
 * MapLibre 13.8.0 enforces a hard 60.0° pitch maximum (`MapLibreConstants.MAXIMUM_PITCH = 60f`).
 * `Street3D` ("Road POV") balances high tilt (58°), crisp zoom (17.4), and bottom-HUD padding
 * (`bottomPaddingFraction = 0.24`) so the rider puck stays cleanly ABOVE the elevation profile HUD
 * while the road ahead opens toward the horizon.
 */
enum class ChaseCameraPreset(
    val label: String,
    val tilt: Double,
    val zoom: Double,
    val lookAheadMeters: Double,
    val topPaddingFraction: Double,
    val bottomPaddingFraction: Double
) {
    Street3D(
        label = "Road POV",
        tilt = 58.0,
        zoom = 17.0,
        lookAheadMeters = 26.0,
        topPaddingFraction = 0.16,
        bottomPaddingFraction = 0.24
    ),
    LowAero(
        label = "Low Aero",
        tilt = 60.0,
        zoom = 16.8,
        lookAheadMeters = 36.0,
        topPaddingFraction = 0.14,
        bottomPaddingFraction = 0.24
    ),
    Chase3D(
        label = "3D Chase",
        tilt = 54.0,
        zoom = 16.5,
        lookAheadMeters = 45.0,
        topPaddingFraction = 0.12,
        bottomPaddingFraction = 0.22
    ),
    Overview(
        label = "Overview",
        tilt = 20.0,
        zoom = 13.2,
        lookAheadMeters = 0.0,
        topPaddingFraction = 0.10,
        bottomPaddingFraction = 0.18
    );

    fun next(): ChaseCameraPreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class CockpitMapStyle(val label: String) {
    Hybrid("Hybrid"),
    Satellite("Satellite"),
    Standard("Standard");

    fun next(): CockpitMapStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    /**
     * Zero-ongoing-cost MapLibre v8 style JSON combining:
     * - Esri World Imagery / Street basemap
     * - AWS Mapzen Terrarium DEM (`raster-dem`, `maxzoom=15`) + `hillshade` relief shading
     * - Keyless OpenFreeMap vector tiles (`building` layer) + 3D `fill-extrusion` buildings
     * Kept lean (3 sources max) so tile queues stay fast and never starve the basemap.
     */
    fun toStyleJson(isMiniMap: Boolean = false): String {
        if (isMiniMap) {
            return MINI_MAP_STYLE_JSON
        }
        return when (this) {
            Hybrid -> """
                {
                  "version": 8,
                  "sources": {
                    "esri-imagery": {
                      "type": "raster",
                      "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
                      "tileSize": 256,
                      "maxzoom": 17
                    },
                    "aws-terrarium": {
                      "type": "raster-dem",
                      "tiles": ["https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"],
                      "tileSize": 256,
                      "encoding": "terrarium",
                      "maxzoom": 15
                    },
                    "openfreemap": {
                      "type": "vector",
                      "url": "https://tiles.openfreemap.org/planet"
                    }
                  },
                  "layers": [
                    { "id": "bayride-bg", "type": "background", "paint": { "background-color": "#0A0F1C" } },
                    { "id": "imagery", "type": "raster", "source": "esri-imagery" },
                    {
                      "id": "terrain-hillshade",
                      "type": "hillshade",
                      "source": "aws-terrarium",
                      "paint": {
                        "hillshade-exaggeration": 0.55,
                        "hillshade-shadow-color": "#091326",
                        "hillshade-highlight-color": "#FFF6E6",
                        "hillshade-accent-color": "#1E3A5F",
                        "hillshade-illumination-anchor": "map"
                      }
                    },
                    {
                      "id": "buildings-3d",
                      "type": "fill-extrusion",
                      "source": "openfreemap",
                      "source-layer": "building",
                      "minzoom": 15,
                      "filter": ["!=", ["get", "hide_3d"], true],
                      "paint": {
                        "fill-extrusion-color": ["coalesce", ["get", "colour"], "#2C394E"],
                        "fill-extrusion-height": ["coalesce", ["get", "render_height"], 10],
                        "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
                        "fill-extrusion-opacity": 0.72,
                        "fill-extrusion-vertical-gradient": true
                      }
                    }
                  ]
                }
            """.trimIndent()

            Satellite -> """
                {
                  "version": 8,
                  "sources": {
                    "esri-imagery": {
                      "type": "raster",
                      "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
                      "tileSize": 256,
                      "maxzoom": 17
                    },
                    "aws-terrarium": {
                      "type": "raster-dem",
                      "tiles": ["https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"],
                      "tileSize": 256,
                      "encoding": "terrarium",
                      "maxzoom": 15
                    }
                  },
                  "layers": [
                    { "id": "bayride-bg", "type": "background", "paint": { "background-color": "#0A0F1C" } },
                    { "id": "imagery", "type": "raster", "source": "esri-imagery" },
                    {
                      "id": "terrain-hillshade",
                      "type": "hillshade",
                      "source": "aws-terrarium",
                      "paint": {
                        "hillshade-exaggeration": 0.50,
                        "hillshade-shadow-color": "#091326",
                        "hillshade-highlight-color": "#FFF6E6",
                        "hillshade-accent-color": "#1E3A5F",
                        "hillshade-illumination-anchor": "map"
                      }
                    }
                  ]
                }
            """.trimIndent()

            Standard -> """
                {
                  "version": 8,
                  "sources": {
                    "esri-street": {
                      "type": "raster",
                      "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}"],
                      "tileSize": 256,
                      "maxzoom": 17
                    },
                    "aws-terrarium": {
                      "type": "raster-dem",
                      "tiles": ["https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"],
                      "tileSize": 256,
                      "encoding": "terrarium",
                      "maxzoom": 15
                    },
                    "openfreemap": {
                      "type": "vector",
                      "url": "https://tiles.openfreemap.org/planet"
                    }
                  },
                  "layers": [
                    { "id": "bayride-bg", "type": "background", "paint": { "background-color": "#0A0F1C" } },
                    { "id": "street", "type": "raster", "source": "esri-street" },
                    {
                      "id": "terrain-hillshade",
                      "type": "hillshade",
                      "source": "aws-terrarium",
                      "paint": {
                        "hillshade-exaggeration": 0.42,
                        "hillshade-shadow-color": "#162033",
                        "hillshade-highlight-color": "#FFFFFF",
                        "hillshade-accent-color": "#334155",
                        "hillshade-illumination-anchor": "map"
                      }
                    },
                    {
                      "id": "buildings-3d",
                      "type": "fill-extrusion",
                      "source": "openfreemap",
                      "source-layer": "building",
                      "minzoom": 15,
                      "filter": ["!=", ["get", "hide_3d"], true],
                      "paint": {
                        "fill-extrusion-color": ["coalesce", ["get", "colour"], "#94A3B8"],
                        "fill-extrusion-height": ["coalesce", ["get", "render_height"], 10],
                        "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
                        "fill-extrusion-opacity": 0.82,
                        "fill-extrusion-vertical-gradient": true
                      }
                    }
                  ]
                }
            """.trimIndent()
        }
    }

    companion object {
        // Lightweight single-source basemap for compact 196×128dp Mini-Map PiP (z15 loads only 2-4 tiles!)
        private val MINI_MAP_STYLE_JSON: String = """
            {
              "version": 8,
              "sources": {
                "esri-imagery": {
                  "type": "raster",
                  "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
                  "tileSize": 256,
                  "maxzoom": 15
                }
              },
              "layers": [
                { "id": "bayride-bg", "type": "background", "paint": { "background-color": "#0D1526" } },
                { "id": "imagery", "type": "raster", "source": "esri-imagery" }
              ]
            }
        """.trimIndent()
    }
}

private const val ROUTE_SOURCE_ID = "bayride-route-source"
private const val ROUTE_CASING_LAYER_ID = "bayride-route-casing-layer"
private const val ROUTE_LAYER_ID = "bayride-route-layer"
private const val COMPLETED_SOURCE_ID = "bayride-completed-source"
private const val COMPLETED_LAYER_ID = "bayride-completed-layer"
private const val RIDER_SOURCE_ID = "bayride-rider-source"
private const val RIDER_LAYER_ID = "bayride-rider-layer"
private const val RIDER_PUCK_IMAGE_ID = "bayride-rider-puck"
private const val GHOST_SOURCE_ID = "bayride-ghost-source"
private const val GHOST_LAYER_ID = "bayride-ghost-layer"
private const val GHOST_PUCK_IMAGE_ID = "bayride-ghost-puck"

private const val MAPLIBRE_MAX_VALID_PITCH = 60.0

private class TrailMapHolder {
    var map: MapLibreMap? = null
    var appliedStyleKey: String? = null
    var appliedRouteId: String? = null
    var lastCompletedCount: Int = 0
    var lastCompletedDistanceMeters: Double = -1.0
    var styleLoadedAtMs: Long = 0L
    var lastCameraUpdateMs: Long = 0L
    var lastCameraDistanceMeters: Double = Double.NEGATIVE_INFINITY
    var lastHeading: Double = 0.0
    var lastPreset: ChaseCameraPreset? = null
    var lastViewportHeightPx: Int = 0
    var puckBitmap: Bitmap? = null
    var ghostPuckBitmap: Bitmap? = null
}

/**
 * Upgraded MapLibre GL 13.8.0 3D Road-POV & Heading-Up Mini-Map view.
 */
@Composable
fun Trail3DMapView(
    route: TrailRoute,
    position: RoutePosition?,
    completedPoints: List<RoutePoint>,
    cameraPreset: ChaseCameraPreset,
    mapStyle: CockpitMapStyle,
    isMiniMap: Boolean = false,
    ghostState: GhostLiveState? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember { TrailMapHolder() }
    var mapReady by remember { mutableStateOf(false) }
    var styleReady by remember { mutableStateOf(false) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    val mapView = remember(context) {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            getMapAsync { mlMap ->
                holder.map = mlMap
                mlMap.setMaxPitchPreference(MAPLIBRE_MAX_VALID_PITCH)
                mlMap.setTileLodPitchThreshold(50.0)
                mlMap.uiSettings.apply {
                    isCompassEnabled = false
                    isLogoEnabled = false
                    isAttributionEnabled = false
                    isRotateGesturesEnabled = false
                    isScrollGesturesEnabled = false
                    isTiltGesturesEnabled = !isMiniMap
                    isZoomGesturesEnabled = !isMiniMap
                }
                mapReady = true
            }
        }
    }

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
        lifecycleOwner.lifecycle.addObserver(observer)
        when (lifecycleOwner.lifecycle.currentState) {
            Lifecycle.State.STARTED -> mapView.onStart()
            Lifecycle.State.RESUMED -> {
                mapView.onStart()
                mapView.onResume()
            }
            else -> Unit
        }
        val callbacks = object : android.content.ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = Unit

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() {
                mapView.onLowMemory()
            }

            override fun onTrimMemory(level: Int) {
                if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                    mapView.onLowMemory()
                }
            }
        }
        context.applicationContext.registerComponentCallbacks(callbacks)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.applicationContext.unregisterComponentCallbacks(callbacks)
            holder.puckBitmap?.recycle()
            holder.puckBitmap = null
            holder.ghostPuckBitmap?.recycle()
            holder.ghostPuckBitmap = null
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    val styleKey = if (isMiniMap) "minimap" else mapStyle.name

    // Apply style (and attach overlays + directional lighting) whenever map initializes, style changes, or route changes
    LaunchedEffect(mapReady, styleKey, route.id) {
        val mlMap = holder.map ?: return@LaunchedEffect
        val needsStyleReload = holder.appliedStyleKey != styleKey || !styleReady
        val routeChanged = holder.appliedRouteId != route.id

        if (needsStyleReload) {
            styleReady = false
            holder.appliedStyleKey = styleKey
            holder.appliedRouteId = route.id
            holder.lastCompletedCount = 0
            holder.lastCompletedDistanceMeters = -1.0

            val puck = holder.puckBitmap ?: createRiderPuckBitmap(context).also { holder.puckBitmap = it }
            val ghostPuck = holder.ghostPuckBitmap ?: createGhostPuckBitmap(context).also { holder.ghostPuckBitmap = it }
            val routeGeoJson = buildGradeColoredRouteFeatureCollection(route)
            val completedGeoJson = buildCompletedFeatureCollection(completedPoints)
            val riderCoord = position?.coordinate ?: route.startCoordinate
            val riderHeading = position?.headingDegrees ?: route.points.firstOrNull()?.headingDegrees ?: 0.0
            val riderGeoJson = buildRiderFeatureCollection(riderCoord)
            val ghostGeoJson = ghostState?.let { buildRiderFeatureCollection(it.coordinate) }
                ?: FeatureCollection.fromFeatures(emptyArray())

            val styleBuilder = Style.Builder()
                .fromJson(mapStyle.toStyleJson(isMiniMap = isMiniMap))
                .withImage(RIDER_PUCK_IMAGE_ID, puck)
                .withImage(GHOST_PUCK_IMAGE_ID, ghostPuck)
                .withSource(GeoJsonSource(ROUTE_SOURCE_ID, routeGeoJson))
                .withSource(GeoJsonSource(COMPLETED_SOURCE_ID, completedGeoJson))
                .withSource(GeoJsonSource(GHOST_SOURCE_ID, ghostGeoJson))
                .withSource(GeoJsonSource(RIDER_SOURCE_ID, riderGeoJson))
                .withLayer(
                    LineLayer(ROUTE_CASING_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                        PropertyFactory.lineColor("#08101E"),
                        PropertyFactory.lineOpacity(0.80f),
                        PropertyFactory.lineWidth(if (isMiniMap) 7.0f else 9.5f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                    )
                )
                .withLayer(
                    LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                        PropertyFactory.lineColor(Expression.get("color")),
                        PropertyFactory.lineWidth(if (isMiniMap) 4.5f else 6.0f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                    )
                )
                .withLayer(
                    LineLayer(COMPLETED_LAYER_ID, COMPLETED_SOURCE_ID).withProperties(
                        PropertyFactory.lineColor("#00E0FF"),
                        PropertyFactory.lineWidth(if (isMiniMap) 5.5f else 7.5f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                    )
                )
                .withLayer(
                    SymbolLayer(GHOST_LAYER_ID, GHOST_SOURCE_ID).withProperties(
                        PropertyFactory.iconImage(GHOST_PUCK_IMAGE_ID),
                        PropertyFactory.iconSize(if (isMiniMap) 0.78f else 0.96f),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.iconRotate((ghostState?.ghostHeadingDegrees ?: 0.0).toFloat())
                    )
                )
                .withLayer(
                    SymbolLayer(RIDER_LAYER_ID, RIDER_SOURCE_ID).withProperties(
                        PropertyFactory.iconImage(RIDER_PUCK_IMAGE_ID),
                        PropertyFactory.iconSize(if (isMiniMap) 0.80f else 1.0f),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.iconRotate(riderHeading.toFloat())
                    )
                )

            mlMap.setStyle(styleBuilder) { loadedStyle ->
                if (!isMiniMap) {
                    runCatching {
                        loadedStyle.light?.let { light ->
                            light.anchor = Property.ANCHOR_MAP
                            light.setPosition(LightPosition(1.15f, 210f, 38f))
                            light.setColor("#FFEED6")
                            light.intensity = 0.55f
                        }
                    }
                }
                styleReady = true
                val loadedNow = System.currentTimeMillis()
                holder.styleLoadedAtMs = loadedNow
                holder.lastCompletedCount = completedPoints.size
                holder.lastCompletedDistanceMeters = completedPoints.lastOrNull()?.distanceMeters ?: -1.0
                holder.lastHeading = riderHeading
                holder.lastPreset = cameraPreset
                holder.lastViewportHeightPx = viewportHeightPx
                holder.lastCameraDistanceMeters = position?.distanceMeters ?: 0.0
                holder.lastCameraUpdateMs = loadedNow
                val camPos = buildCameraPosition(
                    coord = riderCoord,
                    heading = riderHeading,
                    preset = cameraPreset,
                    isMiniMap = isMiniMap,
                    viewportHeightPx = viewportHeightPx
                )
                mlMap.moveCamera(CameraUpdateFactory.newCameraPosition(camPos))
            }
        } else if (routeChanged) {
            holder.appliedRouteId = route.id
            holder.lastCompletedCount = 0
            holder.lastCompletedDistanceMeters = -1.0
            mlMap.getStyle { style ->
                style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE_ID)
                    ?.setGeoJson(buildGradeColoredRouteFeatureCollection(route))
                style.getSourceAs<GeoJsonSource>(COMPLETED_SOURCE_ID)
                    ?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
                val start = position?.coordinate ?: route.startCoordinate
                val heading = position?.headingDegrees ?: route.points.firstOrNull()?.headingDegrees ?: 0.0
                holder.lastHeading = heading
                holder.lastCameraDistanceMeters = position?.distanceMeters ?: 0.0
                style.getSourceAs<GeoJsonSource>(RIDER_SOURCE_ID)
                    ?.setGeoJson(buildRiderFeatureCollection(start))
                style.getLayerAs<SymbolLayer>(RIDER_LAYER_ID)
                    ?.setProperties(PropertyFactory.iconRotate(heading.toFloat()))
                val camPos = buildCameraPosition(
                    coord = start,
                    heading = heading,
                    preset = cameraPreset,
                    isMiniMap = isMiniMap,
                    viewportHeightPx = viewportHeightPx
                )
                mlMap.moveCamera(CameraUpdateFactory.newCameraPosition(camPos))
            }
        }
    }

    LaunchedEffect(ghostState, styleReady) {
        val mlMap = holder.map ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        mlMap.getStyle { style ->
            val src = style.getSourceAs<GeoJsonSource>(GHOST_SOURCE_ID) ?: return@getStyle
            if (ghostState == null) {
                src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            } else {
                src.setGeoJson(buildRiderFeatureCollection(ghostState.coordinate))
                style.getLayerAs<SymbolLayer>(GHOST_LAYER_ID)
                    ?.setProperties(PropertyFactory.iconRotate(ghostState.ghostHeadingDegrees.toFloat()))
            }
        }
    }

    // Update rider puck, completed cyan track, and tile-friendly chase camera on telemetry changes.
    // Using throttled `moveCamera` (instead of overlapping 80ms `easeCamera` bursts) prevents MapLibre
    // Native from cancelling in-flight HTTP tile requests on every physics tick.
    LaunchedEffect(position, completedPoints.size, cameraPreset, viewportHeightPx, styleReady) {
        val mlMap = holder.map ?: return@LaunchedEffect
        val pos = position ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect

        mlMap.getStyle { style ->
            style.getSourceAs<GeoJsonSource>(RIDER_SOURCE_ID)
                ?.setGeoJson(buildRiderFeatureCollection(pos.coordinate))
            style.getLayerAs<SymbolLayer>(RIDER_LAYER_ID)
                ?.setProperties(PropertyFactory.iconRotate(pos.headingDegrees.toFloat()))

            if (completedPoints.size >= 2) {
                val latestDist = completedPoints.last().distanceMeters
                if (completedPoints.size != holder.lastCompletedCount ||
                    abs(latestDist - holder.lastCompletedDistanceMeters) >= 4.0
                ) {
                    holder.lastCompletedCount = completedPoints.size
                    holder.lastCompletedDistanceMeters = latestDist
                    style.getSourceAs<GeoJsonSource>(COMPLETED_SOURCE_ID)
                        ?.setGeoJson(buildCompletedFeatureCollection(completedPoints))
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        val presetChanged = holder.lastPreset != cameraPreset
        val sizeChanged = abs(holder.lastViewportHeightPx - viewportHeightPx) > 20
        // Let MapLibre finish painting its initial viewport tile batch undisturbed after style load
        val initialTileWarmupDone = (nowMs - holder.styleLoadedAtMs) >= 2200L
        val minIntervalMs = if (isMiniMap) 1200L else 600L
        val distDelta = abs(pos.distanceMeters - holder.lastCameraDistanceMeters)
        val headingDelta = abs(RouteEngine.angularDeltaDegrees(holder.lastHeading, pos.headingDegrees))
        val movedEnough = distDelta >= (if (isMiniMap) 8.0 else 4.0) || headingDelta >= 3.0

        if (presetChanged || sizeChanged || (initialTileWarmupDone && nowMs - holder.lastCameraUpdateMs >= minIntervalMs && movedEnough)) {
            holder.lastCameraUpdateMs = nowMs
            holder.lastPreset = cameraPreset
            holder.lastViewportHeightPx = viewportHeightPx
            holder.lastCameraDistanceMeters = pos.distanceMeters

            val smoothHeading = interpolateHeading(
                from = holder.lastHeading,
                to = pos.headingDegrees,
                fraction = if (presetChanged || sizeChanged) 1.0 else 0.35
            )
            holder.lastHeading = smoothHeading

            val camPos = buildCameraPosition(
                coord = pos.coordinate,
                heading = smoothHeading,
                preset = cameraPreset,
                isMiniMap = isMiniMap,
                viewportHeightPx = viewportHeightPx
            )
            mlMap.moveCamera(CameraUpdateFactory.newCameraPosition(camPos))
        }
    }

    Box(
        modifier = modifier.onSizeChanged { sz ->
            viewportHeightPx = sz.height
        }
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // Pitch-reactive atmospheric sky & horizon haze scrim (compensates for MapLibre 13.8.0 lacking native sky/fog)
        if (!isMiniMap && cameraPreset != ChaseCameraPreset.Overview) {
            val hazeHeightFraction = if (cameraPreset == ChaseCameraPreset.Street3D) 0.24f else 0.16f
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .fillMaxSize(fraction = hazeHeightFraction)
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xFF0A192F).copy(alpha = 0.78f),
                            0.42f to Color(0xFF1F4068).copy(alpha = 0.42f),
                            0.78f to Color(0xFF6B9AC4).copy(alpha = 0.18f),
                            1.0f to Color.Transparent
                        )
                    )
            )
        }
    }
}

private fun buildCameraPosition(
    coord: LatLon,
    heading: Double,
    preset: ChaseCameraPreset,
    isMiniMap: Boolean,
    viewportHeightPx: Int
): CameraPosition {
    val tilt = if (isMiniMap) 35.0 else preset.tilt.coerceIn(0.0, MAPLIBRE_MAX_VALID_PITCH)
    val zoom = if (isMiniMap) 15.1 else preset.zoom
    val lookAhead = if (isMiniMap) 14.0 else preset.lookAheadMeters
    val target = offsetCoordinate(coord, lookAhead, heading)
    val builder = CameraPosition.Builder()
        .target(LatLng(target.latitude, target.longitude))
        .zoom(zoom)
        .tilt(tilt)
        .bearing(heading)

    if (viewportHeightPx > 0) {
        if (isMiniMap) {
            builder.padding(0.0, 0.0, 0.0, viewportHeightPx * 0.08)
        } else {
            val topPad = viewportHeightPx * preset.topPaddingFraction
            val bottomPad = viewportHeightPx * preset.bottomPaddingFraction
            builder.padding(0.0, topPad, 0.0, bottomPad)
        }
    } else {
        builder.padding(0.0, 0.0, 0.0, 0.0)
    }
    return builder.build()
}

private fun buildGradeColoredRouteFeatureCollection(route: TrailRoute): FeatureCollection {
    val pts = route.points
    if (pts.size < 2) return FeatureCollection.fromFeatures(emptyArray())

    // Merge consecutive segments sharing the same grade color into continuous multi-vertex
    // LineStrings (overlapping shared endpoint for zero gaps) while preserving every single vertex.
    val features = ArrayList<Feature>()
    var runColor = String.format(Locale.US, "#%06X", TrailRoute.gradeColorArgb(pts[0].gradePercent) and 0xFFFFFFL)
    var runCoords = mutableListOf(
        Point.fromLngLat(pts[0].longitude, pts[0].latitude),
        Point.fromLngLat(pts[1].longitude, pts[1].latitude)
    )

    for (i in 1 until pts.size - 1) {
        val segColor = String.format(Locale.US, "#%06X", TrailRoute.gradeColorArgb(pts[i].gradePercent) and 0xFFFFFFL)
        val nextPt = Point.fromLngLat(pts[i + 1].longitude, pts[i + 1].latitude)
        if (segColor == runColor) {
            runCoords.add(nextPt)
        } else {
            val feature = Feature.fromGeometry(LineString.fromLngLats(runCoords))
            feature.addStringProperty("color", runColor)
            features.add(feature)

            val sharedStart = runCoords.last()
            runColor = segColor
            runCoords = mutableListOf(sharedStart, nextPt)
        }
    }

    val lastFeature = Feature.fromGeometry(LineString.fromLngLats(runCoords))
    lastFeature.addStringProperty("color", runColor)
    features.add(lastFeature)
    return FeatureCollection.fromFeatures(features)
}

private fun buildCompletedFeatureCollection(completedPoints: List<RoutePoint>): FeatureCollection {
    if (completedPoints.size < 2) return FeatureCollection.fromFeatures(emptyArray())
    val coords = completedPoints.map { Point.fromLngLat(it.longitude, it.latitude) }
    val feature = Feature.fromGeometry(LineString.fromLngLats(coords))
    return FeatureCollection.fromFeature(feature)
}

private fun buildRiderFeatureCollection(coord: LatLon): FeatureCollection {
    val point = Point.fromLngLat(coord.longitude, coord.latitude)
    return FeatureCollection.fromFeature(Feature.fromGeometry(point))
}

private fun interpolateHeading(from: Double, to: Double, fraction: Double): Double {
    var diff = ((to - from + 540.0) % 360.0) - 180.0
    if (diff < -180.0) diff += 360.0
    return (from + diff * fraction + 360.0) % 360.0
}

private fun offsetCoordinate(
    from: LatLon,
    distanceMeters: Double,
    bearingDegrees: Double
): LatLon {
    if (distanceMeters <= 0.1) return from
    val angular = distanceMeters / 6_371_000.0
    val bearing = bearingDegrees * PI / 180.0
    val lat1 = from.latitude * PI / 180.0
    val lon1 = from.longitude * PI / 180.0
    val lat2 = asin(sin(lat1) * cos(angular) + cos(lat1) * sin(angular) * cos(bearing))
    val lon2 = lon1 + atan2(
        sin(bearing) * sin(angular) * cos(lat1),
        cos(angular) - sin(lat1) * sin(lat2)
    )
    return LatLon(latitude = lat2 * 180.0 / PI, longitude = lon2 * 180.0 / PI)
}

private fun createRiderPuckBitmap(context: Context): Bitmap {
    val density = context.resources.displayMetrics.density
    val sizePx = (48f * density).toInt().coerceAtLeast(48)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val c = sizePx / 2f

    // Glowing cyan outer halo
    val haloFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(72, 0, 217, 255)
        style = Paint.Style.FILL
    }
    val haloStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(218, 0, 230, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    val haloR = 18f * density
    canvas.drawCircle(c, c, haloR, haloFill)
    canvas.drawCircle(c, c, haloR, haloStroke)

    // Solid cyan dot with white border
    val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(0, 212, 255)
        style = Paint.Style.FILL
    }
    val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    val dotR = 10.5f * density
    canvas.drawCircle(c, c, dotR, dotFill)
    canvas.drawCircle(c, c, dotR, dotStroke)

    // Forward-pointing white triangle arrow
    val arrow = Path().apply {
        moveTo(c, 1.5f * density)
        lineTo(c + 5.2f * density, 11.5f * density)
        lineTo(c - 5.2f * density, 11.5f * density)
        close()
    }
    val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    canvas.drawPath(arrow, arrowPaint)

    return bmp
}

private fun createGhostPuckBitmap(context: Context): Bitmap {
    val density = context.resources.displayMetrics.density
    val sizePx = (44f * density).toInt().coerceAtLeast(44)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val c = sizePx / 2f

    // Glowing purple/amber outer halo
    val haloFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(85, 184, 31, 235)
        style = Paint.Style.FILL
    }
    val haloStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(230, 255, 159, 36)
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
    }
    val haloR = 16.5f * density
    canvas.drawCircle(c, c, haloR, haloFill)
    canvas.drawCircle(c, c, haloR, haloStroke)

    // Solid purple core with crisp white border
    val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(184, 31, 235)
        style = Paint.Style.FILL
    }
    val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
    }
    val dotR = 9.5f * density
    canvas.drawCircle(c, c, dotR, dotFill)
    canvas.drawCircle(c, c, dotR, dotStroke)

    // Forward-pointing amber chevron arrow
    val arrow = Path().apply {
        moveTo(c, 2.0f * density)
        lineTo(c + 4.8f * density, 10.5f * density)
        lineTo(c - 4.8f * density, 10.5f * density)
        close()
    }
    val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(255, 199, 41)
        style = Paint.Style.FILL
    }
    canvas.drawPath(arrow, arrowPaint)

    return bmp
}
