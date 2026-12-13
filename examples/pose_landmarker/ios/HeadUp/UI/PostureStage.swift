import SwiftUI
import HeadUpCore

/// The stage and the small window use the same live status. Switching the
/// presentation has no effect on camera capture or alert timing.
struct PostureStage: View {
    @ObservedObject var monitor: MonitoringCoordinator
    @ObservedObject var store: HeadUpStore
    let copy: HeadUpCopy
    let onGuide: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var typeSize
    private var status: PostureActivityAttributes.Status { monitor.postureStatus }
    private var ink: Color { HeadUpStyle.top }
    private var illustrationSize: CGFloat { sizeClass == .regular ? 208 : 158 }
    private var tint: Color {
        if monitor.status == .idle { return HeadUpStyle.cyan }
        return status.hasLivePose ? status.dragonTint : HeadUpStyle.secondary
    }
    private var angle: String {
        guard status.hasLivePose, let reading = monitor.metrics else { return "—" }
        return "\(reading.angleDegrees)°"
    }
    private var switchTitle: String {
        store.showAngles ? copy.text("Show dragon", "看視力龍") : copy.text("Show angle", "看角度")
    }

    var body: some View {
        VStack(spacing: 4) {
            HStack {
                Button(action: switchMode) {
                    Label(switchTitle, systemImage: store.showAngles ? "sparkles" : "angle")
                        .font(.subheadline.bold()).padding(.horizontal, 12).frame(minHeight: 44)
                        .background(.white.opacity(0.68), in: Capsule())
                }
                .disabled(monitor.isCalibrating)
                .accessibilityIdentifier("displayModeToggle")
                Spacer(minLength: 8)
                Button(action: onGuide) {
                    Image(systemName: "questionmark.circle").font(.title2).frame(width: 44, height: 44)
                        .background(.white.opacity(0.68), in: Circle())
                }
                .accessibilityLabel(copy.text("Getting started", "使用指南"))
                .accessibilityIdentifier("monitoringGuide")
            }
            Button(action: switchMode) {
                ZStack {
                    if monitor.isCalibrating {
                        number("\(monitor.calibrationRemaining)", title: copy.text("Hold still", "請保持穩定"))
                    } else if store.showAngles {
                        number(angle, title: copy.text("Posture angle", "姿勢角度"))
                            .overlay(alignment: .bottomTrailing) {
                                if status == .liftHead { PostureDragonView(status: status, size: 54) }
                            }
                    } else {
                        dragon
                    }
                }
                .frame(maxWidth: .infinity, minHeight: illustrationSize)
                .contentShape(Rectangle())
            }
            .disabled(monitor.isCalibrating)
            .accessibilityLabel(monitor.isCalibrating ? copy.text("Hold still", "請保持穩定")
                                 : store.showAngles ? copy.text("Posture angle", "姿勢角度")
                                 : copy.text("Vision Dragon", "視力龍"))
            .accessibilityValue(monitor.isCalibrating ? "\(monitor.calibrationRemaining)"
                                 : store.showAngles ? angle : copy.monitoringTitle(monitor))
            .accessibilityHint(monitor.isCalibrating ? "" : switchTitle)
            .accessibilityIdentifier("postureStage")

            Label(copy.monitoringTitle(monitor), systemImage: monitor.status == .idle ? "viewfinder" : status.symbol)
                .font(.system(.title3, design: .rounded, weight: .bold))
                .accessibilityAddTraits(.isHeader)
            Text(copy.monitoringHint(monitor))
                .font(.subheadline.weight(.medium))
                .fixedSize(horizontal: false, vertical: true)
        }
        .buttonStyle(.plain)
        .multilineTextAlignment(.center)
        .foregroundStyle(ink)
        .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 18)
        .background {
            ZStack {
                Color.white
                LinearGradient(colors: [tint.opacity(0.84), tint.opacity(0.22)],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                StageSky().foregroundStyle(.white.opacity(0.4))
            }
            .animation(reduceMotion ? nil : .easeOut(duration: 0.25), value: status)
            .accessibilityHidden(true)
        }
    }

    private var dragon: some View {
        let idle = monitor.status == .idle
        let size = illustrationSize
        return ZStack {
            Ellipse().fill(ink.opacity(0.1))
                .frame(width: size * 0.64, height: size * 0.08)
                .offset(y: size * 0.42)
            Image(status.dragonAsset)
                .resizable().scaledToFit()
                .frame(width: size, height: size)
                .scaleEffect(status == .liftHead ? 1.75 : 1)
                .frame(width: size, height: size).clipped()
                .saturation(status.hasLivePose || idle ? 1 : 0)
                .shadow(color: ink.opacity(0.12), radius: 6, y: 4)
                .id(status.dragonAsset)
                .transition(reduceMotion ? .identity : .scale(scale: 0.95).combined(with: .opacity))
            if status == .attention || status == .liftHead {
                Image(systemName: status == .attention ? "exclamationmark" : "arrow.up")
                    .font(.title2.bold()).frame(width: 40, height: 40)
                    .background(tint, in: Circle())
                    .overlay(Circle().stroke(.white, lineWidth: 3))
                    .offset(x: size * 0.43, y: -size * 0.25)
            }
        }
        .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: status.dragonAsset)
    }

    private func number(_ value: String, title: String) -> some View {
        VStack(spacing: 0) {
            Text(value).font(.system(size: typeSize.isAccessibilitySize ? 96 : 80, weight: .bold, design: .rounded))
                .monospacedDigit().lineLimit(1).minimumScaleFactor(0.55)
            Text(title).font(.headline)
        }
        .frame(maxWidth: .infinity)
    }

    private func switchMode() { store.setShowAngles(!store.showAngles) }
}

private struct StageSky: View {
    var body: some View {
        GeometryReader { proxy in
            let w = proxy.size.width
            let h = proxy.size.height
            Circle().frame(width: min(w * 0.65, h * 0.7)).position(x: w / 2, y: h * 0.45)
            Image(systemName: "cloud.fill").font(.system(size: 80))
                .position(x: 10, y: h * 0.61)
            Image(systemName: "cloud.fill").font(.system(size: 58))
                .position(x: w - 8, y: h * 0.33)
            Image(systemName: "sparkles").font(.title).position(x: w * 0.19, y: h * 0.36)
            Image(systemName: "sparkle").font(.title2).position(x: w * 0.82, y: h * 0.57)
            Path { path in
                path.move(to: CGPoint(x: 0, y: h * 0.67))
                path.addQuadCurve(to: CGPoint(x: w, y: h * 0.64), control: CGPoint(x: w * 0.5, y: h * 0.85))
                path.addLine(to: CGPoint(x: w, y: h))
                path.addLine(to: CGPoint(x: 0, y: h))
                path.closeSubpath()
            }
        }
        .clipped()
    }
}
