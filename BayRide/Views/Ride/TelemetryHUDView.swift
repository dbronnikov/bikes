import SwiftUI

struct TelemetryHUDView: View {
    @EnvironmentObject private var appState: AppState
    @EnvironmentObject private var ride: RideSessionController
    @EnvironmentObject private var bluetooth: BluetoothManager
    @EnvironmentObject private var bridge: BikeComputerBridge

    private var powerZone: PowerZone {
        PowerZone.zone(watts: ride.displayedPowerWatts, ftp: appState.profile.ftpWatts)
    }

    var body: some View {
        ViewThatFits(in: .horizontal) {
            // Wide / iPad landscape: 3-column HUD
            HStack(alignment: .top, spacing: 12) {
                powerPanel(compact: false)
                Spacer(minLength: 8)
                VStack(spacing: 8) {
                    centerStatsPanel(compact: false)
                    if let wp = ride.workoutProgress, ride.controlMode == .erg {
                        workoutIntervalBanner(wp)
                    }
                }
                Spacer(minLength: 8)
                gradeAndTiltPanel(compact: false)
            }

            // Compact / iPad portrait or iPhone: clean stacked HUD
            VStack(spacing: 8) {
                HStack(alignment: .top, spacing: 8) {
                    powerPanel(compact: true)
                    Spacer(minLength: 4)
                    gradeAndTiltPanel(compact: true)
                }
                centerStatsPanel(compact: true)
                if let wp = ride.workoutProgress, ride.controlMode == .erg {
                    workoutIntervalBanner(wp)
                }
            }
        }
    }

    private func powerPanel(compact: Bool) -> some View {
        VStack(alignment: .leading, spacing: compact ? 6 : 8) {
            HStack(alignment: .firstTextBaseline, spacing: compact ? 4 : 6) {
                Text("\(ride.displayedPowerWatts)")
                    .font(.system(size: compact ? 40 : 52, weight: .black, design: .rounded).monospacedDigit())
                    .foregroundStyle(powerZone.color)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                VStack(alignment: .leading, spacing: 1) {
                    Text("W")
                        .font(compact ? .caption.weight(.bold) : .subheadline.weight(.bold))
                        .foregroundStyle(.white.opacity(0.75))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    Text(powerZone.shortName)
                        .font(.caption2.weight(.heavy))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1)
                        .background(powerZone.color.opacity(0.28), in: Capsule())
                        .foregroundStyle(powerZone.color)
                }
            }

            HStack(spacing: compact ? 10 : 14) {
                miniMetric(
                    icon: "scalemass.fill",
                    value: appState.profile.formatWkg(watts: Double(ride.displayedPowerWatts)),
                    unit: "W/kg",
                    color: .white.opacity(0.85),
                    compact: compact
                )
                miniMetric(
                    icon: "arrow.triangle.2.circlepath",
                    value: String(format: "%.0f", ride.cadenceRPM),
                    unit: "rpm",
                    color: .cyan,
                    compact: compact
                )
                miniMetric(
                    icon: "heart.fill",
                    value: ride.heartRateBPM.map { "\($0)" } ?? "--",
                    unit: "bpm",
                    color: .pink,
                    compact: compact
                )
            }
        }
        .padding(.horizontal, compact ? 12 : 16)
        .padding(.vertical, compact ? 10 : 12)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: compact ? 18 : 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: compact ? 18 : 20, style: .continuous)
                .stroke(powerZone.color.opacity(0.45), lineWidth: 1.5)
        )
    }

    private func centerStatsPanel(compact: Bool) -> some View {
        HStack(spacing: compact ? 10 : 18) {
            centerStat(
                value: appState.profile.formatSpeed(ride.speedMPS),
                label: appState.profile.speedUnitLabel.uppercased(),
                compact: compact
            )
            divider(compact: compact)
            centerStat(
                value: appState.profile.formatDistance(ride.distanceMeters, includeUnit: false, decimals: 2),
                label: appState.profile.distanceUnitLabel.uppercased(),
                compact: compact
            )
            divider(compact: compact)
            centerStat(
                value: appState.profile.formatElevation(ride.elevationGainMeters, includeUnit: false),
                label: "GAIN (\(appState.profile.elevationUnitLabel.uppercased()))",
                compact: compact
            )
            divider(compact: compact)
            centerStat(
                value: RideRecord.formatDuration(ride.elapsedSeconds),
                label: "TIME",
                compact: compact
            )
        }
        .padding(.horizontal, compact ? 12 : 18)
        .padding(.vertical, compact ? 9 : 11)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: compact ? 16 : 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: compact ? 16 : 18, style: .continuous)
                .stroke(.white.opacity(0.14), lineWidth: 1)
        )
    }

    private func workoutIntervalBanner(_ wp: WorkoutProgress) -> some View {
        HStack(spacing: 12) {
            Text(wp.currentStep.name.uppercased())
                .font(.caption.weight(.heavy))
                .foregroundStyle(wp.currentStep.zone.color)
            Text("TARGET \(wp.targetWatts) W")
                .font(.caption.weight(.bold).monospacedDigit())
                .foregroundStyle(.white)
            if let cad = wp.cadenceTargetRPM {
                Text("\(cad) rpm")
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(.cyan)
            }
            Text(RideRecord.formatDuration(wp.stepRemainingSeconds))
                .font(.caption.weight(.bold).monospacedDigit())
                .padding(.horizontal, 7)
                .padding(.vertical, 2)
                .background(Color.white.opacity(0.12), in: Capsule())
                .foregroundStyle(.white)
            if abs(ride.workoutBiasPercent - 1.0) > 0.005 {
                Text("\(Int((ride.workoutBiasPercent * 100).rounded()))%")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(.yellow)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 7)
        .background(Color.black.opacity(0.72), in: Capsule())
        .overlay(Capsule().stroke(wp.currentStep.zone.color.opacity(0.65), lineWidth: 1))
    }

    private func gradeAndTiltPanel(compact: Bool) -> some View {
        let gradeColor = TrailRoute.gradeColor(for: ride.currentGradePercent)
        let protocolLabel = ride.activeProtocolBadge.isEmpty ? (ride.usedSimulator ? "SIM" : "BLE") : ride.activeProtocolBadge
        let protocolColor = ProtocolBadgeView.badgeColor(forLabel: protocolLabel)
        let tiltCaption: String = {
            if ride.controlMode == .erg {
                return "ERG LEVEL 0%"
            } else if ride.activeSupportsTilt {
                return String(format: "TILT %+.1f%%", ride.commandedTiltPercent)
            } else {
                return String(format: "GRADE %+.1f%%", ride.currentGradePercent)
            }
        }()
        let showRoadFeel = ride.activeSupportsRoadFeel && ride.activeRoadSurfacePattern != .off
        let showSmO2 = ride.smo2Percent != nil
        let showGear = ride.drivetrainGearLabel != nil
        let showBridge = bridge.isEnabled && bridge.state.isActive
        let hasExtraBadges = ride.leftRightBalancePercent != nil || showSmO2 || showGear || showBridge

        return VStack(alignment: .trailing, spacing: compact ? 5 : 6) {
            HStack(spacing: compact ? 6 : 10) {
                BikeTiltIndicatorView(tiltPercent: ride.activeSupportsTilt ? ride.commandedTiltPercent : ride.currentGradePercent, color: gradeColor)
                    .frame(width: compact ? 38 : 48, height: compact ? 28 : 34)
                VStack(alignment: .trailing, spacing: 0) {
                    Text(String(format: "%+.1f%%", ride.currentGradePercent))
                        .font(.system(size: compact ? 26 : 32, weight: .black, design: .rounded).monospacedDigit())
                        .foregroundStyle(gradeColor)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    Text(tiltCaption)
                        .font(.system(size: 9, weight: .bold).monospacedDigit())
                        .foregroundStyle(.white.opacity(0.72))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
            }

            if compact && (hasExtraBadges || showRoadFeel) {
                VStack(alignment: .trailing, spacing: 3) {
                    if showRoadFeel {
                        roadFeelBadge(ride.activeRoadSurfacePattern, compact: true)
                    }
                    HStack(spacing: 4) {
                        if let route = ride.activeRoute {
                            surfaceBadge(route, compact: true)
                        }
                        protocolBadge(protocolLabel, color: protocolColor, compact: true)
                    }
                    if hasExtraBadges {
                        HStack(spacing: 4) {
                            if let gearLabel = ride.drivetrainGearLabel {
                                gearBadge(gearLabel, compact: true)
                            }
                            if let smo2 = ride.smo2Percent {
                                smo2Badge(smo2, compact: true)
                            }
                            if let balance = ride.leftRightBalancePercent {
                                balanceBadge(balance, compact: true)
                            }
                            if showBridge {
                                bridgeBadge(compact: true)
                            }
                        }
                    }
                }
            } else {
                HStack(spacing: compact ? 4 : 6) {
                    if showRoadFeel {
                        roadFeelBadge(ride.activeRoadSurfacePattern, compact: compact)
                    }
                    if let gearLabel = ride.drivetrainGearLabel {
                        gearBadge(gearLabel, compact: compact)
                    }
                    if let smo2 = ride.smo2Percent {
                        smo2Badge(smo2, compact: compact)
                    }
                    if let balance = ride.leftRightBalancePercent {
                        balanceBadge(balance, compact: compact)
                    }
                    if let route = ride.activeRoute {
                        surfaceBadge(route, compact: compact)
                    }
                    protocolBadge(protocolLabel, color: protocolColor, compact: compact)
                    if showBridge {
                        bridgeBadge(compact: compact)
                    }
                }
            }

            if let pos = ride.currentPosition,
               pos.upcomingMaxGradePercent >= 5.0,
               let dist = pos.upcomingSteepDistanceMeters,
               dist > 25,
               ride.controlMode == .sim {
                Text(String(format: "Next steep: %.1f%% in %dm", pos.upcomingMaxGradePercent, Int(dist)))
                    .font(.system(size: compact ? 9 : 10, weight: .semibold).monospacedDigit())
                    .foregroundStyle(.orange)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }
        }
        .padding(.horizontal, compact ? 11 : 14)
        .padding(.vertical, compact ? 9 : 10)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: compact ? 18 : 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: compact ? 18 : 20, style: .continuous)
                .stroke(gradeColor.opacity(0.45), lineWidth: 1.5)
        )
    }

    private func surfaceBadge(_ route: TrailRoute, compact: Bool) -> some View {
        Label(route.surfaceType.shortName, systemImage: route.surfaceType.iconName)
            .font(.system(size: compact ? 9 : 10, weight: .bold))
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color.white.opacity(0.12), in: Capsule())
            .foregroundStyle(.white.opacity(0.9))
    }

    private func protocolBadge(_ label: String, color: Color, compact: Bool) -> some View {
        Text(label)
            .font(.system(size: compact ? 9 : 10, weight: .black))
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(color.opacity(0.26), in: Capsule())
            .foregroundStyle(color)
    }

    private func balanceBadge(_ balance: Double, compact: Bool) -> some View {
        let left = max(0, min(100, Int(balance.rounded())))
        let right = 100 - left
        return Text("\(left)/\(right)")
            .font(.system(size: compact ? 9 : 10, weight: .bold).monospacedDigit())
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color.yellow.opacity(0.22), in: Capsule())
            .foregroundStyle(.yellow)
    }

    private func bridgeBadge(compact: Bool) -> some View {
        Label("BRIDGE", systemImage: "antenna.radiowaves.left.and.right")
            .font(.system(size: compact ? 8 : 9, weight: .black))
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 5 : 6)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color.cyan.opacity(0.24), in: Capsule())
            .foregroundStyle(.cyan)
    }

    private func roadFeelBadge(_ pattern: TacxRoadSurfacePattern, compact: Bool) -> some View {
        Label("ROAD FEEL · \(pattern.shortName.uppercased())", systemImage: "waveform.path")
            .font(.system(size: compact ? 8 : 9, weight: .black))
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color.orange.opacity(0.24), in: Capsule())
            .overlay(Capsule().stroke(Color.orange.opacity(0.45), lineWidth: 0.75))
            .foregroundStyle(.orange)
    }

    private func smo2Badge(_ percent: Double, compact: Bool) -> some View {
        Text("SmO2 \(Int(percent.rounded()))%")
            .font(.system(size: compact ? 9 : 10, weight: .bold).monospacedDigit())
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color(red: 0.18, green: 0.88, blue: 0.72).opacity(0.22), in: Capsule())
            .foregroundStyle(Color(red: 0.18, green: 0.88, blue: 0.72))
    }

    private func gearBadge(_ label: String, compact: Bool) -> some View {
        Text(label)
            .font(.system(size: compact ? 9 : 10, weight: .bold).monospacedDigit())
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, compact ? 6 : 7)
            .padding(.vertical, compact ? 2 : 3)
            .background(Color(red: 0.68, green: 0.45, blue: 1.0).opacity(0.22), in: Capsule())
            .foregroundStyle(Color(red: 0.68, green: 0.45, blue: 1.0))
    }

    @ViewBuilder
    private func miniMetric(icon: String, value: String, unit: String, color: Color, compact: Bool) -> some View {
        if compact {
            VStack(alignment: .leading, spacing: 1) {
                Text(value)
                    .font(.subheadline.weight(.bold).monospacedDigit())
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                HStack(spacing: 2) {
                    Image(systemName: icon)
                        .font(.system(size: 8, weight: .semibold))
                        .foregroundStyle(color)
                    Text(unit)
                        .font(.system(size: 9, weight: .semibold))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
            }
        } else {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption2)
                    .foregroundStyle(color)
                Text(value)
                    .font(.subheadline.weight(.bold).monospacedDigit())
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                Text(unit)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }
        }
    }

    private func centerStat(value: String, label: String, compact: Bool) -> some View {
        VStack(spacing: 1) {
            Text(value)
                .font(.system(size: compact ? 20 : 24, weight: .heavy, design: .rounded).monospacedDigit())
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
            Text(label)
                .font(.system(size: compact ? 8 : 9, weight: .bold))
                .foregroundStyle(.secondary)
                .tracking(compact ? 0.3 : 0.6)
                .lineLimit(1)
        }
    }

    private func divider(compact: Bool) -> some View {
        Rectangle()
            .fill(.white.opacity(0.15))
            .frame(width: 1, height: compact ? 22 : 28)
    }
}

/// Animated side-profile bicycle graphic pitching between -15% and +20%
/// in lockstep with live road gradient or smart bike tilt actuators.
struct BikeTiltIndicatorView: View {
    let tiltPercent: Double
    let color: Color

    private var pitchDegrees: Double {
        let clamped = max(-15.0, min(20.0, tiltPercent))
        return -atan(clamped / 100.0) * 180.0 / .pi * 1.6
    }

    var body: some View {
        ZStack {
            // Subtle horizon reference line
            Rectangle()
                .fill(.white.opacity(0.22))
                .frame(height: 1)
                .offset(y: 12)

            Canvas { context, size in
                let w = size.width
                let h = size.height
                let rearCenter = CGPoint(x: w * 0.24, y: h * 0.68)
                let frontCenter = CGPoint(x: w * 0.76, y: h * 0.68)
                let wheelR = min(w, h) * 0.24
                let bb = CGPoint(x: w * 0.46, y: h * 0.68)
                let seatTop = CGPoint(x: w * 0.37, y: h * 0.33)
                let headTop = CGPoint(x: w * 0.69, y: h * 0.31)

                // Wheels
                let wheelStroke = StrokeStyle(lineWidth: 2.2)
                context.stroke(
                    Path(ellipseIn: CGRect(x: rearCenter.x - wheelR, y: rearCenter.y - wheelR, width: wheelR * 2, height: wheelR * 2)),
                    with: .color(.white.opacity(0.9)),
                    style: wheelStroke
                )
                context.stroke(
                    Path(ellipseIn: CGRect(x: frontCenter.x - wheelR, y: frontCenter.y - wheelR, width: wheelR * 2, height: wheelR * 2)),
                    with: .color(.white.opacity(0.9)),
                    style: wheelStroke
                )

                // Diamond frame
                var frame = Path()
                frame.move(to: rearCenter)
                frame.addLine(to: bb)
                frame.addLine(to: seatTop)
                frame.closeSubpath()
                frame.move(to: seatTop)
                frame.addLine(to: headTop)
                frame.addLine(to: bb)
                frame.move(to: headTop)
                frame.addLine(to: frontCenter)
                context.stroke(frame, with: .color(color), style: StrokeStyle(lineWidth: 2.4, lineCap: .round, lineJoin: .round))

                // Saddle & drops
                var cockpit = Path()
                cockpit.move(to: CGPoint(x: seatTop.x - 5, y: seatTop.y - 2))
                cockpit.addLine(to: CGPoint(x: seatTop.x + 5, y: seatTop.y - 2))
                cockpit.move(to: headTop)
                cockpit.addLine(to: CGPoint(x: headTop.x + 6, y: headTop.y - 2))
                context.stroke(cockpit, with: .color(.white), style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
            }
            .rotationEffect(.degrees(pitchDegrees))
            .animation(.easeOut(duration: 0.35), value: pitchDegrees)
        }
    }
}
