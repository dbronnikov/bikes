#!/usr/bin/env python3
"""
Build real-world 3D cycling World Packs (<routeId>_world.json) for all 20
bundled BayRide Bay Area routes and mirror byte-for-byte identical outputs to:
  - BayRide/Resources/World3D/<routeId>_world.json
  - android/app/src/main/assets/world3d/<routeId>_world.json

Data sources (100% free, zero API keys, offline-bundled):
  - Route polylines & USGS 3DEP 1m LiDAR centerline elevations from
    BayRide/Resources/Routes/<routeId>.json
  - AWS Mapzen Terrarium DEM z14 tiles (~7.5m/px in SF Bay Area, backed by
    USGS 3DEP / NED 1/9 arc-sec topobathy):
    https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png
"""

import argparse
import concurrent.futures
import glob
import io
import json
import math
import os
import ssl
import sys
import threading
import time
import urllib.error
import urllib.request
from typing import Any, Dict, List, Optional, Sequence, Tuple

from PIL import Image

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ROUTES_DIR = os.path.join(REPO_ROOT, "BayRide", "Resources", "Routes")
IOS_OUT_DIR = os.path.join(REPO_ROOT, "BayRide", "Resources", "World3D")
ANDROID_OUT_DIR = os.path.join(
    REPO_ROOT, "android", "app", "src", "main", "assets", "world3d"
)

TERRARIUM_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
USER_AGENT = "BayRide-WorldBuilder/1.0 (+https://bayride.app)"

LEFT_OFFSETS = [-10, -25, -60, -130, -260, -450]
RIGHT_OFFSETS = [10, 25, 60, 130, 260, 450]


def make_ssl_context() -> ssl.SSLContext:
    if os.path.exists("/etc/ssl/cert.pem"):
        return ssl.create_default_context(cafile="/etc/ssl/cert.pem")
    return ssl.create_default_context()


SSL_CTX = make_ssl_context()


# ─── Authentic Bay Area Route Profiles ───────────────────────────────────────

ROUTE_PROFILES: Dict[str, Dict[str, Any]] = {
    "hawk_hill": {
        "biome": "coastalHeadlands",
        "atmosphere": "goldenCoast",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.2,
        "hasCenterline": True,
        "baseLandcover": "coastalScrub",
        "isPavedRoad": True,
    },
    "marin_headlands_loop": {
        "biome": "coastalHeadlands",
        "atmosphere": "goldenCoast",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.2,
        "hasCenterline": True,
        "baseLandcover": "coastalScrub",
        "isPavedRoad": True,
    },
    "presidio_lands_end": {
        "biome": "coastalHeadlands",
        "atmosphere": "crispMorning",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.8,
        "hasCenterline": True,
        "baseLandcover": "coastalScrub",
        "isPavedRoad": True,
    },
    "twin_peaks": {
        "biome": "urbanSkyline",
        "atmosphere": "sunsetRidge",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 8.0,
        "hasCenterline": True,
        "baseLandcover": "urbanHillside",
        "isPavedRoad": True,
    },
    "paradise_loop": {
        "biome": "coastalHeadlands",
        "atmosphere": "crispMorning",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.4,
        "hasCenterline": True,
        "baseLandcover": "bayShore",
        "isPavedRoad": True,
    },
    "tennessee_valley": {
        "biome": "coastalHeadlands",
        "atmosphere": "goldenCoast",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 4.2,
        "hasCenterline": False,
        "baseLandcover": "coastalScrub",
        "isPavedRoad": False,
    },
    "mount_tamalpais": {
        "biome": "mountainSummit",
        "atmosphere": "goldenCoast",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.8,
        "hasCenterline": True,
        "baseLandcover": "coastalScrub",
        "isPavedRoad": True,
    },
    "bofax_alpine_dam": {
        "biome": "redwoodCanyon",
        "atmosphere": "redwoodMist",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.2,
        "hasCenterline": True,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "old_la_honda": {
        "biome": "redwoodCanyon",
        "atmosphere": "redwoodMist",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 5.4,
        "hasCenterline": False,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "kings_mountain": {
        "biome": "redwoodCanyon",
        "atmosphere": "redwoodMist",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.4,
        "hasCenterline": True,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "tunitas_creek": {
        "biome": "redwoodCanyon",
        "atmosphere": "redwoodMist",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.0,
        "hasCenterline": False,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "highway_9_saratoga": {
        "biome": "redwoodCanyon",
        "atmosphere": "crispMorning",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.6,
        "hasCenterline": True,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "page_mill": {
        "biome": "redwoodCanyon",
        "atmosphere": "crispMorning",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.6,
        "hasCenterline": True,
        "baseLandcover": "oakWoodland",
        "isPavedRoad": True,
    },
    "redwood_pinehurst": {
        "biome": "redwoodCanyon",
        "atmosphere": "redwoodMist",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.4,
        "hasCenterline": True,
        "baseLandcover": "redwoodForest",
        "isPavedRoad": True,
    },
    "sawyer_camp": {
        "biome": "reservoirTrail",
        "atmosphere": "crispMorning",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 4.4,
        "hasCenterline": True,
        "baseLandcover": "oakWoodland",
        "isPavedRoad": False,  # Car-free paved multi-use trail
    },
    "canada_road": {
        "biome": "reservoirTrail",
        "atmosphere": "crispMorning",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.6,
        "hasCenterline": True,
        "baseLandcover": "oakWoodland",
        "isPavedRoad": True,
    },
    "mount_diablo": {
        "biome": "mountainSummit",
        "atmosphere": "sunsetRidge",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.8,
        "hasCenterline": True,
        "baseLandcover": "goldenChaparral",
        "isPavedRoad": True,
    },
    "mount_hamilton": {
        "biome": "mountainSummit",
        "atmosphere": "sunsetRidge",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.8,
        "hasCenterline": True,
        "baseLandcover": "goldenChaparral",
        "isPavedRoad": True,
    },
    "montebello": {
        "biome": "mountainSummit",
        "atmosphere": "goldenCoast",
        "hasOceanWater": False,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 6.2,
        "hasCenterline": True,
        "baseLandcover": "goldenChaparral",
        "isPavedRoad": True,
    },
    "tunnel_grizzly_peak": {
        "biome": "urbanSkyline",
        "atmosphere": "sunsetRidge",
        "hasOceanWater": True,
        "waterLevelMeters": 0.0,
        "roadWidthMeters": 7.2,
        "hasCenterline": True,
        "baseLandcover": "urbanHillside",
        "isPavedRoad": True,
    },
}


# ─── Iconic Real-World Bay Area Landmarks ────────────────────────────────────

BAY_AREA_LANDMARKS = [
    {
        "id": "golden_gate_bridge",
        "kind": "suspensionBridge",
        "name": "Golden Gate Bridge",
        "lat": 37.8199,
        "lon": -122.4783,
        "fixedY": 0.0,
        "yawDegrees": 11.0,
        "scale": 1.0,
        "primaryColorHex": "#C0362C",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "bay_bridge",
        "kind": "suspensionBridge",
        "name": "San Francisco–Oakland Bay Bridge",
        "lat": 37.7983,
        "lon": -122.3778,
        "fixedY": 0.0,
        "yawDegrees": 56.0,
        "scale": 1.15,
        "primaryColorHex": "#CBD4DC",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "sutro_tower",
        "kind": "radioTower",
        "name": "Sutro Tower",
        "lat": 37.7552,
        "lon": -122.4528,
        "fixedY": None,  # Sample from DEM (~255m)
        "yawDegrees": 0.0,
        "scale": 1.0,
        "primaryColorHex": "#E04A3A",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "sf_skyline",
        "kind": "skylineCluster",
        "name": "Downtown SF Skyline",
        "lat": 37.7897,
        "lon": -122.3972,
        "fixedY": 6.0,
        "yawDegrees": 25.0,
        "scale": 1.0,
        "primaryColorHex": "#8CA2B8",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "lick_observatory",
        "kind": "observatory",
        "name": "Lick Observatory",
        "lat": 37.3415,
        "lon": -121.6424,  # ~45m east of road end so it crowns summit without obstructing road
        "fixedY": None,  # Sample from DEM (~1280m)
        "yawDegrees": 15.0,
        "scale": 1.0,
        "primaryColorHex": "#F4F6F8",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "mount_diablo_beacon",
        "kind": "observatory",
        "name": "Mt. Diablo Summit Beacon",
        "lat": 37.8819,
        "lon": -121.9138,  # ~45m NE of finish loop at true summit peak
        "fixedY": None,  # Sample from DEM (~1170m)
        "yawDegrees": 0.0,
        "scale": 0.85,
        "primaryColorHex": "#D8C8AE",
        "maxDistMeters": 12000.0,
    },
    {
        "id": "alpine_dam",
        "kind": "dam",
        "name": "Alpine Dam",
        "lat": 37.9403,
        "lon": -122.6378,
        "fixedY": 195.0,
        "yawDegrees": 35.0,
        "scale": 1.0,
        "primaryColorHex": "#B8B2A6",
        "maxDistMeters": 8000.0,
    },
]


# ─── Inland Bay Area Reservoirs (Water Bodies) ───────────────────────────────

BAY_AREA_WATER_BODIES = [
    {
        "id": "san_andreas_lake",
        "lat": 37.5885,
        "lon": -122.4215,
        "elevationMeters": 135.5,
        "radiusX": 340.0,
        "radiusZ": 680.0,
        "routes": {"sawyer_camp"},
    },
    {
        "id": "lower_crystal_springs",
        "lat": 37.5420,
        "lon": -122.3820,
        "elevationMeters": 86.5,
        "radiusX": 780.0,
        "radiusZ": 3100.0,
        "routes": {"sawyer_camp", "canada_road"},
    },
    {
        "id": "upper_crystal_springs",
        "lat": 37.4950,
        "lon": -122.3380,
        "elevationMeters": 86.5,
        "radiusX": 820.0,
        "radiusZ": 2300.0,
        "routes": {"canada_road", "sawyer_camp"},
    },
    {
        "id": "alpine_lake",
        "lat": 37.9405,
        "lon": -122.6335,
        "elevationMeters": 196.0,
        "radiusX": 520.0,
        "radiusZ": 600.0,
        "routes": {"bofax_alpine_dam"},
    },
]


# ─── Geometry & ENU Coordinate Math ──────────────────────────────────────────


def enu_from_lat_lon(
    lat: float, lon: float, origin_lat: float, origin_lon: float
) -> Tuple[float, float]:
    """Right-handed ENU local XZ meters: +X = East, -Z = North (+Z = South)."""
    cos_lat = math.cos(math.radians(origin_lat))
    x = (lon - origin_lon) * 111320.0 * cos_lat
    z = -(lat - origin_lat) * 111320.0
    return x, z


def lat_lon_at_cross_offset(
    lat: float,
    lon: float,
    heading_deg: float,
    offset_m: float,
    origin_lat: float,
) -> Tuple[float, float]:
    """
    Move `offset_m` along the right unit vector `(cos(h), sin(h))` in ENU XZ
    (negative offset_m moves left).
    """
    hr = math.radians(heading_deg)
    dx = offset_m * math.cos(hr)  # +East
    dz = offset_m * math.sin(hr)  # +South
    cos_lat = math.cos(math.radians(origin_lat))
    out_lat = lat - dz / 111320.0
    out_lon = lon + dx / (111320.0 * cos_lat)
    return out_lat, out_lon


def compass_bearing_xz(x1: float, z1: float, x2: float, z2: float) -> float:
    """Compass heading in [0, 360) where 0° = -Z (North), 90° = +X (East)."""
    dx = x2 - x1
    dz = z2 - z1
    if dx * dx + dz * dz < 1e-9:
        return 0.0
    return (math.degrees(math.atan2(dx, -dz)) + 360.0) % 360.0


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2.0) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2.0) ** 2
    return 2.0 * r * math.asin(math.sqrt(min(1.0, max(0.0, a))))


# ─── AWS Terrarium DEM Sampler (Bilinear Interpolated, Thread-Safe) ──────────


class TerrariumDemSampler:
    def __init__(self, zoom: int = 14, cache_dir: Optional[str] = None):
        self.zoom = zoom
        self.n = 1 << zoom
        self.cache_dir = cache_dir
        if cache_dir:
            os.makedirs(cache_dir, exist_ok=True)
        self._lock = threading.Lock()
        self._tiles: Dict[Tuple[int, int], Optional[bytes]] = {}
        self.downloads = 0
        self.cache_hits = 0

    def lat_lon_to_global_px(self, lat: float, lon: float) -> Tuple[float, float]:
        gx = ((lon + 180.0) / 360.0) * self.n * 256.0
        lat_clamped = max(-85.0511, min(85.0511, lat))
        lr = math.radians(lat_clamped)
        gy = (1.0 - math.asinh(math.tan(lr)) / math.pi) / 2.0 * self.n * 256.0
        return gx, gy

    def tiles_for_point(self, lat: float, lon: float) -> List[Tuple[int, int]]:
        gx, gy = self.lat_lon_to_global_px(lat, lon)
        u, v = gx - 0.5, gy - 0.5
        ix0, iy0 = int(math.floor(u)), int(math.floor(v))
        needed = set()
        for ix in (ix0, ix0 + 1):
            for iy in (iy0, iy0 + 1):
                tx = (ix // 256) % self.n
                ty = max(0, min(self.n - 1, iy // 256))
                needed.add((tx, ty))
        return list(needed)

    def _load_tile_rgb(self, tx: int, ty: int) -> Optional[bytes]:
        with self._lock:
            if (tx, ty) in self._tiles:
                return self._tiles[(tx, ty)]

        raw_png: Optional[bytes] = None
        disk_path = (
            os.path.join(self.cache_dir, f"z{self.zoom}_{tx}_{ty}.png")
            if self.cache_dir
            else None
        )
        if disk_path and os.path.exists(disk_path):
            with open(disk_path, "rb") as fh:
                raw_png = fh.read()
            with self._lock:
                self.cache_hits += 1
        else:
            url = TERRARIUM_URL.format(z=self.zoom, x=tx, y=ty)
            for attempt in range(3):
                try:
                    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
                    with urllib.request.urlopen(req, timeout=20, context=SSL_CTX) as resp:
                        raw_png = resp.read()
                    if disk_path:
                        tmp_path = disk_path + f".tmp.{threading.get_ident()}"
                        with open(tmp_path, "wb") as fh:
                            fh.write(raw_png)
                        os.replace(tmp_path, disk_path)
                    with self._lock:
                        self.downloads += 1
                    break
                except Exception:
                    if attempt < 2:
                        time.sleep(0.6 * (attempt + 1))

        rgb_bytes: Optional[bytes] = None
        if raw_png:
            img = Image.open(io.BytesIO(raw_png)).convert("RGB")
            rgb_bytes = img.tobytes()

        with self._lock:
            self._tiles[(tx, ty)] = rgb_bytes
        return rgb_bytes

    def prefetch_tiles(self, tile_coords: Sequence[Tuple[int, int]], workers: int = 12) -> None:
        unique = sorted(set(tile_coords))
        missing = []
        with self._lock:
            for tc in unique:
                if tc not in self._tiles:
                    missing.append(tc)
        if not missing:
            return
        with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as ex:
            list(ex.map(lambda tc: self._load_tile_rgb(tc[0], tc[1]), missing))

    def _pixel_elev(self, ix: int, iy: int) -> Optional[float]:
        tx = (ix // 256) % self.n
        ty = max(0, min(self.n - 1, iy // 256))
        px = ix % 256
        py = max(0, min(255, iy % 256))
        rgb = self._load_tile_rgb(tx, ty)
        if rgb is None:
            return None
        off = (py * 256 + px) * 3
        r, g, b = rgb[off], rgb[off + 1], rgb[off + 2]
        return (r * 256.0 + g + b / 256.0) - 32768.0

    def sample(self, lat: float, lon: float) -> Optional[float]:
        """Bilinear-interpolated elevation in meters from AWS Terrarium DEM."""
        gx, gy = self.lat_lon_to_global_px(lat, lon)
        u = gx - 0.5
        v = gy - 0.5
        ix0 = int(math.floor(u))
        iy0 = int(math.floor(v))
        fx = u - ix0
        fy = v - iy0

        e00 = self._pixel_elev(ix0, iy0)
        e10 = self._pixel_elev(ix0 + 1, iy0)
        e01 = self._pixel_elev(ix0, iy0 + 1)
        e11 = self._pixel_elev(ix0 + 1, iy0 + 1)
        if None in (e00, e10, e01, e11):
            vals = [e for e in (e00, e10, e01, e11) if e is not None]
            return sum(vals) / len(vals) if vals else None
        top = e00 * (1.0 - fx) + e10 * fx
        bot = e01 * (1.0 - fx) + e11 * fx
        return top * (1.0 - fy) + bot * fy


# ─── Route Resampling & Landcover Classification ─────────────────────────────


def _shortest_heading_delta_deg(a: float, b: float) -> float:
    delta = (b - a + 540.0) % 360.0 - 180.0
    return delta


def _point_to_chord_xz_m(
    px: float, pz: float, ax: float, az: float, bx: float, bz: float
) -> float:
    dx, dz = bx - ax, bz - az
    denom = dx * dx + dz * dz
    if denom < 1e-9:
        return math.hypot(px - ax, pz - az)
    t = max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / denom))
    cx, cz = ax + t * dx, az + t * dz
    return math.hypot(px - cx, pz - cz)


def resample_route_centerline(
    points: List[Dict[str, Any]],
    step_m: float = 30.0,
    min_corner_step_m: float = 10.0,
    corner_heading_deg: float = 14.0,
    corner_dev_m: float = 2.0,
) -> List[Dict[str, float]]:
    """
    Corner-preserving adaptive sampling along the exact road-locked RouteEngine polyline.
    Keeps a sample whenever:
      - it is the first or last point, OR
      - distance since last kept sample >= `step_m`, OR
      - distance since last kept sample >= `min_corner_step_m` AND
        (cumulative heading change >= `corner_heading_deg` OR max chord deviation > `corner_dev_m`).
    Guarantees strictly ascending `distanceMeters` (even after 0.1m rounding) and computes
    smooth tangent headingDegrees and gradePercent.
    """
    if not points:
        return []
    origin_lat = float(points[0]["latitude"])
    origin_lon = float(points[0]["longitude"])

    raw: List[Dict[str, float]] = []
    for p in points:
        lat = float(p["latitude"])
        lon = float(p["longitude"])
        x, z = enu_from_lat_lon(lat, lon, origin_lat, origin_lon)
        raw.append(
            {
                "distanceMeters": float(p["distanceMeters"]),
                "lat": lat,
                "lon": lon,
                "x": x,
                "y": float(p["elevationMeters"]),
                "z": z,
                "heading": float(p.get("headingDegrees", 0.0)),
            }
        )

    n_raw = len(raw)
    if n_raw == 1:
        s = raw[0]
        return [
            {
                "distanceMeters": round(s["distanceMeters"], 1),
                "lat": s["lat"],
                "lon": s["lon"],
                "x": s["x"],
                "y": s["y"],
                "z": s["z"],
                "headingDegrees": s["heading"],
                "gradePercent": 0.0,
            }
        ]

    kept_indices: List[int] = [0]
    last_idx = 0
    cum_heading_change = 0.0

    for i in range(1, n_raw):
        cum_heading_change += abs(
            _shortest_heading_delta_deg(raw[i - 1]["heading"], raw[i]["heading"])
        )
        if i == n_raw - 1:
            kept_indices.append(i)
            break

        dist_since = raw[i]["distanceMeters"] - raw[last_idx]["distanceMeters"]
        if dist_since < min_corner_step_m:
            continue

        keep = dist_since >= step_m
        if not keep and cum_heading_change >= corner_heading_deg:
            keep = True
        if not keep:
            a, b = raw[last_idx], raw[i]
            for j in range(last_idx + 1, i):
                dev = _point_to_chord_xz_m(
                    raw[j]["x"], raw[j]["z"], a["x"], a["z"], b["x"], b["z"]
                )
                if dev > corner_dev_m:
                    keep = True
                    break
        if keep:
            kept_indices.append(i)
            last_idx = i
            cum_heading_change = 0.0

    # Ensure strictly ascending rounded distanceMeters (avoid duplicate 0.1m stamps near route end)
    samples: List[Dict[str, float]] = []
    for k, idx in enumerate(kept_indices):
        src = raw[idx]
        d_round = round(src["distanceMeters"], 1)
        if samples and d_round <= samples[-1]["distanceMeters"]:
            if k == len(kept_indices) - 1:
                # Replace penultimate sample so final sample lands at exact end
                samples[-1] = {
                    "distanceMeters": max(
                        d_round,
                        (samples[-2]["distanceMeters"] + 0.1) if len(samples) >= 2 else d_round,
                    ),
                    "lat": src["lat"],
                    "lon": src["lon"],
                    "x": src["x"],
                    "y": src["y"],
                    "z": src["z"],
                }
            continue
        samples.append(
            {
                "distanceMeters": d_round,
                "lat": src["lat"],
                "lon": src["lon"],
                "x": src["x"],
                "y": src["y"],
                "z": src["z"],
            }
        )

    # Compute smooth tangent heading & grade across neighbors
    n = len(samples)
    for i, s in enumerate(samples):
        prv = samples[max(0, i - 1)]
        nxt = samples[min(n - 1, i + 1)]
        s["headingDegrees"] = compass_bearing_xz(prv["x"], prv["z"], nxt["x"], nxt["z"])
        dd = nxt["distanceMeters"] - prv["distanceMeters"]
        grade = ((nxt["y"] - prv["y"]) / dd * 100.0) if dd > 1.0 else 0.0
        s["gradePercent"] = max(-22.0, min(22.0, grade))

    return samples


def classify_side_landcover(
    route_id: str,
    profile: Dict[str, Any],
    side_elevs: Sequence[float],
    road_y: float,
    sample_lat: float,
    sample_lon: float,
    water_bodies: Sequence[Dict[str, Any]],
    origin_lat: float,
    origin_lon: float,
) -> str:
    """Assign authentic Bay Area landcover enum for the left/right corridor side."""
    # Check ocean/bay water on coastal routes
    near_elevs = side_elevs[:4]  # 10..130m
    far_elevs = side_elevs[2:]  # 60..450m
    min_near = min(near_elevs)
    min_far = min(far_elevs)

    if profile["hasOceanWater"]:
        if min_near <= 1.2:
            return "water"
        if min_far <= 1.2 and road_y < 45.0:
            return "bayShore"

    # Check inland reservoir water bodies (Sawyer Camp, Canada Rd, Bofax Alpine Lake)
    if water_bodies:
        sx, sz = enu_from_lat_lon(sample_lat, sample_lon, origin_lat, origin_lon)
        for wb in water_bodies:
            rx = max(1.0, wb["radiusX"])
            rz = max(1.0, wb["radiusZ"])
            norm_d = ((sx - wb["centerX"]) / rx) ** 2 + ((sz - wb["centerZ"]) / rz) ** 2
            if norm_d <= 1.15 and min_near <= wb["elevationMeters"] + 12.0:
                return "water"

    # Route-specific authentic Bay Area ecological zonation
    if route_id == "twin_peaks":
        return "urbanHillside" if road_y < 205.0 else "coastalScrub"
    if route_id == "presidio_lands_end":
        if min_far <= 1.5:
            return "coastalScrub"
        return "urbanHillside" if sample_lon > -122.482 else "coastalScrub"
    if route_id == "tunnel_grizzly_peak":
        return "urbanHillside" if sample_lon < -122.240 else "oakWoodland"
    if route_id == "paradise_loop":
        if min_near <= 8.0:
            return "bayShore"
        return "oakWoodland"
    if route_id == "mount_tamalpais":
        return "redwoodForest" if road_y < 330.0 else "coastalScrub"
    if route_id == "tunitas_creek":
        return "coastalScrub" if (road_y < 110.0 and sample_lon < -122.375) else "redwoodForest"
    if route_id == "highway_9_saratoga":
        return "oakWoodland" if road_y < 290.0 else "redwoodForest"
    if route_id == "page_mill":
        if road_y < 320.0:
            return "oakWoodland"
        return "redwoodForest" if road_y < 510.0 else "goldenChaparral"
    if route_id in ("mount_diablo", "mount_hamilton", "montebello"):
        return "oakWoodland" if road_y < 480.0 else "goldenChaparral"

    return profile["baseLandcover"]


# ─── World Pack Builder ──────────────────────────────────────────────────────


def build_world_pack(
    route_json: Dict[str, Any],
    dem: TerrariumDemSampler,
    step_m: float = 30.0,
) -> Dict[str, Any]:
    rid = route_json["id"]
    profile = ROUTE_PROFILES[rid]
    raw_pts = route_json["points"]
    origin_lat = float(raw_pts[0]["latitude"])
    origin_lon = float(raw_pts[0]["longitude"])

    samples = resample_route_centerline(raw_pts, step_m=step_m)
    half_road = profile["roadWidthMeters"] * 0.5

    # 1. Collect all required z14 Terrarium tiles for this route + landmarks
    needed_tiles = set()
    sample_coords_l: List[List[Tuple[float, float]]] = []
    sample_coords_r: List[List[Tuple[float, float]]] = []

    for s in samples:
        lat, lon, hdg = s["lat"], s["lon"], s["headingDegrees"]
        needed_tiles.update(dem.tiles_for_point(lat, lon))
        row_l = []
        for off in LEFT_OFFSETS:
            sl, so = lat_lon_at_cross_offset(lat, lon, hdg, off, origin_lat)
            row_l.append((sl, so))
            needed_tiles.update(dem.tiles_for_point(sl, so))
        row_r = []
        for off in RIGHT_OFFSETS:
            sl, so = lat_lon_at_cross_offset(lat, lon, hdg, off, origin_lat)
            row_r.append((sl, so))
            needed_tiles.update(dem.tiles_for_point(sl, so))
        sample_coords_l.append(row_l)
        sample_coords_r.append(row_r)

    # Also prefetch tiles for landmarks with DEM-sampled base heights
    for lm in BAY_AREA_LANDMARKS:
        if lm["fixedY"] is None:
            needed_tiles.update(dem.tiles_for_point(lm["lat"], lm["lon"]))

    dem.prefetch_tiles(list(needed_tiles), workers=12)

    # 2. Reconcile centerline elevation against real Terrarium DEM to eliminate
    #    any bundled-route LiDAR batch-order glitches (>12m off real topography),
    #    then sample exact relative-relief cross-sections stitched seamlessly to
    #    the road shoulder.
    dem_centers: List[float] = []
    for s in samples:
        dc = dem.sample(s["lat"], s["lon"])
        dem_centers.append(dc if dc is not None else s["y"])

    # If a route has large elevation discrepancies (>12m) or steep >25m single-step
    # jumps relative to real DEM, smoothly reconcile centerline Y with real DEM so
    # road + terrain + landmarks + water sit on one unified real-world elevation datum.
    n = len(samples)
    dem_smooth = [
        0.2 * dem_centers[max(0, i - 1)]
        + 0.6 * dem_centers[i]
        + 0.2 * dem_centers[min(n - 1, i + 1)]
        for i in range(n)
    ]
    for i, s in enumerate(samples):
        diff = abs(s["y"] - dem_smooth[i])
        if diff > 10.0:
            # Smoothly blend toward real DEM as discrepancy grows (10m -> 20m)
            blend = min(1.0, (diff - 10.0) / 10.0)
            s["y"] = s["y"] * (1.0 - blend) + dem_smooth[i] * blend
        if profile["hasOceanWater"] and s["y"] < 1.5:
            s["y"] = max(1.5, s["y"])

    # Gentle 3-point centerline smoothing only where reconciliation was applied,
    # and recompute clean tangent gradePercent matching final centerline Y.
    y_vals = [s["y"] for s in samples]
    for i in range(1, n - 1):
        if abs(y_vals[i] - dem_smooth[i]) < 2.0 and (
            abs(y_vals[i] - y_vals[i - 1]) > 8.0 or abs(y_vals[i + 1] - y_vals[i]) > 8.0
        ):
            samples[i]["y"] = 0.25 * y_vals[i - 1] + 0.5 * y_vals[i] + 0.25 * y_vals[i + 1]
    for i, s in enumerate(samples):
        prv = samples[max(0, i - 1)]
        nxt = samples[min(n - 1, i + 1)]
        dd = nxt["distanceMeters"] - prv["distanceMeters"]
        grade = ((nxt["y"] - prv["y"]) / dd * 100.0) if dd > 1.0 else 0.0
        s["gradePercent"] = max(-22.0, min(22.0, grade))

    raw_left: List[List[float]] = []
    raw_right: List[List[float]] = []

    for i, s in enumerate(samples):
        road_y = s["y"]
        dem_center = dem_centers[i]

        def sample_side(coords: List[Tuple[float, float]], offsets: List[float]) -> List[float]:
            vals: List[float] = []
            for (sl, so), off in zip(coords, offsets):
                abs_off = abs(off)
                raw_e = dem.sample(sl, so)
                if raw_e is None:
                    raw_e = dem_center

                # True relative topographic relief anchored seamlessly to road_y
                if profile["hasOceanWater"] and raw_e <= 0.15:
                    # Real ocean / SF Bay water pixel: dive cleanly beneath y=0 plane
                    e = max(-6.0, min(-1.5, raw_e))
                else:
                    relief = raw_e - dem_center
                    # Blend from exact road-anchored relief near shoulder to true absolute
                    # elevation far out when road_y & dem_center agree closely
                    abs_blend = min(1.0, abs_off / 180.0) if abs(road_y - dem_center) <= 8.0 else 0.0
                    e = (road_y + relief) * (1.0 - abs_blend) + raw_e * abs_blend
                    if profile["hasOceanWater"] and e < -6.0:
                        e = -6.0

                # Prevent artificial z14 road-cut/bridge anomalies at the ±10m shoulder
                if abs_off <= 10.5:
                    shoulder_gap = max(2.0, abs_off - half_road)
                    max_up = road_y + shoulder_gap * 0.48
                    max_dn = road_y - shoulder_gap * 0.56
                    e = max(max_dn, min(max_up, e))
                vals.append(e)
            return vals

        raw_left.append(sample_side(sample_coords_l[i], LEFT_OFFSETS))
        raw_right.append(sample_side(sample_coords_r[i], RIGHT_OFFSETS))

    # 3. Gentle along-track smoothing [0.2, 0.6, 0.2] on cross-section heights
    #    to eliminate high-frequency DEM pixel stair-stepping along curves.

    def smooth_grid(grid: List[List[float]]) -> List[List[float]]:
        out: List[List[float]] = []
        for i in range(n):
            i0 = max(0, i - 1)
            i2 = min(n - 1, i + 1)
            row = [
                0.2 * grid[i0][k] + 0.6 * grid[i][k] + 0.2 * grid[i2][k]
                for k in range(len(grid[i]))
            ]
            out.append(row)
        return out

    left_elevs_all = smooth_grid(raw_left)
    right_elevs_all = smooth_grid(raw_right)

    # Ensure ±10m shoulder stays within safe seamless transition even after smoothing
    for i, s in enumerate(samples):
        road_y = s["y"]
        shoulder_gap = max(2.0, 10.0 - half_road)
        max_up = road_y + shoulder_gap * 0.50
        max_dn = road_y - shoulder_gap * 0.58
        left_elevs_all[i][0] = max(max_dn, min(max_up, left_elevs_all[i][0]))
        right_elevs_all[i][0] = max(max_dn, min(max_up, right_elevs_all[i][0]))

    # 4. Build Water Bodies for this route (verified below nearby road elevation)
    water_bodies: List[Dict[str, Any]] = []
    for wb in BAY_AREA_WATER_BODIES:
        if rid not in wb["routes"]:
            continue
        cx, cz = enu_from_lat_lon(wb["lat"], wb["lon"], origin_lat, origin_lon)
        # Safety check: ensure water elevation never exceeds nearby route sample elevation
        min_nearby_road_y = 1e9
        for s in samples:
            norm_d = ((s["x"] - cx) / max(1.0, wb["radiusX"] * 1.1)) ** 2 + (
                (s["z"] - cz) / max(1.0, wb["radiusZ"] * 1.1)
            ) ** 2
            if norm_d <= 1.0:
                min_nearby_road_y = min(min_nearby_road_y, s["y"])
        elev_m = wb["elevationMeters"]
        if min_nearby_road_y < 1e8 and elev_m > min_nearby_road_y - 2.0:
            elev_m = round(min_nearby_road_y - 2.5, 1)
        water_bodies.append(
            {
                "id": wb["id"],
                "centerX": round(cx, 1),
                "centerZ": round(cz, 1),
                "elevationMeters": round(elev_m, 1),
                "radiusX": round(wb["radiusX"], 1),
                "radiusZ": round(wb["radiusZ"], 1),
            }
        )

    # 5. Detect guardrails (>20% downhill drop over first 25m on paved roads) + debounce
    raw_gr_l: List[bool] = []
    raw_gr_r: List[bool] = []
    for i, s in enumerate(samples):
        if not profile["isPavedRoad"]:
            raw_gr_l.append(False)
            raw_gr_r.append(False)
        else:
            drop_l_pct = (s["y"] - left_elevs_all[i][1]) / 25.0 * 100.0
            drop_r_pct = (s["y"] - right_elevs_all[i][1]) / 25.0 * 100.0
            raw_gr_l.append(drop_l_pct > 20.0)
            raw_gr_r.append(drop_r_pct > 20.0)

    def debounce_bools(arr: List[bool]) -> List[bool]:
        out = list(arr)
        # Fill 1-sample holes & remove isolated 1-sample blips for clean guardrail runs
        for i in range(1, len(arr) - 1):
            if arr[i - 1] and arr[i + 1]:
                out[i] = True
            elif not arr[i - 1] and not arr[i + 1]:
                out[i] = False
        return out

    gr_l = debounce_bools(raw_gr_l)
    gr_r = debounce_bools(raw_gr_r)

    # 6. Assemble corridorSamples
    corridor_samples: List[Dict[str, Any]] = []
    for i, s in enumerate(samples):
        # Use ±60m point coordinate for side landcover evaluation
        l_lat, l_lon = sample_coords_l[i][2]
        r_lat, r_lon = sample_coords_r[i][2]
        l_lc = classify_side_landcover(
            rid,
            profile,
            left_elevs_all[i],
            s["y"],
            l_lat,
            l_lon,
            water_bodies,
            origin_lat,
            origin_lon,
        )
        r_lc = classify_side_landcover(
            rid,
            profile,
            right_elevs_all[i],
            s["y"],
            r_lat,
            r_lon,
            water_bodies,
            origin_lat,
            origin_lon,
        )
        corridor_samples.append(
            {
                "distanceMeters": round(s["distanceMeters"], 1),
                "x": round(s["x"], 2),
                "y": round(s["y"], 2),
                "z": round(s["z"], 2),
                "headingDegrees": round(s["headingDegrees"], 2),
                "gradePercent": round(s["gradePercent"], 2),
                "leftOffsets": LEFT_OFFSETS,
                "leftElevations": [round(e, 1) for e in left_elevs_all[i]],
                "rightOffsets": RIGHT_OFFSETS,
                "rightElevations": [round(e, 1) for e in right_elevs_all[i]],
                "leftLandcover": l_lc,
                "rightLandcover": r_lc,
                "leftGuardrail": gr_l[i],
                "rightGuardrail": gr_r[i],
            }
        )

    # 7. Attach real Bay Area landmarks within 12 km of ANY point along the route
    landmarks: List[Dict[str, Any]] = []
    for lm in BAY_AREA_LANDMARKS:
        min_d = min(
            haversine_m(s["lat"], s["lon"], lm["lat"], lm["lon"]) for s in samples
        )
        if min_d <= lm["maxDistMeters"]:
            lx, lz = enu_from_lat_lon(lm["lat"], lm["lon"], origin_lat, origin_lon)
            if lm["fixedY"] is not None:
                ly = float(lm["fixedY"])
            else:
                sampled_y = dem.sample(lm["lat"], lm["lon"])
                ly = float(sampled_y) if sampled_y is not None else 0.0
            landmarks.append(
                {
                    "id": lm["id"],
                    "kind": lm["kind"],
                    "name": lm["name"],
                    "x": round(lx, 1),
                    "y": round(ly, 1),
                    "z": round(lz, 1),
                    "yawDegrees": round(float(lm["yawDegrees"]), 1),
                    "scale": round(float(lm["scale"]), 2),
                    "primaryColorHex": lm["primaryColorHex"],
                }
            )

    return {
        "schemaVersion": 1,
        "routeId": rid,
        "biome": profile["biome"],
        "atmosphere": profile["atmosphere"],
        "originLat": round(origin_lat, 6),
        "originLon": round(origin_lon, 6),
        "hasOceanWater": bool(profile["hasOceanWater"]),
        "waterLevelMeters": round(float(profile["waterLevelMeters"]), 1),
        "roadWidthMeters": round(float(profile["roadWidthMeters"]), 1),
        "hasCenterline": bool(profile["hasCenterline"]),
        "corridorSamples": corridor_samples,
        "landmarks": landmarks,
        "waterBodies": water_bodies,
    }


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Build BayRide 3D World Packs (<routeId>_world.json) from AWS Terrarium DEM."
    )
    parser.add_argument(
        "--routes",
        help="Comma-separated route IDs to build (default: all 20 bundled routes).",
    )
    parser.add_argument(
        "--step",
        type=float,
        default=30.0,
        help="Corridor sample spacing in meters (default: 30.0).",
    )
    parser.add_argument(
        "--zoom",
        type=int,
        default=14,
        help="AWS Terrarium DEM zoom level (default: 14, ~7.5m/px).",
    )
    parser.add_argument(
        "--tile-cache",
        default="/tmp/bayride_terrarium_cache",
        help="Local cache dir for downloaded Terrarium PNG tiles.",
    )
    args = parser.parse_args()

    route_filter = set(args.routes.split(",")) if args.routes else None
    route_files = sorted(glob.glob(os.path.join(ROUTES_DIR, "*.json")))
    os.makedirs(IOS_OUT_DIR, exist_ok=True)
    os.makedirs(ANDROID_OUT_DIR, exist_ok=True)

    dem = TerrariumDemSampler(zoom=args.zoom, cache_dir=args.tile_cache)
    t0 = time.time()
    total_bytes = 0
    total_samples = 0

    print(
        f"Building 3D World Packs (z={args.zoom} Terrarium DEM, step={args.step}m)...",
        flush=True,
    )
    print(
        f"{'Route ID':23s} {'Biome':17s} {'Atmos':12s} {'Smpl':>4s} {'GR%':>5s} {'Landmarks':36s} {'Water':14s} {'KB':>6s}"
    )

    built = 0
    for fpath in route_files:
        with open(fpath, "r", encoding="utf-8") as fh:
            rt_json = json.load(fh)
        rid = rt_json["id"]
        if route_filter and rid not in route_filter:
            continue

        # Keep 30m resolution on routes <= 12km and 38m on long 13-28km epics
        # so total bundle stays compact (< 3 MB per platform) while retaining crisp detail
        route_step = args.step
        if args.step == 30.0 and float(rt_json.get("totalDistanceMeters") or 0.0) > 12500.0:
            route_step = 38.0
        world = build_world_pack(rt_json, dem, step_m=route_step)
        # Compact JSON keeps total size ~2.5 MB per platform while staying fast to parse
        payload = json.dumps(world, separators=(",", ":"), ensure_ascii=False) + "\n"
        payload_bytes = payload.encode("utf-8")

        fname = f"{rid}_world.json"
        for out_dir in (IOS_OUT_DIR, ANDROID_OUT_DIR):
            with open(os.path.join(out_dir, fname), "w", encoding="utf-8") as fh:
                fh.write(payload)

        n_s = len(world["corridorSamples"])
        gr_pct = (
            100.0
            * sum(
                1
                for cs in world["corridorSamples"]
                if cs["leftGuardrail"] or cs["rightGuardrail"]
            )
            / max(1, n_s)
        )
        lm_str = ",".join(lm["id"] for lm in world["landmarks"]) or "-"
        wb_str = (
            ",".join(wb["id"] for wb in world["waterBodies"])
            or ("ocean" if world["hasOceanWater"] else "-")
        )
        total_bytes += len(payload_bytes)
        total_samples += n_s
        built += 1
        print(
            f"{rid:23s} {world['biome']:17s} {world['atmosphere']:12s} {n_s:4d} {gr_pct:4.0f}% "
            f"{lm_str[:36]:36s} {wb_str[:14]:14s} {len(payload_bytes)/1024:6.1f}",
            flush=True,
        )

    print(
        f"\nBuilt {built} World Packs ({total_samples:,} corridor samples total) in {time.time() - t0:.1f}s "
        f"[DEM tiles downloaded={dem.downloads}, cached={dem.cache_hits}]"
    )
    print(
        f"Total disk size per platform: {total_bytes/1024:.1f} KB ({total_bytes/1024/1024:.2f} MB)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
