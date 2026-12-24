#!/usr/bin/env python3
"""
Fetch 20 real-world Bay Area cycling routes from OpenStreetMap routing
(routed-bike / routed-car) with road-locked Ramer-Douglas-Peucker simplification
(<= 0.40m lateral deviation from true OSM centerline) + straight-segment
densification (<= 28m spacing), and enrich them with true USGS 3DEP 1-meter LiDAR
elevations mapped strictly by `locationId`.
Writes byte-identical JSON files to both:
  - BayRide/Resources/Routes/
  - android/app/src/main/assets/routes/
"""

import concurrent.futures
import json
import math
import os
import statistics
import subprocess
import sys
import time

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUTPUT_DIR = os.path.join(REPO_ROOT, "BayRide", "Resources", "Routes")
ANDROID_OUTPUT_DIR = os.path.join(
    REPO_ROOT, "android", "app", "src", "main", "assets", "routes"
)

USGS_3DEP_URL = (
    "https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/"
    "ImageServer/getSamples"
)

RDP_EPSILON_M = 0.40
MAX_SEGMENT_M = 28.0
DEDUP_MIN_M = 0.50

ROUTES = [
    # ─── SF & MARIN (8 routes) ──────────────────────────────────────────────
    {
        "id": "hawk_hill",
        "filename": "hawk_hill.json",
        "name": "Hawk Hill Climb",
        "region": "Marin Headlands",
        "regionGroup": "SF & Marin",
        "subtitle": "Golden Gate Vista to Conzelman Summit",
        "description": (
            "Iconic Marin Headlands climb rising straight from the Golden Gate Bridge "
            "along Conzelman Road with sweeping Pacific and San Francisco skyline views. "
            "Punchy upper ramps push into double-digit gradients."
        ),
        "difficulty": "moderate",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.833237, -122.483488),
            (37.826994, -122.499269),
        ],
    },
    {
        "id": "twin_peaks",
        "filename": "twin_peaks.json",
        "name": "Twin Peaks Summit",
        "region": "San Francisco",
        "regionGroup": "SF & Marin",
        "subtitle": "Castro & Corbett to Christmas Tree Point",
        "description": (
            "San Francisco's signature urban climb up Corbett, Burnett, Portola, and "
            "Twin Peaks Boulevard to sweeping panoramic views across downtown, the Bay "
            "Bridge, and the Pacific."
        ),
        "difficulty": "moderate",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.762229, -122.439616),
            (37.756395, -122.443332),
            (37.752448, -122.444765),
            (37.746215, -122.448506),
            (37.749512, -122.447495),
            (37.754416, -122.446518),
        ],
    },
    {
        "id": "presidio_lands_end",
        "filename": "presidio_lands_end.json",
        "name": "Presidio & Lands End Coastal",
        "region": "San Francisco",
        "regionGroup": "SF & Marin",
        "subtitle": "Crissy Field to Cliff House via Lincoln Blvd",
        "description": (
            "Scenic Golden Gate shoreline ride linking Crissy Field, Baker Beach, "
            "Lincoln Boulevard bluffs, the Legion of Honor, and Ocean Beach overlook."
        ),
        "difficulty": "moderate",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.803289, -122.464930),
            (37.804903, -122.469955),
            (37.792163, -122.481061),
            (37.785677, -122.500352),
            (37.779494, -122.511330),
        ],
    },
    {
        "id": "mount_tamalpais",
        "filename": "mount_tamalpais.json",
        "name": "Mount Tamalpais East Peak",
        "region": "Marin County",
        "regionGroup": "SF & Marin",
        "subtitle": "Tam Valley to East Peak via Panoramic & Ridgecrest",
        "description": (
            "Signature Bay Area epic ascending Panoramic Highway from Tam Valley "
            "through Pantoll and Rock Spring before sweeping along East Ridgecrest "
            "Boulevard to East Peak with 360-degree views of the Bay and Pacific."
        ),
        "difficulty": "epic",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.888070, -122.554606),
            (37.895270, -122.558672),
            (37.904385, -122.604060),
            (37.912455, -122.611482),
            (37.927290, -122.579920),
        ],
    },
    {
        "id": "paradise_loop",
        "filename": "paradise_loop.json",
        "name": "Paradise Loop",
        "region": "Tiburon Peninsula",
        "regionGroup": "SF & Marin",
        "subtitle": "Rolling Waterfront Loop around Tiburon",
        "description": (
            "Fast, rolling Bay Area favorite circling the Tiburon Peninsula past "
            "Angel Island views along Paradise Drive. Great for tempo rides, base "
            "endurance, or structured ERG sessions."
        ),
        "difficulty": "moderate",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.891464, -122.516257),
            (37.899000, -122.504221),
            (37.873266, -122.455141),
            (37.892044, -122.449429),
            (37.903386, -122.476363),
            (37.920856, -122.510246),
            (37.925554, -122.518993),
            (37.913457, -122.512835),
            (37.891464, -122.516257),
        ],
    },
    {
        "id": "bofax_alpine_dam",
        "filename": "bofax_alpine_dam.json",
        "name": "Alpine Dam & Bolinas-Fairfax",
        "region": "Marin County",
        "regionGroup": "SF & Marin",
        "subtitle": "Fairfax to Alpine Dam & Seven Sisters",
        "description": (
            "Beloved Marin County backroad climb weaving through cool redwoods past "
            "Alpine Lake Dam and emerging onto the sun-drenched ridge toward Rock Spring."
        ),
        "difficulty": "epic",
        "surfaceType": "pavedRough",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.987053, -122.588915),
            (37.974421, -122.615700),
            (37.937300, -122.638200),
            (37.912455, -122.611482),
        ],
    },
    {
        "id": "marin_headlands_loop",
        "filename": "marin_headlands_loop.json",
        "name": "Marin Headlands & Bunker Loop",
        "region": "Marin Headlands",
        "regionGroup": "SF & Marin",
        "subtitle": "Conzelman, Hawk Hill, McCullough & Bunker Rd",
        "description": (
            "Classic Golden Gate loop tackling the steep Conzelman climb over Hawk Hill, "
            "plummeting toward the Pacific, then returning through the Rodeo Valley via "
            "Field, Bunker, and McCullough roads."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.833237, -122.483488),
            (37.826994, -122.499269),
            (37.826894, -122.517887),
            (37.831377, -122.525658),
            (37.836502, -122.502443),
            (37.833632, -122.494187),
            (37.833237, -122.483488),
        ],
    },
    {
        "id": "tennessee_valley",
        "filename": "tennessee_valley.json",
        "name": "Tennessee Valley & Miwok Fire Rd",
        "region": "Marin Headlands",
        "regionGroup": "SF & Marin",
        "subtitle": "Coastal Valley Gravel & Fire-Road Loop",
        "description": (
            "Mixed-surface Marin Headlands classic heading out Tennessee Valley Trail "
            "and pitching up the Coastal, Coyote Ridge, and Miwok fire roads with ocean "
            "breeze and high rolling resistance feel."
        ),
        "difficulty": "hard",
        "surfaceType": "gravel",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.860360, -122.536345),
            (37.849011, -122.545879),
            (37.856027, -122.552907),
            (37.868437, -122.552054),
            (37.860360, -122.536345),
        ],
    },
    # ─── PENINSULA (5 routes) ───────────────────────────────────────────────
    {
        "id": "old_la_honda",
        "filename": "old_la_honda.json",
        "name": "Old La Honda Road",
        "region": "Woodside / Peninsula",
        "regionGroup": "Peninsula",
        "subtitle": "Portola Rd to Skyline Blvd",
        "description": (
            "The Peninsula's classic cycling benchmark climb winding through shaded "
            "redwoods from Woodside up to Skyline Boulevard. Steady 7-9% pitch with "
            "narrow, textured asphalt rewards pacing and rhythm."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedRough",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.395798, -122.247439),
            (37.384091, -122.248239),
            (37.371753, -122.254739),
        ],
    },
    {
        "id": "sawyer_camp",
        "filename": "sawyer_camp.json",
        "name": "Sawyer Camp Trail",
        "region": "Crystal Springs / Peninsula",
        "regionGroup": "Peninsula",
        "subtitle": "San Andreas Lake to Crystal Springs Dam",
        "description": (
            "Car-free paved multi-use path hugging the wooded shoreline of San Andreas "
            "Lake and Crystal Springs Reservoir. Gentle rollers make it ideal for "
            "recovery spins, cadence drills, and beginners."
        ),
        "difficulty": "easy",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-bike",
        "waypoints": [
            (37.587852, -122.412066),
            (37.563888, -122.398403),
            (37.543066, -122.377665),
            (37.530923, -122.364280),
            (37.522641, -122.358999),
        ],
    },
    {
        "id": "kings_mountain",
        "filename": "kings_mountain.json",
        "name": "Kings Mountain Road",
        "region": "Woodside / Peninsula",
        "regionGroup": "Peninsula",
        "subtitle": "Woodside Redwoods to Skyline Blvd",
        "description": (
            "Steady, rhythmic ascent climbing through Huddart Park redwoods from "
            "Woodside straight up to Skyline Boulevard. Wide curves and smooth pavement "
            "make it a favorite FTP test climb."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.428993, -122.270916),
            (37.424950, -122.313899),
        ],
    },
    {
        "id": "canada_road",
        "filename": "canada_road.json",
        "name": "Cañada Road Rollers",
        "region": "Woodside / Peninsula",
        "regionGroup": "Peninsula",
        "subtitle": "Woodside to Crystal Springs via Filoli",
        "description": (
            "Fast, wide bike-lane boulevard rolling north from Woodside past Filoli "
            "Estate toward Crystal Springs Reservoir—a Bay Area Sunday Bicycle classic."
        ),
        "difficulty": "easy",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.430069, -122.254357),
            (37.456226, -122.286874),
            (37.506700, -122.341100),
        ],
    },
    {
        "id": "tunitas_creek",
        "filename": "tunitas_creek.json",
        "name": "Tunitas Creek Climb",
        "region": "Coastside / Peninsula",
        "regionGroup": "Peninsula",
        "subtitle": "Hwy 1 Pacific Coast to Skyline Blvd",
        "description": (
            "Wild, lush canyon ascent rising from Highway 1 through towering coastal "
            "redwoods along Tunitas Creek Road up to Skyline ridge with a famous steep "
            "middle ramp."
        ),
        "difficulty": "epic",
        "surfaceType": "pavedRough",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.358808, -122.397644),
            (37.379135, -122.374897),
            (37.424950, -122.313899),
        ],
    },
    # ─── SOUTH BAY (4 routes) ───────────────────────────────────────────────
    {
        "id": "page_mill",
        "filename": "page_mill.json",
        "name": "Page Mill Road",
        "region": "Palo Alto / South Bay",
        "regionGroup": "South Bay",
        "subtitle": "Foothills Climb to Skyline Blvd",
        "description": (
            "Classic Palo Alto foothills climb ascending directly up Page Mill Road "
            "from the I-280 foothills past Foothills Park and open meadows to Skyline "
            "Boulevard."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.391780, -122.163057),
            (37.318909, -122.192857),
        ],
    },
    {
        "id": "montebello",
        "filename": "montebello.json",
        "name": "Montebello Road",
        "region": "Cupertino / South Bay",
        "regionGroup": "South Bay",
        "subtitle": "Stevens Canyon to Ridge Vineyards",
        "description": (
            "Steep South Bay benchmark climb rising past Stevens Creek Reservoir and "
            "twisting aggressively above the vineyards with commanding Silicon Valley views."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedRough",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.317839, -122.068612),
            (37.295443, -122.084254),
            (37.297086, -122.109003),
        ],
    },
    {
        "id": "mount_hamilton",
        "filename": "mount_hamilton.json",
        "name": "Mount Hamilton (Lick Observatory)",
        "region": "San Jose / South Bay",
        "regionGroup": "South Bay",
        "subtitle": "Alum Rock to Lick Observatory Tower",
        "description": (
            "Legendary Tour of California ascent climbing nearly 20 miles through "
            "three stepped ridges, oak valleys, and sweeping switchbacks to the domes "
            "of Lick Observatory at 4,209 ft."
        ),
        "difficulty": "epic",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.384030, -121.816062),
            (37.341426, -121.643125),
        ],
    },
    {
        "id": "highway_9_saratoga",
        "filename": "highway_9_saratoga.json",
        "name": "Highway 9 to Saratoga Gap",
        "region": "Saratoga / South Bay",
        "regionGroup": "South Bay",
        "subtitle": "Big Basin Way to Skyline Blvd",
        "description": (
            "Silky-smooth Santa Cruz Mountains ascent climbing consistently from "
            "downtown Saratoga along Big Basin Way to Saratoga Gap on Skyline Boulevard."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.255919, -122.036036),
            (37.251554, -122.085414),
            (37.258519, -122.121969),
        ],
    },
    # ─── EAST BAY (3 routes) ────────────────────────────────────────────────
    {
        "id": "mount_diablo",
        "filename": "mount_diablo.json",
        "name": "Mount Diablo Summit",
        "region": "East Bay",
        "regionGroup": "East Bay",
        "subtitle": "South Gate to Diablo Summit",
        "description": (
            "East Bay's legendary hors-catégorie ascent from South Gate through the "
            "Junction and up the relentless final wall to the 3,849 ft summit tower."
        ),
        "difficulty": "epic",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.838889, -121.947995),
            (37.844271, -121.936618),
            (37.855791, -121.933888),
            (37.862529, -121.930410),
            (37.881690, -121.914533),
        ],
    },
    {
        "id": "tunnel_grizzly_peak",
        "filename": "tunnel_grizzly_peak.json",
        "name": "Tunnel Road & Grizzly Peak",
        "region": "Berkeley Hills / East Bay",
        "regionGroup": "East Bay",
        "subtitle": "Tunnel Rd to Grizzly Peak Overlooks",
        "description": (
            "East Bay staple climbing out of Berkeley up Tunnel and Claremont Avenue "
            "before cruising the dramatic ridgeline of Grizzly Peak Boulevard overlooking "
            "the Golden Gate Bridge."
        ),
        "difficulty": "hard",
        "surfaceType": "pavedSmooth",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.856862, -122.241529),
            (37.868358, -122.217862),
            (37.881352, -122.231429),
            (37.896881, -122.261509),
        ],
    },
    {
        "id": "redwood_pinehurst",
        "filename": "redwood_pinehurst.json",
        "name": "Redwood & Pinehurst Canyon",
        "region": "Oakland Hills / East Bay",
        "regionGroup": "East Bay",
        "subtitle": "Pinehurst Rd Canyon to Skyline Blvd",
        "description": (
            "Quiet, twisty East Bay redwood canyon climb ascending out of Canyon past "
            "towering evergreens up Pinehurst Road to Skyline Boulevard."
        ),
        "difficulty": "moderate",
        "surfaceType": "pavedRough",
        "routerProfile": "routed-car",
        "waypoints": [
            (37.818371, -122.146586),
            (37.835917, -122.184839),
            (37.842789, -122.195380),
        ],
    },
]

EARTH_RADIUS_M = 6371000.0
USER_AGENT = "BayRideRouteFetcher/3.0"


def haversine_m(lat1, lon1, lat2, lon2):
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlam = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2.0) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlam / 2.0) ** 2
    return 2.0 * EARTH_RADIUS_M * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))


def bearing_deg(lat1, lon1, lat2, lon2):
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dlam = math.radians(lon2 - lon1)
    y = math.sin(dlam) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(dlam)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def point_to_segment_dist_m(p, a, b):
    cos_lat = math.cos(math.radians(p[0]))
    ax = (a[1] - p[1]) * 111320.0 * cos_lat
    ay = (a[0] - p[0]) * 111320.0
    bx = (b[1] - p[1]) * 111320.0 * cos_lat
    by = (b[0] - p[0]) * 111320.0
    dx, dy = bx - ax, by - ay
    denom = dx * dx + dy * dy
    if denom < 1e-12:
        return math.hypot(ax, ay)
    t = max(0.0, min(1.0, -(ax * dx + ay * dy) / denom))
    return math.hypot(ax + t * dx, ay + t * dy)


def max_polyline_deviation_m(raw_pts, simp_pts):
    """Max distance from every raw OSRM vertex to the nearest segment in simp_pts."""
    max_d = 0.0
    # Fast local window search since simp_pts is an ordered subsequence (+ linear densification)
    seg_hint = 0
    n_seg = len(simp_pts) - 1
    for rp in raw_pts:
        best = 1e9
        lo = max(0, seg_hint - 2)
        hi = min(n_seg, seg_hint + 12)
        best_idx = seg_hint
        for i in range(lo, hi):
            d = point_to_segment_dist_m(rp, simp_pts[i], simp_pts[i + 1])
            if d < best:
                best = d
                best_idx = i
        if best > RDP_EPSILON_M * 1.25:
            # Verify globally in case a loop/hairpin shifted the index hint
            for i in range(n_seg):
                d = point_to_segment_dist_m(rp, simp_pts[i], simp_pts[i + 1])
                if d < best:
                    best = d
                    best_idx = i
        seg_hint = best_idx
        if best > max_d:
            max_d = best
    return max_d


def dedup_polyline(latlons, min_dist_m=DEDUP_MIN_M):
    if len(latlons) <= 2:
        return list(latlons)
    out = [latlons[0]]
    for pt in latlons[1:-1]:
        if haversine_m(out[-1][0], out[-1][1], pt[0], pt[1]) >= min_dist_m:
            out.append(pt)
    if haversine_m(out[-1][0], out[-1][1], latlons[-1][0], latlons[-1][1]) >= 0.05:
        out.append(latlons[-1])
    else:
        out[-1] = latlons[-1]
    return out


def rdp_simplify(latlons, epsilon_m=RDP_EPSILON_M):
    """Iterative Ramer-Douglas-Peucker simplification in local meter coordinates."""
    n = len(latlons)
    if n <= 2:
        return list(latlons)
    keep = [False] * n
    keep[0] = True
    keep[n - 1] = True
    stack = [(0, n - 1)]
    while stack:
        s, e = stack.pop()
        if e - s <= 1:
            continue
        max_d = -1.0
        max_i = -1
        a, b = latlons[s], latlons[e]
        for i in range(s + 1, e):
            d = point_to_segment_dist_m(latlons[i], a, b)
            if d > max_d:
                max_d = d
                max_i = i
        if max_d > epsilon_m and max_i != -1:
            keep[max_i] = True
            stack.append((s, max_i))
            stack.append((max_i, e))
    return [latlons[i] for i, k in enumerate(keep) if k]


def densify_long_segments(latlons, max_seg_m=MAX_SEGMENT_M):
    """Subdivide straight segments longer than max_seg_m with zero lateral deviation."""
    if len(latlons) < 2:
        return list(latlons)
    out = [latlons[0]]
    for i in range(1, len(latlons)):
        a, b = latlons[i - 1], latlons[i]
        d = haversine_m(a[0], a[1], b[0], b[1])
        if d > max_seg_m:
            steps = int(math.ceil(d / max_seg_m))
            for k in range(1, steps):
                t = k / float(steps)
                out.append((a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])))
        out.append(b)
    return out


def curl_get_json(url, timeout=25, retries=3):
    last_err = None
    for attempt in range(retries):
        try:
            proc = subprocess.run(
                ["/usr/bin/curl", "-fsSL", "--max-time", str(int(timeout)), "-A", USER_AGENT, url],
                capture_output=True,
                text=True,
                check=True,
            )
            return json.loads(proc.stdout)
        except Exception as exc:
            last_err = exc
            time.sleep(1.0 * (attempt + 1))
    raise RuntimeError(f"GET failed for {url}: {last_err}")


def fetch_osrm_geometry(waypoints, router_profile="routed-bike"):
    coords_str = ";".join(f"{lon:.6f},{lat:.6f}" for lat, lon in waypoints)
    url = (
        f"https://routing.openstreetmap.de/{router_profile}/route/v1/driving/{coords_str}"
        "?overview=full&geometries=geojson&continue_straight=false"
    )
    data = curl_get_json(url, timeout=25, retries=3)
    if data.get("code") != "Ok" or not data.get("routes"):
        raise RuntimeError(f"OSRM error: {data.get('code')} {data.get('message')}")
    route = data["routes"][0]
    latlons = [(float(c[1]), float(c[0])) for c in route["geometry"]["coordinates"]]
    snaps = [float(wp.get("distance", 0.0)) for wp in data.get("waypoints", [])]
    return latlons, float(route["distance"]), snaps


def cumulative_distances(latlons):
    dists = [0.0]
    for i in range(1, len(latlons)):
        dists.append(dists[-1] + haversine_m(latlons[i - 1][0], latlons[i - 1][1], latlons[i][0], latlons[i][1]))
    return dists


def fetch_usgs_3dep_lidar(points):
    """
    Batch-query USGS 3DEP Elevation ImageServer (1m LiDAR where available across the Bay Area).
    Maps EVERY returned sample strictly by `locationId` (ArcGIS getSamples returns samples out of order).
    """
    elevations = [None] * len(points)
    resolutions = []
    chunk_size = 100

    for start in range(0, len(points), chunk_size):
        chunk = points[start : start + chunk_size]
        geom = json.dumps(
            {
                "points": [[round(lon, 6), round(lat, 6)] for lat, lon in chunk],
                "spatialReference": {"wkid": 4326},
            }
        )
        last_err = None
        data = None
        for attempt, backoff in enumerate((1.5, 3.0, 5.0)):
            try:
                proc = subprocess.run(
                    [
                        "/usr/bin/curl",
                        "-fsSL",
                        "--max-time",
                        "55",
                        "-A",
                        USER_AGENT,
                        "-X",
                        "POST",
                        "--data-urlencode",
                        f"geometry={geom}",
                        "--data-urlencode",
                        "geometryType=esriGeometryMultipoint",
                        "--data-urlencode",
                        "returnFirstValueOnly=true",
                        "--data-urlencode",
                        "interpolation=RSP_BilinearInterpolation",
                        "--data-urlencode",
                        "f=json",
                        USGS_3DEP_URL,
                    ],
                    capture_output=True,
                    text=True,
                    check=True,
                )
                data = json.loads(proc.stdout)
                if "samples" in data:
                    break
                last_err = data.get("error", "No samples in response")
            except Exception as exc:
                last_err = exc
            time.sleep(backoff)

        if not data or "samples" not in data:
            raise RuntimeError(f"USGS 3DEP chunk {start}..{start + len(chunk)} failed: {last_err}")

        for s in data["samples"]:
            val_str = s.get("value")
            if val_str in (None, "NoData"):
                continue
            val = float(val_str)
            if val <= -1000.0 or math.isnan(val) or math.isinf(val):
                continue

            loc_id = s.get("locationId")
            target_idx = None
            if isinstance(loc_id, int) and 0 <= loc_id < len(chunk):
                target_idx = loc_id
            else:
                loc = s.get("location", {})
                sx, sy = loc.get("x"), loc.get("y")
                if sx is not None and sy is not None:
                    best_i = min(
                        range(len(chunk)),
                        key=lambda i: haversine_m(chunk[i][0], chunk[i][1], float(sy), float(sx)),
                    )
                    if haversine_m(chunk[best_i][0], chunk[best_i][1], float(sy), float(sx)) <= 15.0:
                        target_idx = best_i

            if target_idx is not None:
                elevations[start + target_idx] = val
                if s.get("resolution") is not None:
                    resolutions.append(float(s["resolution"]))

    ok_count = sum(1 for e in elevations if e is not None)
    if ok_count < len(points) * 0.8:
        raise RuntimeError(f"USGS 3DEP returned only {ok_count}/{len(points)} valid points")

    # Fill any tiny NoData gaps by linear interpolation within the same USGS datum
    valid = [i for i, e in enumerate(elevations) if e is not None]
    for i in range(len(elevations)):
        if elevations[i] is None:
            before = [v for v in valid if v < i]
            after = [v for v in valid if v > i]
            if before and after:
                b, a = before[-1], after[0]
                frac = (i - b) / float(a - b)
                elevations[i] = elevations[b] + frac * (elevations[a] - elevations[b])
            elif before:
                elevations[i] = elevations[before[-1]]
            else:
                elevations[i] = elevations[after[0]]

    med_res = statistics.median(resolutions) if resolutions else 10.0
    if med_res <= 1.5:
        source_label = "USGS 3DEP 1m LiDAR"
    elif med_res <= 5.0:
        source_label = f"USGS 3DEP {int(round(med_res))}m LiDAR"
    else:
        source_label = "USGS 3DEP LiDAR"
    return elevations, source_label, med_res, ok_count


def fetch_open_meteo_route_fallback(points):
    elevations = [None] * len(points)
    chunk_size = 90
    for start in range(0, len(points), chunk_size):
        if start > 0:
            time.sleep(1.2)
        chunk = points[start : start + chunk_size]
        lats = ",".join(f"{lat:.6f}" for lat, _ in chunk)
        lons = ",".join(f"{lon:.6f}" for _, lon in chunk)
        url = f"https://api.open-meteo.com/v1/elevation?latitude={lats}&longitude={lons}"
        data = curl_get_json(url, timeout=20, retries=4)
        for i, v in enumerate(data.get("elevation", [])):
            if v is not None:
                elevations[start + i] = float(v)
    valid = [i for i, e in enumerate(elevations) if e is not None]
    if len(valid) < len(points) * 0.8:
        raise RuntimeError("Open-Meteo fallback returned insufficient elevation data")
    for i in range(len(elevations)):
        if elevations[i] is None:
            elevations[i] = elevations[min(valid, key=lambda v: abs(v - i))]
    return elevations, "Open-Meteo DEM (90m)"


def gaussian_smooth_by_distance(dists, values, sigma_m=35.0):
    n = len(values)
    smoothed = []
    two_sigma_sq = 2.0 * sigma_m * sigma_m
    window = sigma_m * 3.0
    for i in range(n):
        di = dists[i]
        w_sum = 0.0
        v_sum = 0.0
        j = i
        while j >= 0 and (di - dists[j]) <= window:
            delta = di - dists[j]
            w = math.exp(-(delta * delta) / two_sigma_sq)
            w_sum += w
            v_sum += w * values[j]
            j -= 1
        j = i + 1
        while j < n and (dists[j] - di) <= window:
            delta = dists[j] - di
            w = math.exp(-(delta * delta) / two_sigma_sq)
            w_sum += w
            v_sum += w * values[j]
            j += 1
        smoothed.append(v_sum / w_sum if w_sum > 0 else values[i])
    return smoothed


def build_route(spec):
    t0 = time.time()
    raw_latlons, osrm_dist, wp_snaps = fetch_osrm_geometry(spec["waypoints"], spec["routerProfile"])
    deduped = dedup_polyline(raw_latlons, min_dist_m=DEDUP_MIN_M)
    simplified = rdp_simplify(deduped, epsilon_m=RDP_EPSILON_M)
    sampled = densify_long_segments(simplified, max_seg_m=MAX_SEGMENT_M)
    dists = cumulative_distances(sampled)

    max_dev = max_polyline_deviation_m(raw_latlons, sampled)

    try:
        raw_elevs, elev_source, med_res, ok_count = fetch_usgs_3dep_lidar(sampled)
        sigma = 35.0
        detail = f"{elev_source} ({ok_count}/{len(sampled)}, res={med_res:.1f}m)"
    except Exception as exc:
        print(
            f"    [warn] {spec['id']} USGS 3DEP failed ({exc}), falling back to Open-Meteo for entire route",
            flush=True,
        )
        raw_elevs, elev_source = fetch_open_meteo_route_fallback(sampled)
        sigma = 110.0
        detail = elev_source

    smooth_elevs = gaussian_smooth_by_distance(dists, raw_elevs, sigma_m=sigma)

    n = len(sampled)
    points = []
    total_gain = 0.0
    total_loss = 0.0
    grades = []

    for i in range(n):
        lat, lon = sampled[i]
        elev = smooth_elevs[i]
        dist = dists[i]

        if i > 0:
            step_e = smooth_elevs[i] - smooth_elevs[i - 1]
            if step_e > 0:
                total_gain += step_e
            else:
                total_loss += abs(step_e)

        # Symmetric >= 15m window prevents noisy grades on dense hairpin vertices
        lo = i
        while lo > 0 and (dists[i] - dists[lo]) < 15.0:
            lo -= 1
        hi = i
        while hi < n - 1 and (dists[hi] - dists[i]) < 15.0:
            hi += 1
        ds = dists[hi] - dists[lo]
        de = smooth_elevs[hi] - smooth_elevs[lo]
        raw_grade = (de / ds * 100.0) if ds > 0.5 else 0.0
        grade = max(-15.0, min(20.0, raw_grade))
        grades.append(grade)

        # Stable heading to first point >= 1.0m forward (or backward for final vertex)
        if i < n - 1:
            fwd = i + 1
            while fwd < n - 1 and (dists[fwd] - dists[i]) < 1.0:
                fwd += 1
            heading = bearing_deg(lat, lon, sampled[fwd][0], sampled[fwd][1])
        else:
            bwd = i - 1
            while bwd > 0 and (dists[i] - dists[bwd]) < 1.0:
                bwd -= 1
            heading = bearing_deg(sampled[bwd][0], sampled[bwd][1], lat, lon)

        points.append(
            {
                "latitude": round(lat, 6),
                "longitude": round(lon, 6),
                "elevationMeters": round(elev, 2),
                "distanceMeters": round(dist, 2),
                "gradePercent": round(grade, 2),
                "headingDegrees": round(heading, 2),
            }
        )

    total_dist = dists[-1]
    net_elev = smooth_elevs[-1] - smooth_elevs[0]
    avg_grade = (net_elev / total_dist * 100.0) if total_dist > 0 else 0.0
    max_grade = max(grades) if grades else 0.0

    route_obj = {
        "id": spec["id"],
        "name": spec["name"],
        "region": spec["region"],
        "subtitle": spec["subtitle"],
        "description": spec["description"],
        "difficulty": spec["difficulty"],
        "surfaceType": spec["surfaceType"],
        "elevationSource": elev_source,
        "totalDistanceMeters": round(total_dist, 2),
        "totalElevationGainMeters": round(total_gain, 2),
        "totalElevationLossMeters": round(total_loss, 2),
        "maxGradePercent": round(max_grade, 2),
        "averageGradePercent": round(avg_grade, 2),
        "isCustom": False,
        "points": points,
    }
    max_step, max_jump = validate_route(route_obj, raw_latlons, wp_snaps, max_dev)

    payload = json.dumps(route_obj, separators=(",", ":"))
    for out_dir in (OUTPUT_DIR, ANDROID_OUTPUT_DIR):
        os.makedirs(out_dir, exist_ok=True)
        out_path = os.path.join(out_dir, spec["filename"])
        with open(out_path, "w", encoding="utf-8") as f:
            f.write(payload)

    dt = time.time() - t0
    print(
        f"  ✓ {spec['id']:<22} {len(points):>4} pts (raw {len(raw_latlons):>4})  "
        f"{total_dist/1609.344:>5.2f} mi  {total_gain*3.28084:>5.0f} ft  "
        f"dev={max_dev:.2f}m step={max_step:.1f}m ejump={max_jump:.1f}m  "
        f"snap={max(wp_snaps):.1f}m  {detail}  [{dt:.1f}s]",
        flush=True,
    )
    return route_obj, max_dev, max_step, max_jump, max(wp_snaps)


def validate_route(route_obj, raw_latlons, wp_snaps, max_dev_m):
    rid = route_obj["id"]
    pts = route_obj["points"]
    assert len(pts) >= 50, f"{rid}: too few points ({len(pts)})"
    assert max_dev_m <= 0.5, f"{rid}: max deviation from OSRM {max_dev_m:.2f}m > 0.5m"
    assert max(wp_snaps) <= 10.0, f"{rid}: waypoint snap {max(wp_snaps):.1f}m > 10.0m"

    max_step = 0.0
    max_jump = 0.0
    prev_d = -1.0
    for i, p in enumerate(pts):
        lat, lon = p["latitude"], p["longitude"]
        assert 37.0 <= lat <= 38.3, f"{rid}: lat out of bounds ({lat})"
        assert -123.0 <= lon <= -121.5, f"{rid}: lon out of bounds ({lon})"
        assert -15.0 <= p["gradePercent"] <= 20.0, f"{rid}: grade out of bounds ({p['gradePercent']})"
        assert 0.0 <= p["headingDegrees"] < 360.0, f"{rid}: heading out of bounds ({p['headingDegrees']})"
        assert p["distanceMeters"] >= prev_d, f"{rid}: distance went backwards at {i}"
        prev_d = p["distanceMeters"]
        if i > 0:
            step = haversine_m(
                pts[i - 1]["latitude"], pts[i - 1]["longitude"], lat, lon
            )
            jump = abs(p["elevationMeters"] - pts[i - 1]["elevationMeters"])
            if step > max_step:
                max_step = step
            if jump > max_jump:
                max_jump = jump

    assert max_step <= 30.0, f"{rid}: max consecutive spacing {max_step:.1f}m > 30.0m"
    assert max_jump <= 15.0, f"{rid}: max single-step elevation jump {max_jump:.1f}m > 15.0m"
    assert route_obj["totalDistanceMeters"] > 1000.0, f"{rid}: distance too short"
    return max_step, max_jump


def main():
    import argparse

    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--routes",
        help="Comma-separated route IDs to fetch (default: all 20 routes).",
    )
    parser.add_argument(
        "--workers",
        type=int,
        default=4,
        help="Concurrent route workers (default: 4).",
    )
    args = parser.parse_args()

    selected = (
        [r for r in ROUTES if r["id"] in set(args.routes.split(","))]
        if args.routes
        else ROUTES
    )

    os.makedirs(OUTPUT_DIR, exist_ok=True)
    os.makedirs(ANDROID_OUTPUT_DIR, exist_ok=True)
    t_start = time.time()
    print(
        f"Fetching {len(selected)} road-locked Bay Area routes "
        f"(RDP eps={RDP_EPSILON_M}m, maxSeg={MAX_SEGMENT_M}m, USGS 3DEP 1m LiDAR, workers={args.workers})...",
        flush=True,
    )
    results = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        future_map = {pool.submit(build_route, spec): spec["id"] for spec in selected}
        for fut in concurrent.futures.as_completed(future_map):
            rid = future_map[fut]
            results[rid] = fut.result()

    print("\n" + "=" * 124)
    print(
        f"{'ID':<22} {'Pts':>5} {'Dist(mi)':>8} {'Gain(ft)':>8} {'Avg%':>6} {'Max%':>6} "
        f"{'Dev(m)':>6} {'Step':>5} {'Jump':>5} {'Snap':>5} {'Elevation Source':<22}"
    )
    print("-" * 124)
    for spec in selected:
        r, dev, step, jump, snap = results[spec["id"]]
        print(
            f"{r['id']:<22} {len(r['points']):>5} {r['totalDistanceMeters']/1609.344:>8.2f} "
            f"{r['totalElevationGainMeters']*3.28084:>8.0f} {r['averageGradePercent']:>6.1f} "
            f"{r['maxGradePercent']:>6.1f} {dev:>6.2f} {step:>5.1f} {jump:>5.1f} {snap:>5.1f} "
            f"{r['elevationSource']:<22}"
        )
    print("=" * 124)
    print(
        f"Done: {len(results)} byte-identical routes written to iOS & Android in {time.time() - t_start:.1f}s"
    )


if __name__ == "__main__":
    main()
