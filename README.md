# BayRide

Cross-platform **iOS / iPadOS**, **macOS**, and **Android** indoor cycling app with unified parity across the full ecosystem of smart bikes, smart & classic trainers, power meters, sensors, bike computers, and cycling accessories — featuring **60fps procedural 3D Bay Area worlds** (Metal on Apple, OpenGL ES on Android), **3D satellite/terrain chase-cam riding** (Apple MapKit 3D / MapLibre GL), **live gradient & tilt simulation**, **structured ERG workouts**, **ghost racing & live segments**, **Apple Health / Health Connect** sync, **Strava OAuth + binary `.FIT` uploads**, and a **Bike Computer BLE Sensor Bridge**.

### Verified Build & Test Status
| Platform | Target / Suite | Tests | Compiler Warnings |
| --- | --- | --- | --- |
| **macOS** (`macOS 14.0+`) | `BayRideMac` (`BayRideMacTests`) | **128 / 128 passed** | **0** |
| **iOS / iPadOS** (`iOS 17.0+`) | `BayRide` (`BayRideTests`) | **118 / 118 passed** | **0** |
| **Android** (`minSdk 26`, `targetSdk 36`) | `testDebugUnitTest assembleDebug` | **113 / 113 passed** (17 suites) | **0** |

## Supported Cycling Devices (323 Devices, 86 Brands, 8 Categories)
Shared across **iOS, macOS, and Android** — open **Sensors & Settings → Supported Devices** to browse, filter, and search the full catalog:
- **Smart Bikes (45) & Smart Trainers (74)** — Wahoo KICKR / KICKR BIKE / MOVE / CORE / SNAP, **Garmin Tacx NEO 2T / 3M / Bike Plus / Flux**, Elite Justo / Direto / Suito, Saris H3 / Hammer, Stages SB20, Wattbike Atom, Concept2 BikeErg (PM5), Keiser M3i (passive broadcast), **Echelon Connect** bikes, JetBlack, Zwift Hub, Magene, and more via **Bluetooth FTMS**, **ANT+ FE-C over BLE**, **Wahoo Legacy**, **Echelon proprietary BLE**, and **PM5 / Keiser**.
- **Classic Trainers (15) + 12 Virtual Power Curves** — Kurt Kinetic Road Machine & **Rock and Roll**, Saris Fluid2 & **Magneto**, **Tacx Boost / Blue Matic / Blue Motion**, **Elite Qubo Fluid / Novo Force**, generic fluid/magnetic trainers, and rollers driven by any BLE speed sensor with selectable wheel circumference and cubic virtual power curves.
- **Power Meters (43) (PowerMatch & Calibration)** — Favero Assioma, Garmin Rally, Stages, Quarq, SRM, 4iiii, Rotor, Wahoo POWRLINK, Power2Max, Sigeyi, XCadey, and more with **PowerMatch** priority, **zero-offset calibration**, and **L/R pedal balance**.
- **Speed & Cadence Sensors (20) (CSC `0x1816`)** — Dedicated wheel/crank/combo sensors with wraparound kinematics and configurable tire circumference presets.
- **Heart Rate Monitors (43) (HRM `0x180D`)** — Chest straps, optical armbands, and watches with live BPM, **HRV (RMSSD)** from RR intervals, and sensor contact detection.
- **Bike Computers (57) & `.FIT` Exchange** — Broadcast live **Power (CPS) + Speed/Cadence (CSC) + Heart Rate (HRM)** directly to Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura, and Bryton Rider head units via the **BLE Sensor Bridge**, plus **import `.GPX` / `.FIT` routes** and **export `.FIT` courses** from any route launch sheet.
- **Accessories (26)** — Wahoo **KICKR HEADWIND** (Off / Manual / HR / Speed modes), **Elite Sterzo Smart** steering, **Zwift Play / Click / Ride** virtual shifting & controllers, **CORE Body Temperature** (`0x1809`), **Electronic Shifting** (Shimano Di2 / SRAM AXS / Campagnolo EPS), **BLE Cycling Radar**, **Muscle Oxygen (`SmO2`)** (Moxy / Train.Red), and **Tire Pressure (`TPMS`)** (TyreWiz / Zipp AXS).

### Garmin Tacx NEO 2T Smart (T2875) — First-Class Support
- **Dual-Channel FTMS + ANT+ FE-C Control**: Connects via Bluetooth FTMS (`FIT Mfg ID 89 / Product ID 2875`) while retaining an **ANT+ FE-C over BLE** side-band channel for manufacturer-specific commands, user weight/wheel configuration (Pages 50 & 55), and device identification (Pages 17 / 80 / 81).
- **Road Feel Surface Vibration (ANT+ FE-C Page 252 / `0xFC`)**: Dynamically translates route surface types into NEO haptic vibration patterns (`Off`, `Concrete Plates`, `Cattle Grid`, `Soft/Hard Cobbles`, `Brick Road`, `Off-Road`, `Gravel`, `Ice`, `Wooden Boards`) with a **0–100% intensity slider**, **toggle**, and **quick-test surface pills** (`Off`, `Cobbles`, `Gravel`, `Boards`) in **Sensors & Settings**, plus a live `ROAD FEEL` HUD pill during rides.
- **Downhill Drive (`-5%` to `+25%`, 2,200 W max)**: Full grade range protection prevents zeroed/stubbed FTMS inclination characteristics from clamping NEO downhill or steep climb resistance.
- **Capacitive L/R Pedal Balance**: Captures built-in NEO left/right pedal balance from Cycling Power Measurement notifications even when FTMS Indoor Bike Data or ANT+ FE-C is active; an external Power Meter automatically takes priority via **PowerMatch**.
- **Zero-Calibration Operation**: No spindown or zero-offset calibration required.
- **Simulator Preset**: Test Road Feel, Downhill Drive, and L/R balance without hardware using the **`Garmin Tacx NEO 2T Smart`** preset (`-demoPreset garmin_tacx_neo_2t` on Apple, `-e demoPreset garmin_tacx_neo_2t` on Android).

### Protocols & Virtual Power Curves
- **Echelon Proprietary BLE** (`ECHELON`): Handshake packet sequence, cadence/resistance telemetry parsing, and wattage estimation for Echelon Connect smart bikes.
- **Electronic Shifting** (`SHIFT`): Live gear labels for **Shimano Di2** and **SRAM AXS** (and Campagnolo EPS profiles) displayed in the Accessory dashboard and Ride HUD.
- **BLE Cycling Radar** (`RADAR`): Parses approaching vehicle threat counts, threat levels, and nearest vehicle distance (meters) in the Accessory dashboard.
- **Muscle Oxygen (`SmO2`)** (`SmO2`): Parses **Moxy** / **Train.Red** tissue oxygenation percentages with live dashboard & HUD badges.
- **Tire Pressure (`TPMS`)** (`TPMS`): Decodes **SRAM TyreWiz / Zipp AXS** PSI readings in the Accessory dashboard.
- **ANT+ FE-C Extended Pages**: General Settings (Page 17 / `0x11`), Manufacturer Info (Page 80 / `0x50`), Product Info (Page 81 / `0x51`), and Tacx Road Surface (Page 252 / `0xFC`).
- **12 Virtual Power Curves**: `kurt_kinetic_road_machine`, `kurt_kinetic_rock_and_roll`, `saris_fluid2`, `saris_magneto`, `tacx_boost`, `tacx_blue_matic`, `tacx_blue_motion`, `elite_qubo_fluid`, `elite_novo_force`, and generic fluid/magnetic/roller curves.

## Included Bay Area Routes, World3D Packs & Segments
All three platforms bundle the same **20 Bay Area routes** (`BayRide/Resources/Routes/` & `android/app/src/main/assets/routes/`), **20 matching World3D terrain/biome packs** (`BayRide/Resources/World3D/` & `android/app/src/main/assets/world3d/`), and the **Bay Area segments catalog** (`bay_area_segments.json`). Generated from real-world OpenStreetMap bike/road routing (`routing.openstreetmap.de`) and smoothed USGS 3DEP / EPQS elevation data (with Open-Meteo fallback):

| Route | Region | Distance | Gain | Difficulty | Surface |
| --- | --- | --- | --- | --- | --- |
| **Alpine Dam & Bolinas-Fairfax** | Marin County | 23.1 km | +854 m | Epic | Rough Pavement |
| **Cañada Road Rollers** | Woodside / Peninsula | 11.8 km | +89 m | Easy | Smooth Asphalt |
| **Hawk Hill Climb** | Marin Headlands | 2.9 km | +156 m | Moderate | Smooth Asphalt |
| **Highway 9 to Saratoga Gap** | Saratoga / South Bay | 11.2 km | +653 m | Hard | Smooth Asphalt |
| **Kings Mountain Road** | Woodside / Peninsula | 7.6 km | +500 m | Hard | Smooth Asphalt |
| **Marin Headlands & Bunker Loop** | Marin Headlands | 12.7 km | +344 m | Hard | Smooth Asphalt |
| **Montebello Road** | Cupertino / South Bay | 8.3 km | +409 m | Hard | Rough Pavement |
| **Mount Diablo Summit** | East Bay | 17.3 km | +989 m | Epic | Smooth Asphalt |
| **Mount Hamilton (Lick Observatory)** | San Jose / South Bay | 29.8 km | +1324 m | Epic | Smooth Asphalt |
| **Mount Tamalpais East Peak** | Marin County | 14.9 km | +624 m | Epic | Smooth Asphalt |
| **Old La Honda Road** | Woodside / Peninsula | 5.4 km | +405 m | Hard | Rough Pavement |
| **Page Mill Road** | Palo Alto / South Bay | 14.9 km | +710 m | Hard | Smooth Asphalt |
| **Paradise Loop** | Tiburon Peninsula | 27.4 km | +257 m | Moderate | Smooth Asphalt |
| **Presidio & Lands End Coastal** | San Francisco | 8.4 km | +199 m | Moderate | Smooth Asphalt |
| **Redwood & Pinehurst Canyon** | Oakland Hills / East Bay | 8.2 km | +239 m | Moderate | Rough Pavement |
| **Sawyer Camp Trail** | Crystal Springs / Peninsula | 10.9 km | +36 m | Easy | Smooth Asphalt |
| **Tennessee Valley & Miwok Fire Rd** | Marin Headlands | 10.6 km | +370 m | Hard | Gravel |
| **Tunitas Creek Climb** | Coastside / Peninsula | 15.2 km | +617 m | Epic | Rough Pavement |
| **Tunnel Road & Grizzly Peak** | Berkeley Hills / East Bay | 11.2 km | +420 m | Hard | Smooth Asphalt |
| **Twin Peaks Summit** | San Francisco | 5.9 km | +253 m | Moderate | Smooth Asphalt |

You can also import custom **`.gpx`** or **`.fit`** routes, open **`.gpx` / `.fit` / `.bayride-ghost`** files directly from the OS (file associations on iOS, macOS, and Android), export any route as a **`.fit` course** for your bike computer from the route launch sheet, and share local rides as **`.bayride-ghost`** files.

## Getting Started on iPad / iPhone (`BayRide`)
1. Open `BayRide.xcodeproj` in Xcode.
2. Select the **BayRide** target → **Signing & Capabilities** → choose your Apple Developer / Personal Team.
3. Connect your iPad or iPhone (or run in the Simulator using the built-in **Virtual Bike Simulator** with 7 selectable hardware presets).
4. Make sure **HealthKit** capability is enabled (already configured in `BayRide/App/BayRide.entitlements`).
5. File associations (`CFBundleDocumentTypes`, `UTExportedTypeDeclarations`, and `UTImportedTypeDeclarations`) support opening `.gpx`, `.fit`, and `.bayride-ghost` files directly via `.onOpenURL` with user-facing error alerts.

### Build & Test Commands (iOS)
```bash
xcodegen generate

xcodebuild -project BayRide.xcodeproj -scheme BayRide \
  -destination 'platform=iOS Simulator,id=<SIM_ID>' \
  -derivedDataPath /tmp/BayRideDerivedData-ios test
```

## Pairing Your Sensors & Bike Computer
1. Open **Sensors & Settings**.
2. Turn off **Use Virtual Bike Simulator** (or choose one of the 7 presets to test tilt, Road Feel, L/R balance, and virtual shifting).
3. Tap **Scan for Cycling Devices** (toggle **Broad Scan (All BLE)** and filter by category if needed) and tap any discovered sensor to pair it into its slot. You can connect a trainer, power meter, speed/cadence sensor, HRM, bike computer, and accessories simultaneously.
4. Optional: Enable **Bike Computer Integration → BLE Sensor Bridge** so your Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura, or Bryton computer can record BayRide telemetry alongside BayRide.
5. Pick any Bay Area route and start riding:
   - **SIM Mode**: sends live grade (clamped to your hardware's supported range), surface rolling resistance (`Crr`), and Tacx NEO Road Feel vibration patterns.
   - **ERG Mode**: holds target power from built-in structured workouts (or manual ±5 W targets) and levels tilt-capable bikes to `0%`.

## Apple Health & Strava Setup
- **Apple Health (iOS)**: In **Sensors → Apple Health Integration**, tap **Enable** and allow read/write access. Completed rides save as indoor cycling workouts with device metadata and 1 Hz samples for **power, cadence, speed, distance, active calories, heart rate**, plus optional virtual **Bay Area GPS route** geometry.
- **Strava (iOS, macOS, Android)**:
  1. Visit [strava.com/settings/api](https://www.strava.com/settings/api) and create a free API application.
  2. Set **Authorization Callback Domain** to `bayride.app`.
  3. Enter your **Client ID** and **Client Secret** in **Sensors → Strava OAuth & .FIT Upload**, then tap **Connect**.
  4. Use the **Sync** button next to **Starred Segments** to refresh segment PRs/KOMs on demand; Strava responses are cached locally for 7 days and wiped on disconnect.
  5. Finished rides are encoded into standard binary **Garmin `.FIT` 2.0** files (with GPS, altitude, power, cadence, heart rate, grade, `device_info` metadata, lap & session summaries, and CRC-16 checksums) and uploaded as `VirtualRide` with `trainer=0` so Strava renders the Bay Area map.

## Regenerating Route Data & Xcode Project
```bash
python3 scripts/fetch_bay_area_routes.py
xcodegen generate
```

---

## macOS App (`BayRideMac`)
Native macOS desktop app (`com.bayride.mac`, macOS 14.0+) sharing the core cycling engine, 3D graphics stack, and bundled routes/world packs/segments with iOS:
- **Native `NavigationSplitView` sidebar** — Quick switching across **Routes**, **Workouts**, **History**, **Sensors & Settings**, and **Supported Devices**, with a live connected-sensor / BLE bridge status card.
- **60fps Metal 3D world** — Full-window `MTKView` procedural Bay Area cycling environment with drag-to-look (`interactiveLook`, double-tap to reset), atmospheric lighting presets, road/chase/drone cameras, steep-climb callout pill, landmark & pacer gap pills, and inline **Pacer** dock toggle.
- **MapKit 3D chase cam** — Realistic satellite/hybrid/standard 3D elevation maps with grade-colored route polyline, smooth heading tracking, and swappable 3D World / Map3D PiP cards featuring the **`CompassGradeChip`** heading + live grade overlay.
- **Full CoreBluetooth cycling stack & Virtual Bike Simulator** — FTMS, ANT+ FE-C (incl. Tacx Road Feel), Wahoo Legacy, Echelon, CPS, CSC, HRM, accessories, BLE Sensor Bridge (waits for GATT `didAdd` callbacks before advertising), and 7 hardware simulator presets.
- **File associations & `NSSavePanel` export** — Open `.gpx`, `.fit`, and `.bayride-ghost` files directly via `.onOpenURL` with error alerts; save `.FIT` courses, completed `.FIT` activities, and `.bayride-ghost` files via `NSSavePanel` with surfaced copy/export error feedback.
- **IOKit display sleep guard** — Prevents idle display sleep during active riding sessions via reference-counted power assertions.
- **Strava OAuth** — Authorize via `ASWebAuthenticationSession` (`bayride://` callback), manual Starred Segments `Sync` button, platform-aware `StravaRoutesImportSheet` sizing (`560×620` min), and binary `.FIT` 2.0 `VirtualRide` uploads.
- **HealthKit gracefully omitted on macOS** — Unavailable with clear inline status messaging; use Strava or `.FIT` export instead.

### Menu Bar Keyboard Shortcuts
| Shortcut | Menu | Action |
| --- | --- | --- |
| `⌘I` | File | Import GPX / FIT Route… |
| `⌘1`–`⌘5` | Navigate | Switch between Routes, Workouts, History, Sensors & Settings, and Supported Devices |
| `⌘P` | Ride | Pause / Resume active ride |
| `⌘E` | Ride | Toggle SIM / ERG mode |
| `⌘]` / `⌘[` | Ride | ERG target +5 W / −5 W |
| `⌥⌘→` | Ride | Skip current workout interval |
| `⇧⌘E` | Ride | Finish ride… |
| `⌘M` | View | Toggle 3D World / 3D Map |
| `⌘K` | View | Cycle active camera (World or Map) |
| `⌘L` | View | Cycle 3D World atmosphere (with session override) or Map style (in 3D Map mode) |
| `⌥⌘P` | View | Toggle Picture-in-Picture overlay |
| `⌥⌘G` | View | Toggle virtual pacer |
| `⌥⌘S` | View | Toggle Virtual Bike Simulator controls |

### Build & Test Commands (macOS)
```bash
xcodegen generate

# Build & run shared BayRideTests + macOS MacPlatformTests (128/128)
xcodebuild -project BayRide.xcodeproj -scheme BayRideMac \
  -destination 'platform=macOS' \
  -derivedDataPath /tmp/BayRideDerivedData-mac test
```

### Demo Launch Arguments (iOS & macOS)
Pass launch arguments directly to the executable (`BayRide.app/Contents/MacOS/BayRide`) or via Xcode Scheme arguments:
- `-demoScreen`: `routes` | `workouts` | `history` | `settings` (`sensors`) | `catalog` | `cockpit` | `summary`
- `-demoRoute`: route id (defaults: `hawk_hill` for cockpit, `old_la_honda` for summary)
- `-demoPreset`: simulator hardware preset id (e.g. `garmin_tacx_neo_2t`)
- `-demoCockpitMode`: `world` / `3d` / `world3d` | `map` / `map3d` / `3dmap`
- `-demoWorldCamera`: `roadpov` (`pov`/`road`/`fpv`) | `riderchase` (`chase`/`rider`) | `drone` (`scenicdrone`/`scenic`)
- `-demoAtmosphere`: `goldencoast` (`golden`) | `crispmorning` (`morning`) | `redwoodmist` (`mist`) | `sunsetridge` (`sunset`)
- `-demoCameraPreset`: `street3d` | `lowaero` | `chase3d` | `overview`
- `-demoProgress`: `0.0..1.0` (default `0.45`)
- `-demoPower`: watts (default `268`)
- `-demoGhost`: `pr` | `kom` | `wkg`
- `-demoSegment`: `approaching` | `active` | `completed`
- `-demoShowPiP`, `-demoPacer`, `-demoHideSimDrawer`

Example:
```bash
/tmp/BayRideDerivedData-mac/Build/Products/Debug/BayRide.app/Contents/MacOS/BayRide \
  -demoScreen cockpit -demoRoute hawk_hill -demoPreset garmin_tacx_neo_2t \
  -demoCockpitMode world3d -demoWorldCamera riderchase -demoProgress 0.45 -demoPower 268
```

---

## Android App (`android/`)
Full Kotlin + Jetpack Compose parity port (`com.bayride.app`, `minSdk 26`, `compileSdk 36`, `targetSdk 36`) sharing the full 323-device ecosystem, 20 Bay Area routes, 20 World3D packs, and segments catalog:
- **OpenGL ES 3D World & MapLibre GL 3D cockpit** (`org.maplibre.gl:android-sdk-opengl:13.8.0`) — Procedural Bay Area 3D world with drag-to-look, atmospheric lighting, road/chase/drone cameras, virtual pacer (`0.82 × FTP`, rubber-band `[-45 m, +65 m]`), landmark & pacer gap pills, Esri satellite/hybrid/street 3D chase maps (`Low Aero` / `Road POV` / `3D Chase` / `Overview`), and swappable **3D World / Map3D PiP** cards with `CompassGradeChip`.
- **Full Multi-Slot BLE Ecosystem & Device Catalog** — In-app **Supported Devices** directory (323 devices, 86 brands, 8 categories), 7-slot multi-sensor dashboard with live protocol/battery/accessory telemetry, **Broad Scan** + category filters, **PowerMatch**, 12 classic trainer virtual power curves + wheel circumference presets, **Tacx NEO 2T Road Feel** (Page 252 toggle, 0–100% slider, quick-test pills, live HUD pill), **Echelon**, **Di2/AXS**, **Radar**, **SmO2**, **TPMS**, **Headwind**, **Sterzo**, **CORE**, and **7 simulator hardware presets**.
- **BLE Sensor Bridge (`BLUETOOTH_ADVERTISE`)** — Serialized GATT peripheral server advertising CPS (`0x1818`), CSC (`0x1816`), and optional HRM (`0x180D`) to bike computers with API 31+ runtime permission handling and graceful degradation.
- **Route, Ghost & `.FIT` 2.0 Parity** — Full binary **`.FIT` course/activity import** (`FitFileDecoder`) and **export** (`FitFileEncoder` with `device_info` Global 23 records), `.gpx`/`.fit` `ACTION_VIEW` intent filters, `.bayride-ghost` codec with timed `.FIT` import (`GhostFileCodec`), **Health Connect** workout/route sync, and **Strava OAuth 2.0** (`CustomTabsIntent`).
- **Tablet/Wide Navigation & Ride Detail** — Responsive `NavigationRail` on wide screens with live sensor status footer, `DEVICES USED` card on `RideDetailScreen`, dynamic `deviceDisplayLabel`, and unavailable Health Connect helper text.

### Environment & Build
```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="/opt/homebrew/opt/openjdk/bin:$ANDROID_HOME/platform-tools:$HOME/.local/bin:$PATH"

cd android
./gradlew testDebugUnitTest assembleDebug
```
Debug APK output: `android/app/build/outputs/apk/debug/app-debug.apk`. Verified: **113 / 113 unit tests passed** across **17 test suites**, **0 compiler warnings, 0 compiler errors**.

### Health Connect & Strava Setup (Android)
- **Health Connect**: Tap **Enable** in **Sensors → Health Connect** (installs/opens `com.google.android.apps.healthdata` if required). Permissions rationale is registered via `PermissionsRationaleActivity` and the Android 14+ `ViewPermissionUsageActivity` alias.
- **Strava OAuth**: Create an API app at [strava.com/settings/api](https://www.strava.com/settings/api) with Authorization Callback Domain `bayride.app`, enter Client ID & Secret in **Sensors → Strava OAuth & .FIT Upload**, and tap **Connect** (redirects back to `bayride://bayride.app/strava/callback`).

### Demo Launch Intent Extras (Android)
Useful for jumping straight to any screen or seeded cockpit state via `adb shell am start`:
- `demoScreen`: `routes` | `workouts` | `history` | `settings` (`sensors`) | `catalog` | `cockpit` | `summary`
- `demoRoute`: route id (defaults: `hawk_hill` for cockpit, `old_la_honda` for summary)
- `demoPreset`: simulator hardware preset id (e.g. `garmin_tacx_neo_2t`)
- `demoCameraPreset`: `street3d` | `lowaero` | `chase3d` | `overview`
- `demoCockpitMode`: `world` / `3d` / `world3d` | `map` / `map3d` / `3dmap`
- `demoWorldCamera`: `roadpov` (`pov`/`road`/`fpv`) | `riderchase` (`chase`/`rider`) | `drone` (`scenicdrone`/`scenic`)
- `demoAtmosphere`: `goldencoast` (`golden`) | `crispmorning` (`morning`) | `redwoodmist` (`mist`) | `sunsetridge` (`sunset`)
- `demoWorkout`: optional built-in workout id (e.g. `olh_sweet_spot_40`)
- `demoProgress`: float/string `0.0..1.0` (default `0.45`)
- `demoPower`: int/string watts (default `268`)
- `demoGhost`: `pr` | `kom` | `wkg`
- `demoSegment`: `approaching` | `active` | `completed`
- `demoShowPiP`, `demoPacer`, `demoHideSimDrawer`

Example:
```bash
adb shell am start -n com.bayride.app/.MainActivity \
  -e demoScreen cockpit -e demoRoute hawk_hill -e demoPreset garmin_tacx_neo_2t \
  -e demoCockpitMode world3d -e demoWorldCamera riderchase --ef demoProgress 0.45 --ei demoPower 268 --ez demoHideSimDrawer true
```
