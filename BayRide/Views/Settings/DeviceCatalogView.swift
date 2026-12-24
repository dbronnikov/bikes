import SwiftUI

// MARK: - Shared Protocol Badge Components

struct ProtocolBadgeView: View {
    let protocolKind: DeviceProtocolKind
    var compact: Bool = false

    var body: some View {
        Text(protocolKind.badgeLabel)
            .font(.system(size: compact ? 9 : 10, weight: .black))
            .tracking(0.3)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Self.color(for: protocolKind).opacity(0.22), in: Capsule())
            .overlay(
                Capsule()
                    .stroke(Self.color(for: protocolKind).opacity(0.45), lineWidth: 0.75)
            )
            .foregroundStyle(Self.color(for: protocolKind))
    }

    static func color(for kind: DeviceProtocolKind) -> Color {
        switch kind {
        case .ftms: return .green
        case .antFEC: return .orange
        case .wahooLegacy: return .cyan
        case .cps: return .yellow
        case .csc: return .teal
        case .hrm: return .pink
        case .concept2PM5: return .mint
        case .keiserBroadcast: return .indigo
        case .headwind: return .blue
        case .sterzoSteering: return .purple
        case .zwiftController: return Color(red: 1.0, green: 0.45, blue: 0.15)
        case .coreTemp: return .red
        case .bleBridgePeripheral: return .cyan
        case .fitFileExchange: return .gray
        case .echelonBLE: return Color(red: 0.25, green: 0.78, blue: 0.98)
        case .electronicShifting: return Color(red: 0.68, green: 0.45, blue: 1.0)
        case .cyclingRadar: return Color(red: 1.0, green: 0.32, blue: 0.38)
        case .muscleOxygen: return Color(red: 0.18, green: 0.88, blue: 0.72)
        case .tirePressure: return Color(red: 0.96, green: 0.72, blue: 0.24)
        }
    }

    static func badgeColor(forLabel label: String) -> Color {
        switch label.uppercased() {
        case "SIM": return .cyan
        case "FTMS": return .green
        case "FE-C", "ANT+ FE-C": return .orange
        case "WAHOO": return Color(red: 0.25, green: 0.75, blue: 1.0)
        case "PM", "CPS": return .yellow
        case "VPWR": return .purple
        case "CSC": return .teal
        case "PM5": return .mint
        case "KEISER": return .indigo
        case "BRIDGE": return .cyan
        case "HRM": return .pink
        case "CORE": return .red
        case "ECHELON": return Color(red: 0.25, green: 0.78, blue: 0.98)
        case "SHIFT": return Color(red: 0.68, green: 0.45, blue: 1.0)
        case "RADAR": return Color(red: 1.0, green: 0.32, blue: 0.38)
        case "SMO2": return Color(red: 0.18, green: 0.88, blue: 0.72)
        case "TPMS": return Color(red: 0.96, green: 0.72, blue: 0.24)
        default: return .gray
        }
    }
}

// MARK: - Wrapping Flow Layout for Pills

struct WrappingFlowLayout: Layout {
    var spacing: CGFloat = 6
    var lineSpacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var currentX: CGFloat = 0
        var currentY: CGFloat = 0
        var lineHeight: CGFloat = 0
        var maxUsedWidth: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if currentX > 0 && currentX + size.width > maxWidth {
                currentX = 0
                currentY += lineHeight + lineSpacing
                lineHeight = 0
            }
            maxUsedWidth = max(maxUsedWidth, currentX + size.width)
            currentX += size.width + spacing
            lineHeight = max(lineHeight, size.height)
        }

        return CGSize(width: maxUsedWidth, height: currentY + lineHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var currentX = bounds.minX
        var currentY = bounds.minY
        var lineHeight: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if currentX > bounds.minX && currentX + size.width > bounds.maxX {
                currentX = bounds.minX
                currentY += lineHeight + lineSpacing
                lineHeight = 0
            }
            subview.place(
                at: CGPoint(x: currentX, y: currentY),
                proposal: ProposedViewSize(size)
            )
            currentX += size.width + spacing
            lineHeight = max(lineHeight, size.height)
        }
    }
}

// MARK: - Device Catalog Directory View

struct DeviceCatalogView: View {
    @State private var searchText: String = ""
    @State private var selectedCategory: DeviceCategory? = nil
    @State private var expandedProfileIDs: Set<String> = []

    private var filteredProfiles: [DeviceProfile] {
        DeviceCatalog.search(searchText, category: selectedCategory)
    }

    private var brandCount: Int {
        Set(DeviceCatalog.allProfiles.map(\.brand)).count
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                summaryHeader
                    .padding(.horizontal)

                categoryFilterChips

                if filteredProfiles.isEmpty {
                    emptyState
                        .padding(.horizontal)
                        .padding(.top, 24)
                } else {
                    HStack {
                        Text(
                            selectedCategory == nil && searchText.isEmpty
                                ? "All \(filteredProfiles.count) Supported Devices"
                                : "Showing \(filteredProfiles.count) of \(DeviceCatalog.allProfiles.count) Devices"
                        )
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.secondary)
                        .textCase(.uppercase)
                        .tracking(0.6)
                        Spacer()
                        if selectedCategory != nil || !searchText.isEmpty {
                            Button("Clear") {
                                withAnimation(.easeOut(duration: 0.2)) {
                                    selectedCategory = nil
                                    searchText = ""
                                }
                            }
                            .buttonStyle(.plain)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.cyan)
                        }
                    }
                    .padding(.horizontal)

                    LazyVStack(spacing: 12) {
                        ForEach(filteredProfiles) { profile in
                            DeviceProfileCard(
                                profile: profile,
                                isExpanded: expandedProfileIDs.contains(profile.id)
                            ) {
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    if expandedProfileIDs.contains(profile.id) {
                                        expandedProfileIDs.remove(profile.id)
                                    } else {
                                        expandedProfileIDs.insert(profile.id)
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal)
                    .padding(.bottom, 28)
                }
            }
            .padding(.top, 8)
        }
        .background(
            LinearGradient(
                colors: [Color(red: 0.04, green: 0.06, blue: 0.11), Color.black],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()
        )
        .navigationTitle("Supported Devices")
        .largeNavigationBarTitleDisplayMode()
        .searchable(text: $searchText, prompt: "Search brand, model, or protocol…")
    }

    private var summaryHeader: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [.cyan.opacity(0.32), .blue.opacity(0.18)],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                        )
                        .frame(width: 48, height: 48)
                    Image(systemName: "sensor.tag.radiowaves.forward.fill")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(.cyan)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text("\(DeviceCatalog.allProfiles.count) Supported Devices")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(.white)
                    Text("\(brandCount) brands • \(DeviceCategory.allCases.count) categories • BLE, ANT+ FE-C, Echelon, Di2/AXS, Radar, SmO2 & FIT")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
            }

            LazyVGrid(
                columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 4),
                spacing: 8
            ) {
                ForEach(DeviceCategory.allCases) { category in
                    let isSelected = selectedCategory == category
                    let count = DeviceCatalog.profiles(in: category).count
                    Button {
                        withAnimation(.easeOut(duration: 0.2)) {
                            selectedCategory = isSelected ? nil : category
                        }
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: category.iconName)
                                .font(.caption.weight(.bold))
                                .foregroundStyle(isSelected ? .black : categoryColor(category))
                            Text("\(count)")
                                .font(.subheadline.weight(.heavy).monospacedDigit())
                                .foregroundStyle(isSelected ? .black : .white)
                            Text(category.shortName)
                                .font(.system(size: 9, weight: .semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .foregroundStyle(isSelected ? .black.opacity(0.8) : .secondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(
                            isSelected ? categoryColor(category) : Color.white.opacity(0.06),
                            in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .stroke(isSelected ? categoryColor(category) : Color.white.opacity(0.08), lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(14)
        .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(Color.white.opacity(0.10), lineWidth: 1)
        )
    }

    private var categoryFilterChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                chipButton(
                    title: "All",
                    count: DeviceCatalog.allProfiles.count,
                    isSelected: selectedCategory == nil,
                    color: .cyan
                ) {
                    withAnimation(.easeOut(duration: 0.2)) {
                        selectedCategory = nil
                    }
                }

                ForEach(DeviceCategory.allCases) { category in
                    chipButton(
                        title: category.displayName,
                        count: DeviceCatalog.profiles(in: category).count,
                        icon: category.iconName,
                        isSelected: selectedCategory == category,
                        color: categoryColor(category)
                    ) {
                        withAnimation(.easeOut(duration: 0.2)) {
                            selectedCategory = (selectedCategory == category) ? nil : category
                        }
                    }
                }
            }
            .padding(.horizontal)
        }
    }

    private func chipButton(
        title: String,
        count: Int,
        icon: String? = nil,
        isSelected: Bool,
        color: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if let icon {
                    Image(systemName: icon)
                        .font(.system(size: 10, weight: .bold))
                }
                Text(title)
                    .font(.caption.weight(.bold))
                Text("\(count)")
                    .font(.caption2.weight(.bold).monospacedDigit())
                    .padding(.horizontal, 5)
                    .padding(.vertical, 1)
                    .background(isSelected ? Color.black.opacity(0.2) : Color.white.opacity(0.12), in: Capsule())
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(isSelected ? color : Color.white.opacity(0.08), in: Capsule())
            .foregroundStyle(isSelected ? .black : .white.opacity(0.9))
        }
        .buttonStyle(.plain)
    }

    private var emptyState: some View {
        VStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .font(.largeTitle)
                .foregroundStyle(.secondary)
            Text("No matching devices")
                .font(.headline)
                .foregroundStyle(.white)
            Text("Try searching by brand (Garmin Tacx, Wahoo, Polar), model, or protocol (FTMS, FE-C, Echelon, SmO2, Radar).")
                .font(.caption)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(28)
        .background(Color.white.opacity(0.04), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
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
}

// MARK: - Device Profile Row Card

private struct DeviceProfileCard: View {
    let profile: DeviceProfile
    let isExpanded: Bool
    let onToggleExpand: () -> Void

    private var accentColor: Color {
        switch profile.category {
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

    private var capabilityLabels: [String] {
        let c = profile.capabilities
        var tags: [String] = []
        if c.supportsTilt {
            let minG = Int(c.minGradePercent.rounded())
            let maxG = Int(c.maxGradePercent.rounded())
            tags.append("Tilt \(minG)/+\(maxG)%")
        }
        if c.supportsRoadFeel { tags.append("Road Feel") }
        if c.supportsDownhillDrive { tags.append("Downhill") }
        if c.supportsERG { tags.append("ERG") }
        if c.supportsSIM { tags.append("SIM") }
        if c.supportsLeftRightBalance { tags.append("L/R Bal") }
        if c.supportsHRV { tags.append("HRV") }
        if c.supportsCalibration { tags.append("Calibrate") }
        if c.supportsFanControl { tags.append("Fan") }
        if c.supportsSteering { tags.append("Steer") }
        if c.supportsVirtualShifting { tags.append("Shift") }
        if c.supportsElectronicShifting { tags.append("e-Shift") }
        if c.supportsRadar { tags.append("Radar") }
        if c.supportsMuscleOxygen { tags.append("SmO2") }
        if c.supportsTirePressure { tags.append("TPMS") }
        if c.supportsTemperature { tags.append("Temp") }
        if c.supportsBridgeBroadcast { tags.append("Bridge") }
        if !c.supportsERG && !c.supportsSIM && c.supportsResistanceLevel {
            tags.append("Resist")
        }
        if c.supportsPower && c.maxPowerWatts > 0 && (profile.category == .smartBike || profile.category == .smartTrainer) {
            tags.append("\(c.maxPowerWatts)W max")
        }
        return tags
    }

    var body: some View {
        Button(action: onToggleExpand) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 12) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .fill(accentColor.opacity(0.16))
                            .frame(width: 40, height: 40)
                        Image(systemName: profile.category.iconName)
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(accentColor)
                    }

                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(profile.brand.uppercased())
                                .font(.system(size: 10, weight: .heavy))
                                .foregroundStyle(accentColor)
                                .tracking(0.5)
                            Text("•")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                            Text(profile.category.shortName)
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(.secondary)
                        }
                        Text(profile.modelName)
                            .font(.headline.weight(.bold))
                            .foregroundStyle(.white)
                            .multilineTextAlignment(.leading)
                    }

                    Spacer()

                    Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.secondary)
                        .padding(.top, 4)
                }

                // Protocol badges
                WrappingFlowLayout(spacing: 6, lineSpacing: 5) {
                    ForEach(profile.supportedProtocols) { proto in
                        ProtocolBadgeView(protocolKind: proto, compact: true)
                    }
                }

                // Capability pills
                if !capabilityLabels.isEmpty {
                    WrappingFlowLayout(spacing: 5, lineSpacing: 5) {
                        ForEach(capabilityLabels, id: \.self) { label in
                            Text(label)
                                .font(.system(size: 10, weight: .semibold))
                                .padding(.horizontal, 7)
                                .padding(.vertical, 3)
                                .background(Color.white.opacity(0.08), in: Capsule())
                                .foregroundStyle(.white.opacity(0.86))
                        }
                    }
                }

                // Pairing notes (compact inline when collapsed, full details when expanded)
                Text(profile.pairingNotes)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(isExpanded ? nil : 2)
                    .multilineTextAlignment(.leading)

                if isExpanded {
                    Divider().background(Color.white.opacity(0.1))
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 12) {
                            Label("FIT Mfg ID: \(profile.fitManufacturerID)", systemImage: "doc.badge.gearshape")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(.secondary)
                            if let prodID = profile.fitProductID {
                                Text("Product: \(prodID)")
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(.secondary)
                            }
                        }
                        if !profile.nameMatchPatterns.isEmpty {
                            Text("Auto-match: \(profile.nameMatchPatterns.joined(separator: ", "))")
                                .font(.caption2)
                                .foregroundStyle(.secondary.opacity(0.85))
                        }
                    }
                }
            }
            .padding(14)
            .background(Color.white.opacity(isExpanded ? 0.08 : 0.05), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(isExpanded ? accentColor.opacity(0.45) : Color.white.opacity(0.08), lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}
