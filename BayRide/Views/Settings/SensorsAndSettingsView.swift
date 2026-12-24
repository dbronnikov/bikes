import SwiftUI
import CoreBluetooth

private enum ScanCategoryFilter: String, CaseIterable, Identifiable {
    case all = "All"
    case bikesTrainers = "Bikes & Trainers"
    case power = "Power"
    case speedCadence = "Speed/Cadence"
    case hrm = "HRM"
    case computers = "Computers"
    case accessories = "Accessories"

    var id: String { rawValue }

    func matches(_ sensor: DiscoveredSensor) -> Bool {
        switch self {
        case .all:
            return true
        case .bikesTrainers:
            return sensor.category == .smartBike || sensor.category == .smartTrainer || sensor.category == .classicTrainer
        case .power:
            return sensor.category == .powerMeter
        case .speedCadence:
            return sensor.category == .speedCadence
        case .hrm:
            return sensor.category == .heartRateMonitor
        case .computers:
            return sensor.category == .bikeComputer
        case .accessories:
            return sensor.category == .accessory
        }
    }
}

struct SensorsAndSettingsView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var bluetooth: BluetoothManager
    @EnvironmentObject private var simulator: BikeSimulator
    @EnvironmentObject private var bridge: BikeComputerBridge
    @EnvironmentObject private var healthKit: HealthKitService
    @EnvironmentObject private var strava: StravaService

    @State private var selectedScanFilter: ScanCategoryFilter = .all
    @State private var showCatalog = false
    @State private var manualResistancePercent: Double = 25
    @State private var isConnectingStrava = false
    @State private var isSyncingSegments = false
    @State private var isRequestingHK = false
    @State private var integrationAlert: String?

    private let primarySlots: [SensorSlot] = [
        .controllableTrainer,
        .powerMeter,
        .cadenceSensor,
        .speedSensor,
        .heartRateMonitor,
        .accessory,
        .bikeComputer
    ]

    private var filteredDiscoveredSensors: [DiscoveredSensor] {
        bluetooth.discoveredSensors
            .filter { selectedScanFilter.matches($0) }
            .sorted { $0.rssi > $1.rssi }
    }

    private var hasFanAccessory: Bool {
        bluetooth.connectedDevices.values.contains { $0.capabilities.supportsFanControl }
    }

    private var brandCount: Int {
        Set(DeviceCatalog.allProfiles.map(\.brand)).count
    }

    private var roadFeelQuickPatterns: [TacxRoadSurfacePattern] {
        [.off, .cobblestonesSoft, .gravel, .woodenBoards]
    }

    var body: some View {
        NavigationStack {
            Form {
                // MARK: Supported Devices Directory
                Section {
                    NavigationLink {
                        DeviceCatalogView()
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .fill(Color.cyan.opacity(0.18))
                                    .frame(width: 38, height: 38)
                                Image(systemName: "sensor.tag.radiowaves.forward.fill")
                                    .foregroundStyle(.cyan)
                                    .font(.subheadline.weight(.bold))
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(DeviceCatalog.allProfiles.count) Supported Devices")
                                    .font(.headline)
                                    .foregroundStyle(.white)
                                Text("Browse \(brandCount) brands across \(DeviceCategory.allCases.count) categories • Smart bikes, trainers, sensors & accessories")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                } header: {
                    Text("Hardware Directory")
                }

                // MARK: Virtual Simulator Mode
                Section {
                    Toggle("Use Virtual Bike Simulator", isOn: $simulator.isEnabled)
                    if simulator.isEnabled {
                        Picker("Hardware Preset", selection: $simulator.activePresetId) {
                            ForEach(BikeSimulator.presets) { preset in
                                Text("\(preset.manufacturer) \(preset.model)").tag(preset.id)
                            }
                        }
                        .onChange(of: simulator.activePresetId) { _, newValue in
                            appState.profile.simulatorPresetId = newValue
                        }

                        simulatorPresetSummary(simulator.activePreset)

                        VStack(alignment: .leading, spacing: 4) {
                            Text("Default Power: \(Int(simulator.targetSimulatedPowerWatts)) W")
                                .font(.caption)
                            Slider(value: $simulator.targetSimulatedPowerWatts, in: 0...500, step: 5)
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Default Cadence: \(Int(simulator.targetSimulatedCadenceRPM)) rpm")
                                .font(.caption)
                            Slider(value: $simulator.targetSimulatedCadenceRPM, in: 50...115, step: 1)
                        }
                    }
                } header: {
                    Text("Virtual Simulator Mode")
                } footer: {
                    Text("Turn this off when riding physical hardware. BayRide automatically falls back to Simulator mode if no power source is connected.")
                }

                // MARK: Multi-Slot Connected Sensors Dashboard
                Section {
                    let activeSlots = primarySlots.filter { slot in
                        bluetooth.connectedDevices[slot] != nil ||
                        (bluetooth.slotStates[slot] != nil && bluetooth.slotStates[slot] != .disconnected)
                    }

                    if activeSlots.isEmpty {
                        HStack(spacing: 10) {
                            Image(systemName: "antenna.radiowaves.left.and.right.slash")
                                .foregroundStyle(.secondary)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("No Physical Sensors Connected")
                                    .font(.subheadline.weight(.medium))
                                Text("Scan below to pair a smart bike, trainer, power meter, speed/cadence sensor, HRM, or accessory.")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 4)
                    } else {
                        ForEach(activeSlots) { slot in
                            connectedSlotRow(slot: slot)
                        }

                        if bluetooth.connectedDevices.count >= 2 {
                            Button(role: .destructive) {
                                bluetooth.disconnectAll()
                            } label: {
                                HStack {
                                    Spacer()
                                    Label("Disconnect All Sensors", systemImage: "xmark.circle")
                                        .font(.subheadline.weight(.semibold))
                                    Spacer()
                                }
                            }
                        }
                    }
                } header: {
                    HStack {
                        Text("Connected Sensors")
                        Spacer()
                        let proto = bluetooth.activeProtocolBadge
                        if bluetooth.hasAnyPowerSource && !proto.isEmpty {
                            Text("ACTIVE: \(proto)")
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(ProtocolBadgeView.badgeColor(forLabel: proto))
                        }
                    }
                } footer: {
                    Text("Power source: \(bluetooth.powerSourceLabel) • \(bluetooth.lastControlMessage)")
                }

                // MARK: Unified Multi-Protocol BLE Scanner
                Section {
                    Button {
                        if bluetooth.isScanning {
                            bluetooth.stopScanning()
                        } else {
                            bluetooth.startScanning()
                        }
                    } label: {
                        HStack {
                            Image(systemName: bluetooth.isScanning ? "stop.circle.fill" : "antenna.radiowaves.left.and.right")
                                .foregroundStyle(bluetooth.isScanning ? .red : .cyan)
                            Text(bluetooth.isScanning ? "Stop Scanning" : "Scan for Cycling Devices")
                            Spacer()
                            if bluetooth.isScanning { ProgressView() }
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(bluetooth.bluetoothState != .poweredOn)

                    Toggle("Broad Scan (All BLE)", isOn: $bluetooth.scanAllBLEDevices)

                    if bluetooth.bluetoothState != .poweredOn {
                        Text("Bluetooth status: \(btStateLabel(bluetooth.bluetoothState))")
                            .font(.caption)
                            .foregroundStyle(.orange)
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(ScanCategoryFilter.allCases) { filter in
                                let isSelected = selectedScanFilter == filter
                                Button {
                                    selectedScanFilter = filter
                                } label: {
                                    Text(filter.rawValue)
                                        .font(.caption2.weight(.bold))
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(isSelected ? Color.cyan : Color.white.opacity(0.08), in: Capsule())
                                        .foregroundStyle(isSelected ? .black : .white.opacity(0.88))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                    .listRowInsets(EdgeInsets(top: 6, leading: 12, bottom: 6, trailing: 12))

                    if filteredDiscoveredSensors.isEmpty {
                        Text(
                            bluetooth.isScanning
                                ? "Searching nearby BLE devices…"
                                : "Tap Scan to discover FTMS, ANT+ FE-C, Echelon, CPS, CSC, HRM, PM5, Keiser, Di2/AXS, Radar, SmO2 & cycling accessories."
                        )
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    } else {
                        ForEach(filteredDiscoveredSensors) { sensor in
                            discoveredSensorRow(sensor)
                        }
                    }
                } header: {
                    Text("Multi-Protocol BLE Scanner")
                }

                // MARK: Bike Computer Integration (BLE Bridge)
                Section {
                    Toggle(
                        "Enable BLE Sensor Bridge",
                        isOn: Binding(
                            get: { bridge.isEnabled },
                            set: { enabled in
                                appState.profile.enableBikeComputerBridge = enabled
                                if enabled {
                                    bridge.startBroadcasting()
                                } else {
                                    bridge.stopBroadcasting()
                                }
                            }
                        )
                    )

                    HStack {
                        Text("Broadcast Name")
                        Spacer()
                        TextField("BayRide Bridge", text: $bridge.broadcastName)
                            .multilineTextAlignment(.trailing)
                            .autocorrectionDisabled()
                    }

                    Toggle("Broadcast Heart Rate", isOn: $bridge.broadcastHeartRate)
                        .onChange(of: bridge.broadcastHeartRate) { _, _ in
                            if bridge.isEnabled {
                                bridge.startBroadcasting()
                            }
                        }

                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Circle()
                                    .fill(bridge.state.isActive ? Color.green : Color.secondary)
                                    .frame(width: 8, height: 8)
                                Text(bridge.state.label)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(bridge.state.isActive ? .green : .secondary)
                            }
                            Text(bridge.statusMessage)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 2) {
                            Text("\(bridge.subscriberCount) connected")
                                .font(.caption.weight(.semibold).monospacedDigit())
                            Text("\(bridge.packetsSent) packets")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                } header: {
                    Text("Bike Computer Integration")
                } footer: {
                    Text("Broadcasts standard BLE Power (CPS), Speed/Cadence (CSC), and optional Heart Rate so Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura, and Bryton head units can pair directly.")
                }

                // MARK: Sensor & Calibration Settings
                Section {
                    Toggle("PowerMatch (Prefer Power Meter)", isOn: $appState.profile.preferPowerMeterSource)

                    Picker("Wheel Circumference", selection: $appState.profile.wheelCircumferenceMM) {
                        ForEach(WheelCircumferencePreset.presets) { preset in
                            Text("\(preset.label) (\(preset.millimeters) mm)").tag(preset.millimeters)
                        }
                    }

                    Picker("Classic Trainer Power Curve", selection: $appState.profile.classicTrainerCurveId) {
                        ForEach(VirtualPowerLibrary.allCurves) { curve in
                            Text("\(curve.brand) \(curve.name)").tag(curve.id)
                        }
                    }

                    if hasFanAccessory || bluetooth.fanSpeedPercent > 0 {
                        Picker("Headwind Fan Mode", selection: $appState.profile.headwindMode) {
                            ForEach(HeadwindControlMode.allCases) { mode in
                                Text(mode.displayName).tag(mode)
                            }
                        }
                    }

                    Toggle("Tacx NEO Road Feel", isOn: $appState.profile.roadFeelEnabled)

                    if appState.profile.roadFeelEnabled {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text("Road Feel Intensity")
                                Spacer()
                                Text("\(Int((appState.profile.roadFeelIntensity * 100).rounded()))%")
                                    .monospacedDigit()
                                    .foregroundStyle(.orange)
                            }
                            Slider(value: $appState.profile.roadFeelIntensity, in: 0.0...1.0, step: 0.05)
                        }
                    }

                    if bluetooth.supportsRoadFeel || (simulator.isEnabled && simulator.activePreset.supportsRoadFeel) {
                        let useSimRoadFeel = simulator.isEnabled && simulator.activePreset.supportsRoadFeel
                        let activePattern = useSimRoadFeel ? simulator.activeRoadSurfacePattern : bluetooth.activeRoadSurfacePattern
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Quick-Test Surface")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                            HStack(spacing: 6) {
                                ForEach(roadFeelQuickPatterns) { pattern in
                                    let isSelected = activePattern == pattern
                                    Button {
                                        let intensity = Int((appState.profile.roadFeelIntensity * 100.0).rounded())
                                        if useSimRoadFeel {
                                            simulator.applyRoadSurface(pattern: pattern, intensityPercent: intensity)
                                        } else {
                                            bluetooth.setRoadSurface(pattern: pattern, intensityPercent: intensity)
                                        }
                                    } label: {
                                        Text(pattern.shortName)
                                            .font(.caption2.weight(.bold))
                                            .lineLimit(1)
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 6)
                                            .background(isSelected ? Color.orange : Color.white.opacity(0.08), in: Capsule())
                                            .foregroundStyle(isSelected ? .black : .white.opacity(0.88))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(.vertical, 2)
                    }
                } header: {
                    Text("Sensor & Calibration Settings")
                } footer: {
                    Text(VirtualPowerLibrary.curve(id: appState.profile.classicTrainerCurveId).description)
                }

                // MARK: Rider & Bike Profile
                Section("Rider & Bike Profile") {
                    Picker("Units", selection: $appState.profile.unitSystem) {
                        ForEach(UnitSystem.allCases) { unit in
                            Text(unit.displayName).tag(unit)
                        }
                    }

                    Stepper(value: $appState.profile.ftpWatts, in: 80...550, step: 5) {
                        HStack {
                            Text("FTP")
                            Spacer()
                            Text("\(appState.profile.ftpWatts) W")
                                .monospacedDigit()
                                .foregroundStyle(.cyan)
                        }
                    }

                    Stepper(value: $appState.profile.maxHeartRate, in: 120...220, step: 1) {
                        HStack {
                            Text("Max Heart Rate")
                            Spacer()
                            Text("\(appState.profile.maxHeartRate) bpm")
                                .monospacedDigit()
                                .foregroundStyle(.pink)
                        }
                    }

                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("Rider Weight")
                            Spacer()
                            Text(appState.profile.formatWeightKg(appState.profile.riderWeightKg))
                                .monospacedDigit()
                                .foregroundStyle(.secondary)
                        }
                        Slider(value: $appState.profile.riderWeightKg, in: 40...125, step: 0.5)
                    }

                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("Trainer Difficulty (Grade / Tilt Feel)")
                            Spacer()
                            Text("\(Int((appState.profile.trainerDifficulty * 100).rounded()))%")
                                .monospacedDigit()
                                .foregroundStyle(.cyan)
                        }
                        Slider(value: $appState.profile.trainerDifficulty, in: 0.25...1.0, step: 0.05)
                    }

                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text("Downhill Grade Scale")
                            Spacer()
                            Text("\(Int((appState.profile.downhillGradeScale * 100).rounded()))%")
                                .monospacedDigit()
                                .foregroundStyle(.secondary)
                        }
                        Slider(value: $appState.profile.downhillGradeScale, in: 0.0...1.0, step: 0.1)
                    }

                    Toggle("3-Second Power Smoothing", isOn: $appState.profile.powerSmoothing3s)
                }

                // MARK: 3D World Engine Preferences
                Section {
                    Picker("Default Cockpit Mode", selection: $appState.profile.preferredCockpitMode) {
                        ForEach(CockpitViewMode.allCases) { mode in
                            Text(mode.displayName).tag(mode)
                        }
                    }

                    Picker("Default 3D Camera", selection: $appState.profile.preferredWorldCamera) {
                        ForEach(WorldCameraMode.allCases) { cam in
                            Text(cam.displayName).tag(cam)
                        }
                    }

                    Picker("Sky & Atmosphere", selection: Binding(
                        get: { appState.profile.preferredWorldAtmosphere },
                        set: { appState.profile.preferredWorldAtmosphere = $0 }
                    )) {
                        Text("Route Default").tag(Optional<WorldAtmosphere>.none)
                        ForEach(WorldAtmosphere.allCases) { atm in
                            Text(atm.displayName).tag(Optional(atm))
                        }
                    }

                    Toggle("Virtual 3D Pacer Cyclist", isOn: $appState.profile.showVirtualPacer)
                    Toggle("Show Mini-Map / World PiP", isOn: $appState.profile.showCockpitPiP)
                } header: {
                    Text("3D Cycling World")
                } footer: {
                    Text("Renders real Bay Area USGS topography, procedural asphalt & gravel roads, biome flora, and iconic landmarks locally at 60fps via Metal — 100% offline with zero ongoing API costs.")
                }

                // MARK: Apple Health
                Section {
                    HStack {
                        Image(systemName: "heart.text.square.fill")
                            .font(.title2)
                            .foregroundStyle(healthKit.isAvailable ? .pink : .secondary)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Apple Health (HealthKit)")
                                .font(.headline)
                            Text(
                                healthKit.isAvailable
                                    ? healthKit.statusMessage
                                    : "Unavailable on macOS — use Strava or .FIT export"
                            )
                            .font(.caption)
                            .foregroundStyle(healthKit.isAuthorized ? .green : .secondary)
                        }
                        Spacer()
                        if isRequestingHK {
                            ProgressView()
                        } else if healthKit.isAvailable && !healthKit.isAuthorized {
                            Button("Enable") {
                                Task { await enableHealthKit() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(.pink)
                        }
                    }

                    if healthKit.isAvailable {
                        Toggle("Auto-Save Finished Rides", isOn: $appState.profile.autoSaveHealthKit)
                        Toggle("Attach Bay Area GPS Route", isOn: $appState.profile.attachVirtualRouteToHealthKit)

                        if healthKit.isAuthorized {
                            Button("Sync FTP from Apple Health") {
                                Task {
                                    if let ftp = await healthKit.fetchLatestFTP() {
                                        appState.profile.ftpWatts = ftp
                                        integrationAlert = "Updated FTP to \(ftp) W from Apple Health."
                                    } else {
                                        integrationAlert = "No FTP record found in Apple Health."
                                    }
                                }
                            }
                        }
                    }
                } header: {
                    Text("Apple Health Integration")
                }

                // MARK: Strava Integration
                Section {
                    HStack {
                        Image(systemName: "flame.fill")
                            .font(.title2)
                            .foregroundStyle(.orange)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Text("Strava")
                                    .font(.headline)
                                if strava.isConnected && strava.isSubscriber {
                                    Text("PRO")
                                        .font(.system(size: 9, weight: .black))
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(Color.orange.opacity(0.26), in: Capsule())
                                        .overlay(Capsule().stroke(Color.orange.opacity(0.6), lineWidth: 0.8))
                                        .foregroundStyle(.orange)
                                }
                            }
                            Text(strava.statusMessage)
                                .font(.caption)
                                .foregroundStyle(strava.isConnected ? .green : .secondary)
                        }
                        Spacer()
                        if isConnectingStrava {
                            ProgressView()
                        } else if strava.isConnected {
                            Button("Disconnect", role: .destructive) {
                                strava.disconnect()
                            }
                            .buttonStyle(.bordered)
                        } else {
                            Button("Connect") {
                                Task { await connectStrava() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(.orange)
                        }
                    }

                    TextField("Strava API Client ID", text: $strava.clientId)
                        .platformNumericKeyboard()
                        .autocorrectionDisabled()
                    SecureField("Strava API Client Secret", text: $strava.clientSecret)
                        .autocorrectionDisabled()
                        .platformNoAutocapitalization()

                    Picker("Activity Type", selection: $appState.profile.stravaSportType) {
                        Text("Virtual Ride (Recommended)").tag("VirtualRide")
                        Text("Outdoor Ride").tag("Ride")
                    }
                    Toggle("Auto-Upload Finished Rides", isOn: $appState.profile.autoUploadStrava)

                    if strava.isConnected && strava.needsScopeUpgrade {
                        Button {
                            Task {
                                do {
                                    try await strava.upgradeScope()
                                    integrationAlert = "Strava permissions upgraded for Segments & Routes!"
                                } catch StravaError.cancelled {
                                    return
                                } catch {
                                    integrationAlert = error.localizedDescription
                                }
                            }
                        } label: {
                            Label("Upgrade Permissions for Segments & Routes", systemImage: "lock.shield.fill")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.orange)
                        }
                    }

                    if strava.isConnected {
                        HStack {
                            Label("Starred Segments", systemImage: "star.fill")
                                .font(.subheadline)
                                .foregroundStyle(.yellow)
                            Spacer()
                            Text("\(strava.starredSegments.count)")
                                .font(.subheadline.weight(.semibold).monospacedDigit())
                                .foregroundStyle(.secondary)
                            if !strava.needsScopeUpgrade {
                                Button {
                                    Task { await syncStarredSegments() }
                                } label: {
                                    if isSyncingSegments {
                                        ProgressView().controlSize(.small)
                                    } else {
                                        Label("Sync", systemImage: "arrow.clockwise")
                                            .font(.caption.weight(.semibold))
                                    }
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                .disabled(isSyncingSegments)
                            }
                        }

                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("7-Day Segment Cache")
                                    .font(.subheadline)
                                Text("\(strava.cachedEntryCount) cached item\(strava.cachedEntryCount == 1 ? "" : "s") • Auto-expires after 7 days")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Button("Clear Strava Cache", role: .destructive) {
                                strava.clearCache()
                                integrationAlert = "Cleared cached Strava segment and route data."
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                    }
                } header: {
                    Text("Strava OAuth & .FIT Upload")
                } footer: {
                    Text("In strava.com/settings/api, set Authorization Callback Domain to: \(StravaService.callbackDomain). Rides upload as binary .FIT files with GPS, power, cadence, heart rate, elevation, and connected device metadata. Privacy: Segment and route metadata fetched from Strava is cached locally for up to 7 days, wiped on disconnect, never exported for sharing, and leaderboards open directly in Strava.")
                }
            }
            .platformGroupedFormStyle()
            .navigationTitle("Sensors & Settings")
            .navigationDestination(isPresented: $showCatalog) {
                DeviceCatalogView()
            }
            .onAppear {
                if appState.showDeviceCatalogDemo {
                    appState.showDeviceCatalogDemo = false
                    showCatalog = true
                }
            }
            .onChange(of: appState.showDeviceCatalogDemo) { _, shouldShow in
                if shouldShow {
                    appState.showDeviceCatalogDemo = false
                    showCatalog = true
                }
            }
            .alert("BayRide", isPresented: Binding(
                get: { integrationAlert != nil },
                set: { if !$0 { integrationAlert = nil } }
            )) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(integrationAlert ?? "")
            }
        }
    }

    // MARK: - Subviews

    private func simulatorPresetSummary(_ preset: SimulatorHardwarePreset) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            WrappingFlowLayout(spacing: 6, lineSpacing: 4) {
                ProtocolBadgeView(protocolKind: preset.protocolKind, compact: true)
                if preset.supportsTilt {
                    simCapPill("Tilt \(Int(preset.minGradePercent))/+\(Int(preset.maxGradePercent))%")
                }
                if preset.supportsRoadFeel {
                    simCapPill("Road Feel")
                }
                if preset.supportsDownhillDrive {
                    simCapPill("Downhill")
                }
                if preset.supportsLeftRightBalance {
                    simCapPill("L/R Bal")
                }
                if preset.supportsVirtualShifting {
                    simCapPill("Shift")
                }
                if preset.hasEmbeddedHR {
                    simCapPill("Embedded HR")
                }
            }
            Text(preset.description)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 2)
    }

    private func simCapPill(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 9, weight: .bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Color.white.opacity(0.09), in: Capsule())
            .foregroundStyle(.white.opacity(0.85))
    }

    @ViewBuilder
    private func connectedSlotRow(slot: SensorSlot) -> some View {
        let info = bluetooth.connectedDevices[slot]
        let state = bluetooth.slotStates[slot] ?? (info != nil ? .ready : .disconnected)

        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: info?.category.iconName ?? slot.iconName)
                    .font(.headline)
                    .foregroundStyle(state.isConnected ? .green : .orange)
                    .frame(width: 28)

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(info?.name ?? slot.displayName)
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                        if let proto = info?.protocolUsed {
                            ProtocolBadgeView(protocolKind: proto, compact: true)
                        }
                    }

                    let subParts = [info?.brand, info?.model].compactMap { $0 }.filter { !$0.isEmpty }
                    HStack(spacing: 6) {
                        Circle()
                            .fill(state.isConnected ? Color.green : Color.orange)
                            .frame(width: 6, height: 6)
                        Text(state.label)
                            .foregroundStyle(state.isConnected ? .green : .orange)
                        if !subParts.isEmpty {
                            Text("• \(subParts.joined(separator: " "))")
                                .foregroundStyle(.secondary)
                        }
                    }
                    .font(.caption2)
                }

                Spacer()

                if let battery = info?.batteryPercent {
                    Label("\(battery)%", systemImage: batterySymbol(for: battery))
                        .font(.caption2.weight(.semibold).monospacedDigit())
                        .foregroundStyle(battery <= 15 ? .red : .secondary)
                }
            }

            // Live telemetry readout per slot
            if state.isConnected {
                slotTelemetryReadout(slot: slot, info: info)
            }

            // Controls row (Calibrate, Headwind mode, Disconnect)
            HStack(spacing: 8) {
                if slot == .powerMeter || (info?.capabilities.supportsCalibration == true && slot == .controllableTrainer) {
                    Button {
                        bluetooth.calibratePowerMeter()
                    } label: {
                        Label("Calibrate", systemImage: "scope")
                            .font(.caption.weight(.semibold))
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .tint(.yellow)
                }

                Spacer()

                Button("Disconnect", role: .destructive) {
                    bluetooth.disconnect(slot: slot)
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }

            // Inline resistance slider for non-ERG resistance trainers
            if slot == .controllableTrainer,
               let caps = info?.capabilities,
               caps.supportsResistanceLevel && !caps.supportsERG && !caps.supportsSIM {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Resistance Level: \(Int(manualResistancePercent))%")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                    Slider(value: $manualResistancePercent, in: 0...100, step: 5) { editing in
                        if !editing {
                            bluetooth.setResistanceLevel(level: manualResistancePercent)
                        }
                    }
                }
            }

            // Headwind mode picker inline for fan-capable accessory
            if info?.capabilities.supportsFanControl == true {
                VStack(alignment: .leading, spacing: 6) {
                    Picker("Headwind Mode", selection: $appState.profile.headwindMode) {
                        ForEach(HeadwindControlMode.allCases) { mode in
                            Text(mode.displayName).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)

                    if appState.profile.headwindMode == .manual {
                        HStack {
                            Text("Fan: \(bluetooth.fanSpeedPercent)%")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(.blue)
                            Slider(
                                value: Binding(
                                    get: { Double(bluetooth.fanSpeedPercent) },
                                    set: { bluetooth.setHeadwindSpeed(percent: Int($0.rounded())) }
                                ),
                                in: 0...100,
                                step: 5
                            )
                        }
                    }
                }
            }
        }
        .padding(.vertical, 4)
    }

    @ViewBuilder
    private func slotTelemetryReadout(slot: SensorSlot, info: ConnectedDeviceInfo?) -> some View {
        WrappingFlowLayout(spacing: 10, lineSpacing: 4) {
            switch slot {
            case .controllableTrainer:
                metricText("Pwr", "\(bluetooth.powerWatts) W", .yellow)
                metricText("Cad", "\(Int(bluetooth.cadenceRPM)) rpm", .cyan)
                metricText("Spd", appState.profile.formatSpeed(bluetooth.speedKMH / 3.6, includeUnit: true), .white)
                if let gear = bluetooth.virtualGear {
                    metricText("Gear", "\(gear)", .orange)
                }
                if info?.capabilities.supportsTilt == true {
                    metricText("Tilt", "\(Int(bluetooth.activeMinGradePercent))/+\(Int(bluetooth.activeMaxGradePercent))%", .green)
                }
            case .powerMeter:
                metricText("Pwr", "\(bluetooth.powerWatts) W", .yellow)
                metricText("Cad", "\(Int(bluetooth.cadenceRPM)) rpm", .cyan)
                if let bal = bluetooth.leftRightBalancePercent {
                    let left = max(0, min(100, Int(bal.rounded())))
                    metricText("L/R", "\(left)/\(100 - left)", .yellow)
                }
            case .cadenceSensor:
                metricText("Cad", "\(Int(bluetooth.cadenceRPM)) rpm", .cyan)
            case .speedSensor:
                metricText("Spd", appState.profile.formatSpeed(bluetooth.speedKMH / 3.6, includeUnit: true), .teal)
            case .heartRateMonitor:
                metricText("HR", bluetooth.heartRateBPM.map { "\($0) bpm" } ?? "--", .pink)
                if let rmssd = bluetooth.hrvRMSSDms {
                    metricText("HRV", String(format: "%.0f ms", rmssd), .purple)
                }
                if let contact = bluetooth.hrmContactDetected {
                    metricText("Contact", contact ? "OK" : "Lost", contact ? .green : .orange)
                }
            case .accessory:
                if let temp = bluetooth.coreTempCelsius {
                    metricText("CORE", String(format: "%.1f°C", temp), .red)
                }
                if let smo2 = bluetooth.smo2Percent {
                    metricText("SmO2", String(format: "%.0f%%", smo2), .mint)
                }
                if let gearLabel = bluetooth.drivetrainGearLabel {
                    metricText("Gear", gearLabel, Color(red: 0.68, green: 0.45, blue: 1.0))
                }
                if bluetooth.radarThreatCount > 0 {
                    let radarValue: String = {
                        if let nearest = bluetooth.radarNearestMeters {
                            return "\(bluetooth.radarThreatCount) (\(nearest)m)"
                        }
                        return "\(bluetooth.radarThreatCount)"
                    }()
                    metricText("Radar", radarValue, Color(red: 1.0, green: 0.32, blue: 0.38))
                }
                if let psi = bluetooth.tirePressurePSI {
                    metricText("TPMS", String(format: "%.1f psi", psi), .orange)
                }
                if let steer = bluetooth.steeringAngleDegrees {
                    metricText("Steer", String(format: "%+.0f°", steer), .purple)
                }
                if let gear = bluetooth.virtualGear {
                    metricText("Gear", "\(gear)", .orange)
                }
                if info?.capabilities.supportsFanControl == true {
                    metricText("Fan", "\(bluetooth.fanSpeedPercent)%", .blue)
                }
            case .bikeComputer:
                metricText("Bridge", bridge.state.label, .cyan)
            }
        }
        .font(.caption.monospacedDigit())
    }

    private func metricText(_ label: String, _ value: String, _ color: Color) -> some View {
        HStack(spacing: 3) {
            Text("\(label):")
                .foregroundStyle(.secondary)
            Text(value)
                .fontWeight(.semibold)
                .foregroundStyle(color)
        }
    }

    private func discoveredSensorRow(_ sensor: DiscoveredSensor) -> some View {
        let targetSlot = sensor.suggestedSlots.first ?? .controllableTrainer
        return Button {
            if targetSlot == .controllableTrainer || targetSlot == .powerMeter || targetSlot == .speedSensor {
                simulator.isEnabled = false
            }
            bluetooth.connect(sensorID: sensor.id, to: targetSlot)
        } label: {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 10) {
                    Image(systemName: sensor.category.iconName)
                        .foregroundStyle(categoryColor(sensor.category))
                        .frame(width: 24)
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(sensor.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            if let brand = sensor.brand, !brand.isEmpty {
                                Text(brand)
                                    .font(.system(size: 9, weight: .bold))
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 1)
                                    .background(Color.white.opacity(0.12), in: Capsule())
                                    .foregroundStyle(.secondary)
                            }
                        }
                        HStack(spacing: 5) {
                            ForEach(sensor.advertisedProtocols) { proto in
                                ProtocolBadgeView(protocolKind: proto, compact: true)
                            }
                            if sensor.isPassiveBroadcast {
                                Text("Broadcast")
                                    .font(.system(size: 9, weight: .black))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(Color.indigo.opacity(0.24), in: Capsule())
                                    .foregroundStyle(.indigo)
                            }
                        }
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: 2) {
                        Text("\(sensor.rssi) dBm")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                        Text("Pair")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(.cyan)
                    }
                }
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func batterySymbol(for percent: Int) -> String {
        switch percent {
        case 0...10: return "battery.0"
        case 11...35: return "battery.25"
        case 36...60: return "battery.50"
        case 61...85: return "battery.75"
        default: return "battery.100"
        }
    }

    private func categoryColor(_ category: DeviceCategory) -> Color {
        switch category {
        case .smartBike: return .cyan
        case .smartTrainer: return .green
        case .classicTrainer: return .purple
        case .powerMeter: return .yellow
        case .speedCadence: return .teal
        case .heartRateMonitor: return .pink
        case .bikeComputer: return .orange
        case .accessory: return .mint
        }
    }

    private func btStateLabel(_ state: CBManagerState) -> String {
        switch state {
        case .poweredOn: return "On"
        case .poweredOff: return "Off — enable Bluetooth in Settings"
        case .unauthorized: return "Permission denied"
        case .unsupported: return "Unsupported (use Simulator mode)"
        case .resetting: return "Resetting…"
        case .unknown: return "Checking…"
        @unknown default: return "Unknown"
        }
    }

    private func enableHealthKit() async {
        isRequestingHK = true
        defer { isRequestingHK = false }
        do {
            try await healthKit.requestAuthorization()
            if let ftp = await healthKit.fetchLatestFTP() {
                appState.profile.ftpWatts = ftp
            }
        } catch {
            integrationAlert = error.localizedDescription
        }
    }

    private func connectStrava() async {
        isConnectingStrava = true
        defer { isConnectingStrava = false }
        do {
            try await strava.connect()
            integrationAlert = "Connected to Strava!"
        } catch {
            if case StravaError.cancelled = error { return }
            integrationAlert = error.localizedDescription
        }
    }

    private func syncStarredSegments() async {
        isSyncingSegments = true
        defer { isSyncingSegments = false }
        do {
            let synced = try await strava.fetchStarredSegments(forceRefresh: true)
            integrationAlert = "Synced \(synced.count) starred segment\(synced.count == 1 ? "" : "s") from Strava."
        } catch {
            integrationAlert = error.localizedDescription
        }
    }
}
