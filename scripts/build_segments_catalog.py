#!/usr/bin/env python3
"""Build and validate BayRide's curated Bay Area cycling segments catalog.

Reads the 20 bundled route JSON files in BayRide/Resources/Routes/*.json,
aligns each segment strictly to the route geometry, computes exact elevation
and grade metrics from the route points, assigns Strava climb categories (0..5),
and writes byte-identical JSON to both:
  - BayRide/Resources/Segments/bay_area_segments.json
  - android/app/src/main/assets/segments/bay_area_segments.json

IMPORTANT: Every non-null `stravaSegmentId` was verified directly via web search
against a real `strava.com/segments/<id>` or canonical 50 Epic Climbs / VeloViewer
entry. Local segments without a confirmed exact Strava URL use
`stravaSegmentId: null` and `verifiedStravaId: false`.
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
ROUTES_DIR = ROOT / "BayRide" / "Resources" / "Routes"
IOS_OUT = ROOT / "BayRide" / "Resources" / "Segments" / "bay_area_segments.json"
ANDROID_OUT = ROOT / "android" / "app" / "src" / "main" / "assets" / "segments" / "bay_area_segments.json"

GENERATED_AT = "2026-12-23T00:00:00Z"

# Expected set of all 20 bundled routes.
EXPECTED_ROUTES = [
    "hawk_hill",
    "twin_peaks",
    "presidio_lands_end",
    "mount_tamalpais",
    "paradise_loop",
    "bofax_alpine_dam",
    "marin_headlands_loop",
    "tennessee_valley",
    "old_la_honda",
    "sawyer_camp",
    "kings_mountain",
    "canada_road",
    "tunitas_creek",
    "page_mill",
    "montebello",
    "mount_hamilton",
    "highway_9_saratoga",
    "mount_diablo",
    "tunnel_grizzly_peak",
    "redwood_pinehurst",
]

# Segment definitions anchored to each road-locked route's exact geometry.
# `start` and `end` are target distances in meters; `None` for end means route end.
SEGMENT_SPECS: list[dict[str, Any]] = [
    # 1. Hawk Hill
    {
        "id": "hawk_hill_climb",
        "routeId": "hawk_hill",
        "stravaSegmentId": 229781,
        "name": "Hawk Hill",
        "start": 0.0,
        "end": None,
        "verifiedStravaId": True,
    },
    # 2. Twin Peaks
    {
        "id": "twin_peaks_summit",
        "routeId": "twin_peaks",
        "stravaSegmentId": 141497,
        "name": "Twin Peaks",
        "start": 0.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "twin_peaks_final_pitch",
        "routeId": "twin_peaks",
        "stravaSegmentId": None,
        "name": "Twin Peaks (Final Switchback to Summit)",
        "start": 3900.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 3. Presidio & Lands End
    {
        "id": "presidio_lincoln_climb",
        "routeId": "presidio_lands_end",
        "stravaSegmentId": None,
        "name": "Lincoln Blvd (Crissy Field to Overlook)",
        "start": 0.0,
        "end": 2457.0,
        "verifiedStravaId": False,
    },
    {
        "id": "presidio_lands_end_headland",
        "routeId": "presidio_lands_end",
        "stravaSegmentId": None,
        "name": "Lands End (Baker Beach to Legion of Honor)",
        "start": 3752.0,
        "end": 5997.0,
        "verifiedStravaId": False,
    },
    # 4. Mount Tamalpais
    {
        "id": "mt_tam_panoramic_to_east_peak",
        "routeId": "mount_tamalpais",
        "stravaSegmentId": None,
        "name": "Panoramic Hwy & Ridgecrest to East Peak",
        "start": 4618.0,
        "end": 12478.0,
        "verifiedStravaId": False,
    },
    {
        "id": "mt_tam_upper_ridgecrest",
        "routeId": "mount_tamalpais",
        "stravaSegmentId": None,
        "name": "East Peak Summit Push",
        "start": 9459.0,
        "end": 12478.0,
        "verifiedStravaId": False,
    },
    # 5. Paradise Loop
    {
        "id": "paradise_tiburon_waterfront",
        "routeId": "paradise_loop",
        "stravaSegmentId": None,
        "name": "Paradise Drive (Tiburon Waterfront)",
        "start": 1459.0,
        "end": 13489.0,
        "verifiedStravaId": False,
    },
    {
        "id": "paradise_north_return",
        "routeId": "paradise_loop",
        "stravaSegmentId": None,
        "name": "Paradise Drive (Return to Mill Valley)",
        "start": 14579.0,
        "end": 25394.0,
        "verifiedStravaId": False,
    },
    # 6. BoFax / Alpine Dam
    {
        "id": "bofax_alpine_dam_to_west_peak",
        "routeId": "bofax_alpine_dam",
        "stravaSegmentId": 627936,
        "name": "Tam Alpine Dam to West Peak",
        "start": 12957.0,
        "end": 22062.0,
        "verifiedStravaId": True,
    },
    {
        "id": "bofax_fairfax_climb",
        "routeId": "bofax_alpine_dam",
        "stravaSegmentId": None,
        "name": "Bolinas-Fairfax (Fairfax to Ridge)",
        "start": 231.0,
        "end": 6384.0,
        "verifiedStravaId": False,
    },
    # 7. Marin Headlands Loop
    {
        "id": "marin_headlands_hawk_hill",
        "routeId": "marin_headlands_loop",
        "stravaSegmentId": 229781,
        "name": "Hawk Hill",
        "start": 0.0,
        "end": 2856.0,
        "verifiedStravaId": True,
    },
    {
        "id": "marin_headlands_mccullough",
        "routeId": "marin_headlands_loop",
        "stravaSegmentId": None,
        "name": "McCullough Rd Climb",
        "start": 9227.0,
        "end": 11300.0,
        "verifiedStravaId": False,
    },
    # 8. Tennessee Valley
    {
        "id": "tennessee_valley_miwok_climb",
        "routeId": "tennessee_valley",
        "stravaSegmentId": None,
        "name": "Miwok Fire Road Climb",
        "start": 1228.0,
        "end": 3747.0,
        "verifiedStravaId": False,
    },
    # 9. Old La Honda
    {
        "id": "olh_bridge_to_mailboxes",
        "routeId": "old_la_honda",
        "stravaSegmentId": 8109834,
        "name": "Old La Honda (Bridge to Mailboxes)",
        "start": 116.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "olh_lower_redwoods",
        "routeId": "old_la_honda",
        "stravaSegmentId": None,
        "name": "Old La Honda (Lower Redwoods)",
        "start": 116.0,
        "end": 3683.0,
        "verifiedStravaId": False,
    },
    # 10. Sawyer Camp Trail
    {
        "id": "sawyer_camp_reservoir_corridor",
        "routeId": "sawyer_camp",
        "stravaSegmentId": None,
        "name": "Sawyer Camp Trail (San Andreas to Dam)",
        "start": 3549.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 11. Kings Mountain
    {
        "id": "kings_mountain_climb",
        "routeId": "kings_mountain",
        "stravaSegmentId": 1334338,
        "name": "Kings Mountain Road (Stop Sign to Stop Sign)",
        "start": 304.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "kings_mountain_upper_redwoods",
        "routeId": "kings_mountain",
        "stravaSegmentId": None,
        "name": "Kings Mountain (Upper Redwoods to Skyline)",
        "start": 3113.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 12. Cañada Road
    {
        "id": "canada_road_filoli_stretch",
        "routeId": "canada_road",
        "stravaSegmentId": None,
        "name": "Cañada Road (Woodside to Filoli)",
        "start": 0.0,
        "end": 3049.0,
        "verifiedStravaId": False,
    },
    {
        "id": "canada_road_crystal_springs_rise",
        "routeId": "canada_road",
        "stravaSegmentId": None,
        "name": "Cañada Road (Crystal Springs Finish Rise)",
        "start": 7387.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 13. Tunitas Creek
    {
        "id": "tunitas_creek_full_climb",
        "routeId": "tunitas_creek",
        "stravaSegmentId": 7220061,
        "name": "Tunitas Creek Road",
        "start": 700.0,
        "end": 14629.0,
        "verifiedStravaId": True,
    },
    {
        "id": "tunitas_creek_redwood_steep",
        "routeId": "tunitas_creek",
        "stravaSegmentId": None,
        "name": "Tunitas Creek (Bike Hut to Steep Pitch)",
        "start": 3973.0,
        "end": 10049.0,
        "verifiedStravaId": False,
    },
    # 14. Page Mill
    {
        "id": "page_mill_full_climb",
        "routeId": "page_mill",
        "stravaSegmentId": 794318,
        "name": "Page Mill Road",
        "start": 0.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "page_mill_upper_wall",
        "routeId": "page_mill",
        "stravaSegmentId": None,
        "name": "Page Mill (Upper Steep Section)",
        "start": 8500.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 15. Montebello
    {
        "id": "montebello_full_climb",
        "routeId": "montebello",
        "stravaSegmentId": 627158,
        "name": "Montebello Road",
        "start": 23.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "montebello_upper_ridge",
        "routeId": "montebello",
        "stravaSegmentId": None,
        "name": "Upper Montebello to Ridge Gate",
        "start": 3655.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 16. Mount Hamilton
    {
        "id": "mount_hamilton_official_climb",
        "routeId": "mount_hamilton",
        "stravaSegmentId": 7447638,
        "name": "Mt. Hamilton (Official to Gate)",
        "start": 4819.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "mount_hamilton_final_switchbacks",
        "routeId": "mount_hamilton",
        "stravaSegmentId": None,
        "name": "Mt. Hamilton (Final Switchbacks to Lick)",
        "start": 18975.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 17. Highway 9 Saratoga
    {
        "id": "highway_9_saratoga_to_skyline",
        "routeId": "highway_9_saratoga",
        "stravaSegmentId": 611172,
        "name": "Highway 9 (Saratoga to Skyline)",
        "start": 0.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "highway_9_upper_climb",
        "routeId": "highway_9_saratoga",
        "stravaSegmentId": None,
        "name": "Highway 9 (Upper Redwood Grade to Gap)",
        "start": 5975.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 18. Mount Diablo
    {
        "id": "mount_diablo_south_gate",
        "routeId": "mount_diablo",
        "stravaSegmentId": 5674211,
        "name": "Diablo South (South Gate to Summit)",
        "start": 980.0,
        "end": None,
        "verifiedStravaId": True,
    },
    {
        "id": "mount_diablo_junction_to_summit",
        "routeId": "mount_diablo",
        "stravaSegmentId": None,
        "name": "Mt. Diablo (Junction to Summit Wall)",
        "start": 9811.0,
        "end": None,
        "verifiedStravaId": False,
    },
    # 19. Tunnel Road & Grizzly Peak
    {
        "id": "tunnel_road_climb",
        "routeId": "tunnel_grizzly_peak",
        "stravaSegmentId": 5816161,
        "name": "Tunnel Road",
        "start": 398.0,
        "end": 5832.0,
        "verifiedStravaId": True,
    },
    {
        "id": "grizzly_peak_north_push",
        "routeId": "tunnel_grizzly_peak",
        "stravaSegmentId": None,
        "name": "Grizzly Peak Overlooks",
        "start": 9080.0,
        "end": 10612.0,
        "verifiedStravaId": False,
    },
    # 20. Redwood & Pinehurst Canyon
    {
        "id": "pinehurst_canyon_climb",
        "routeId": "redwood_pinehurst",
        "stravaSegmentId": None,
        "name": "Pinehurst Road Canyon Climb",
        "start": 30.0,
        "end": 6724.0,
        "verifiedStravaId": False,
    },
    {
        "id": "pinehurst_upper_switchbacks",
        "routeId": "redwood_pinehurst",
        "stravaSegmentId": None,
        "name": "Upper Pinehurst to Skyline Blvd",
        "start": 3591.0,
        "end": 6724.0,
        "verifiedStravaId": False,
    },
]


def interpolate_point(points: list[dict[str, Any]], distance_m: float) -> dict[str, float]:
    """Linearly interpolate latitude, longitude, and elevationMeters at distance_m."""
    if distance_m <= points[0]["distanceMeters"]:
        p = points[0]
        return {
            "latitude": float(p["latitude"]),
            "longitude": float(p["longitude"]),
            "elevationMeters": float(p["elevationMeters"]),
        }
    if distance_m >= points[-1]["distanceMeters"]:
        p = points[-1]
        return {
            "latitude": float(p["latitude"]),
            "longitude": float(p["longitude"]),
            "elevationMeters": float(p["elevationMeters"]),
        }

    for i in range(len(points) - 1):
        a = points[i]
        b = points[i + 1]
        da = float(a["distanceMeters"])
        db = float(b["distanceMeters"])
        if da <= distance_m <= db:
            span = db - da
            t = 0.0 if span <= 0 else (distance_m - da) / span
            return {
                "latitude": float(a["latitude"]) + (float(b["latitude"]) - float(a["latitude"])) * t,
                "longitude": float(a["longitude"]) + (float(b["longitude"]) - float(a["longitude"])) * t,
                "elevationMeters": float(a["elevationMeters"]) + (float(b["elevationMeters"]) - float(a["elevationMeters"])) * t,
            }

    p = points[-1]
    return {
        "latitude": float(p["latitude"]),
        "longitude": float(p["longitude"]),
        "elevationMeters": float(p["elevationMeters"]),
    }


def positive_elevation_gain(points: list[dict[str, Any]], start_m: float, end_m: float) -> float:
    """Sum positive elevation deltas between start_m and end_m along route points."""
    start_p = interpolate_point(points, start_m)
    end_p = interpolate_point(points, end_m)
    seq = [start_p["elevationMeters"]]
    for p in points:
        d = float(p["distanceMeters"])
        if start_m < d < end_m:
            seq.append(float(p["elevationMeters"]))
    seq.append(end_p["elevationMeters"])
    gain = 0.0
    for i in range(len(seq) - 1):
        delta = seq[i + 1] - seq[i]
        if delta > 0:
            gain += delta
    return gain


def strava_climb_category(distance_m: float, average_grade_pct: float) -> int:
    """Return Strava climb category (0=none, 1=Cat 4, 2=Cat 3, 3=Cat 2, 4=Cat 1, 5=HC)."""
    if distance_m < 500.0 or average_grade_pct < 3.0:
        return 0
    score = distance_m * average_grade_pct
    if score >= 80000.0:
        return 5
    if score >= 64000.0:
        return 4
    if score >= 32000.0:
        return 3
    if score >= 16000.0:
        return 2
    if score >= 8000.0:
        return 1
    return 0


def build_catalog() -> dict[str, Any]:
    routes: dict[str, dict[str, Any]] = {}
    for route_file in sorted(ROUTES_DIR.glob("*.json")):
        with route_file.open("r", encoding="utf-8") as fh:
            data = json.load(fh)
        routes[data["id"]] = data

    missing = set(EXPECTED_ROUTES) - set(routes.keys())
    if missing:
        raise RuntimeError(f"Missing expected route files: {sorted(missing)}")

    segments: list[dict[str, Any]] = []
    seen_ids: set[str] = set()

    for spec in SEGMENT_SPECS:
        rid = spec["routeId"]
        if rid not in routes:
            raise RuntimeError(f"Unknown routeId: {rid}")
        route = routes[rid]
        total_dist = float(route["totalDistanceMeters"])
        points = route["points"]

        start_d = math.ceil(max(0.0, float(spec["start"])) * 10.0) / 10.0
        raw_end = total_dist if spec["end"] is None else float(spec["end"])
        end_d = math.floor(min(total_dist, raw_end) * 10.0) / 10.0
        if not (0.0 <= start_d < end_d <= total_dist):
            raise RuntimeError(f"Invalid range for {spec['id']}: {start_d}..{end_d} vs {total_dist}")

        start_pt = interpolate_point(points, start_d)
        end_pt = interpolate_point(points, end_d)
        dist = round(end_d - start_d, 1)
        avg_grade = ((end_pt["elevationMeters"] - start_pt["elevationMeters"]) / dist) * 100.0
        elev_gain = positive_elevation_gain(points, start_d, end_d)
        category = strava_climb_category(dist, avg_grade)

        strava_id = spec["stravaSegmentId"]
        verified = bool(spec["verifiedStravaId"])
        if verified != (strava_id is not None):
            raise RuntimeError(f"Inconsistent stravaSegmentId/verifiedStravaId for {spec['id']}")
        if spec["id"] in seen_ids:
            raise RuntimeError(f"Duplicate segment id: {spec['id']}")
        seen_ids.add(spec["id"])

        segments.append(
            {
                "id": spec["id"],
                "routeId": rid,
                "stravaSegmentId": strava_id,
                "name": spec["name"],
                "startDistanceMeters": start_d,
                "endDistanceMeters": end_d,
                "distanceMeters": dist,
                "averageGradePercent": round(avg_grade, 1),
                "elevationGainMeters": round(elev_gain, 1),
                "climbCategory": category,
                "startLatitude": round(start_pt["latitude"], 6),
                "startLongitude": round(start_pt["longitude"], 6),
                "endLatitude": round(end_pt["latitude"], 6),
                "endLongitude": round(end_pt["longitude"], 6),
                "verifiedStravaId": verified,
            }
        )

    return {
        "version": 1,
        "generatedAt": GENERATED_AT,
        "segments": segments,
    }


def validate(catalog: dict[str, Any], routes: dict[str, dict[str, Any]]) -> None:
    assert catalog["version"] == 1
    assert isinstance(catalog["generatedAt"], str)
    segs = catalog["segments"]
    assert isinstance(segs, list) and len(segs) >= 20

    required_keys = {
        "id",
        "routeId",
        "stravaSegmentId",
        "name",
        "startDistanceMeters",
        "endDistanceMeters",
        "distanceMeters",
        "averageGradePercent",
        "elevationGainMeters",
        "climbCategory",
        "startLatitude",
        "startLongitude",
        "endLatitude",
        "endLongitude",
        "verifiedStravaId",
    }

    by_route: dict[str, int] = {rid: 0 for rid in EXPECTED_ROUTES}
    for s in segs:
        assert set(s.keys()) == required_keys, f"Schema mismatch in {s['id']}: {set(s.keys())}"
        rid = s["routeId"]
        assert rid in routes, f"Unknown routeId {rid}"
        by_route[rid] += 1
        total_dist = float(routes[rid]["totalDistanceMeters"])
        assert 0.0 <= s["startDistanceMeters"] < s["endDistanceMeters"] <= total_dist, (
            f"Out of bounds {s['id']}: {s['startDistanceMeters']}..{s['endDistanceMeters']} > {total_dist}"
        )
        assert math.isclose(
            s["distanceMeters"], s["endDistanceMeters"] - s["startDistanceMeters"], abs_tol=0.2
        ), f"Distance mismatch in {s['id']}"
        assert 0 <= s["climbCategory"] <= 5 and isinstance(s["climbCategory"], int)
        assert isinstance(s["verifiedStravaId"], bool)
        if s["verifiedStravaId"]:
            assert isinstance(s["stravaSegmentId"], int) and s["stravaSegmentId"] > 0
        else:
            assert s["stravaSegmentId"] is None

    for rid, count in by_route.items():
        assert count >= 1, f"Route {rid} has no segments"


def main() -> None:
    catalog = build_catalog()
    routes = {}
    for route_file in sorted(ROUTES_DIR.glob("*.json")):
        with route_file.open("r", encoding="utf-8") as fh:
            d = json.load(fh)
        routes[d["id"]] = d

    validate(catalog, routes)

    payload = json.dumps(catalog, indent=2, ensure_ascii=False) + "\n"
    IOS_OUT.parent.mkdir(parents=True, exist_ok=True)
    ANDROID_OUT.parent.mkdir(parents=True, exist_ok=True)
    IOS_OUT.write_text(payload, encoding="utf-8")
    ANDROID_OUT.write_text(payload, encoding="utf-8")

    # Byte-identical check & reload check
    ios_bytes = IOS_OUT.read_bytes()
    android_bytes = ANDROID_OUT.read_bytes()
    assert ios_bytes == android_bytes, "Output files are not byte-identical!"
    reloaded = json.loads(ios_bytes.decode("utf-8"))
    validate(reloaded, routes)

    segs = reloaded["segments"]
    verified = [s for s in segs if s["verifiedStravaId"]]
    distinct_strava_ids = sorted({s["stravaSegmentId"] for s in verified})
    routes_with_verified = sorted({s["routeId"] for s in verified})
    print(f"Wrote {len(segs)} segments across {len(EXPECTED_ROUTES)} routes ({len(ios_bytes)} bytes, byte-identical).")
    print(f"Verified Strava segments: {len(verified)} ({len(distinct_strava_ids)} distinct IDs across {len(routes_with_verified)} routes).")
    for s in segs:
        sid = str(s["stravaSegmentId"]) if s["stravaSegmentId"] is not None else "local"
        print(
            f"  {s['routeId']:20s} | {s['id']:34s} | strava={sid:8s} | "
            f"{s['startDistanceMeters']:7.1f}-{s['endDistanceMeters']:7.1f}m ({s['distanceMeters']:6.1f}m) | "
            f"+{s['elevationGainMeters']:6.1f}m | {s['averageGradePercent']:4.1f}% | cat={s['climbCategory']}"
        )


if __name__ == "__main__":
    main()
