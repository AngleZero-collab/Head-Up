import SwiftUI
import HeadUpCore

struct ScanScreen: View {
    @ObservedObject var store: HeadUpStore
    @ObservedObject var monitor: MonitoringCoordinator
    var onCalibrate: () -> Void = {}
    var onGuide: () -> Void = {}
    var onStats: () -> Void = {}
    @State private var showsDetails = false
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var typeSize
    private var copy: HeadUpCopy { HeadUpCopy(language: store.language) }

    private var wide: Bool { sizeClass == .regular && !typeSize.isAccessibilitySize }
    private var previous: FinishedMonitoringSession? {
        monitor.monitoringSessionID == nil ? store.lastSession : nil
    }
    private var totals: MonitoringSession { previous?.totals ?? store.session }

    var body: some View {
        let layout = wide ? AnyLayout(HStackLayout(alignment: .top, spacing: 20))
                          : AnyLayout(VStackLayout(spacing: 20))
        HeadUpPage {
            layout {
                dashboard
                VStack(spacing: 20) {
                    cameraCard
                    FloatingWindowControls(store: store, monitor: monitor, window: monitor.pictureInPicture, copy: copy)
                    results
                }
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityIdentifier("scanScreen")
    }

    private var dashboard: some View {
        VStack(spacing: 0) {
            PostureStage(monitor: monitor, store: store, copy: copy, onGuide: onGuide)
            VStack(spacing: 14) {
                clockAndShare
                SessionDistributionBar(totals: totals)
                SessionActions(monitor: monitor, window: monitor.pictureInPicture, copy: copy)
                if monitor.monitoringSessionID != nil && !monitor.isMonitoring && monitor.status != .starting {
                    Button(copy.text("End session", "結束本次偵測"), action: monitor.pause)
                        .frame(minHeight: 44)
                        .accessibilityIdentifier("endInterruptedSession")
                }
                if let error = monitor.errorMessage, !error.isEmpty {
                    Text(error).font(.footnote).foregroundStyle(HeadUpStyle.warning).textSelection(.enabled)
                }
                shortcuts
                Divider()
                Button(action: onStats) {
                    HStack(spacing: 8) {
                        Image(systemName: "chart.bar.fill")
                        if let last = previous {
                            Text(copy.text("Last session · \(last.totals.reminderCount) reminders",
                                           "查看上次摘要・提醒 \(last.totals.reminderCount) 次"))
                        } else {
                            Text(copy.text("Today · \(copy.duration(store.today.totalTrackedSeconds)) tracked",
                                           "今日有效偵測・\(copy.duration(store.today.totalTrackedSeconds))"))
                        }
                        Spacer(minLength: 2)
                        Image(systemName: "chevron.right").font(.caption.bold())
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .accessibilityIdentifier("scanToStats")
            }
            .padding(.horizontal, 18).padding(.top, 16).padding(.bottom, 6)
        }
        .frame(maxWidth: .infinity)
        .background(HeadUpStyle.card)
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).strokeBorder(.white.opacity(0.1)))
    }

    private var clockAndShare: some View {
        let label = previous == nil ? copy.text("Session time", "本次有效時間") : copy.text("Last session", "上次有效時間")
        let percent = totals.goodPercent.map { "\($0)%" } ?? "—"
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12))
                                                  : AnyLayout(HStackLayout(alignment: .bottom, spacing: 8))
        return layout {
            VStack(alignment: .leading, spacing: 4) {
                Text(label).font(.subheadline).foregroundStyle(HeadUpStyle.secondary)
                Text(previous != nil && totals.totalMs < 1_000 ? copy.text("<1s", "<1 秒") : copy.sessionClock(totals.totalMs))
                    .font(.system(size: typeSize.isAccessibilitySize ? 60 : 46, weight: .bold, design: .rounded))
                    .monospacedDigit().lineLimit(1).minimumScaleFactor(0.55)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(label)
            .accessibilityValue(copy.sessionDuration(totals.totalMs))
            .accessibilityIdentifier("sessionTime")
            VStack(alignment: typeSize.isAccessibilitySize ? .leading : .trailing, spacing: 4) {
                Text(copy.text("Good posture", "正確比例")).font(.subheadline).foregroundStyle(HeadUpStyle.secondary)
                Text(percent).font(.system(.largeTitle, design: .rounded, weight: .bold))
                    .monospacedDigit().foregroundStyle(HeadUpStyle.cyan)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("sessionGoodShare")
        }
    }

    private var shortcuts: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 6))
        return layout {
            shortcut(copy.text(store.calibration == nil ? "Calibrate" : "Recalibrate",
                               store.calibration == nil ? "三秒校準" : "重新校準"),
                     symbol: store.calibration == nil ? "scope" : "checkmark.seal.fill",
                     enabled: nil, action: onCalibrate)
                .disabled(monitor.isCalibrating)
                .accessibilityIdentifier("calibrateButton")
            shortcut(copy.text("Haptics", "震動"), symbol: store.hapticsEnabled ? "iphone.radiowaves.left.and.right" : "iphone",
                     enabled: store.hapticsEnabled) { store.setHapticsEnabled(!store.hapticsEnabled) }
                .accessibilityIdentifier("hapticsToggle")
            shortcut(copy.text("Sound", "提示音"), symbol: store.alarmEnabled ? "speaker.wave.2.fill" : "speaker.slash.fill",
                     enabled: store.alarmEnabled) { store.setAlarmEnabled(!store.alarmEnabled) }
                .accessibilityIdentifier("alarmToggle")
        }
    }

    private func shortcut(_ title: String, symbol: String, enabled: Bool?, action: @escaping () -> Void) -> some View {
        let value = enabled.map { $0 ? copy.text("On", "開") : copy.text("Off", "關") }
        let tint = enabled == false ? HeadUpStyle.secondary : HeadUpStyle.cyan
        let layout = typeSize.isAccessibilitySize ? AnyLayout(HStackLayout(spacing: 12)) : AnyLayout(VStackLayout(spacing: 6))
        return Button(action: action) {
            layout {
                Image(systemName: symbol).font(.title3.weight(.medium))
                    .frame(width: 46, height: 46)
                    .background(tint.opacity(0.14), in: Circle())
                Text(value.map { "\(title) · \($0)" } ?? title)
                    .font(.caption.weight(.semibold)).multilineTextAlignment(.center)
            }
            .foregroundStyle(tint)
            .frame(maxWidth: .infinity, alignment: typeSize.isAccessibilitySize ? .leading : .center)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityValue(value ?? "")
    }

    private var cameraCard: some View {
        ZStack(alignment: .topTrailing) {
            CameraPreview(monitor: monitor)
                .background(.black)
                .accessibilityLabel(copy.text("Live posture camera", "即時姿勢鏡頭"))
                .accessibilityIdentifier("cameraPreview")

            if !monitor.isMonitoring {
                VStack(spacing: 14) {
                    Image(systemName: "person.crop.rectangle.badge.plus")
                        .font(.system(size: 44, weight: .light))
                        .foregroundStyle(HeadUpStyle.cyan)
                    Text(copy.text("Camera off", "鏡頭已關閉"))
                        .font(.headline)
                    Text(copy.text("Start monitoring to see your camera preview.", "開始偵測後可在這裡確認臉部與雙肩是否入鏡。"))
                        .font(.subheadline).foregroundStyle(HeadUpStyle.secondary)
                }
                .multilineTextAlignment(.center)
                .padding(24)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(HeadUpStyle.card)
            }

            if monitor.isCalibrating {
                VStack(spacing: 10) {
                    Text("\(monitor.calibrationRemaining)")
                        .font(.system(size: 70, weight: .bold, design: .rounded))
                        .contentTransition(.numericText())
                    Text(copy.text("Sit upright and hold still", "請坐正並保持穩定"))
                        .font(.headline)
                }
                .padding(20)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(.black.opacity(0.5))
                .accessibilityElement(children: .combine)
            }

            HStack(spacing: 8) {
                Button { monitor.setSkeletonEnabled(!store.skeletonEnabled) } label: {
                    Image(systemName: store.skeletonEnabled ? "figure.stand" : "person.fill")
                        .frame(width: 44, height: 44)
                }
                .accessibilityLabel(copy.text(store.skeletonEnabled ? "Hide posture skeleton" : "Show posture skeleton",
                                               store.skeletonEnabled ? "隱藏姿勢骨架" : "顯示姿勢骨架"))
                .accessibilityValue(copy.text(store.skeletonEnabled ? "On" : "Off", store.skeletonEnabled ? "已開啟" : "已關閉"))
                .accessibilityIdentifier("skeletonToggle")
                Button { monitor.switchCamera() } label: {
                    Image(systemName: "camera.rotate")
                        .frame(width: 44, height: 44)
                }
                .disabled(monitor.isCalibrating || monitor.isFloatingWindowOpen)
                .accessibilityLabel(copy.text("Switch camera", "切換鏡頭"))
                .accessibilityIdentifier("switchCamera")
            }
            .foregroundStyle(.white)
            .background(.ultraThinMaterial, in: Capsule())
            .padding(12)
        }
        .frame(height: typeSize.isAccessibilitySize || wide ? 430 : monitor.isMonitoring ? 300 : 246)
        .clipShape(RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).strokeBorder(HeadUpStyle.cyan.opacity(0.35), lineWidth: 1))
        .overlay(alignment: .bottomLeading) {
            Label(copy.text(monitor.isFrontCamera ? "Front camera" : "Back camera", monitor.isFrontCamera ? "前置鏡頭" : "後置鏡頭"), systemImage: "camera")
                .font(.caption.weight(.medium))
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(.ultraThinMaterial, in: Capsule())
                .padding(12)
                .accessibilityHidden(true)
        }
    }

    private var results: some View {
        HeadUpCard {
            DisclosureGroup(isExpanded: $showsDetails) {
                VStack(alignment: .leading, spacing: 14) {
                    Text(copy.text("These estimates explain the posture reading. Follow the dragon's guidance above.", "以下估算數據用來說明判定結果；請以上方視力龍的提醒調整姿勢。"))
                        .font(.footnote).foregroundStyle(HeadUpStyle.secondary)
                    metricRow(copy.text("Posture angle", "姿勢角度"), symbol: "angle",
                              value: liveMetrics.map { "\($0.angleDegrees)°" } ?? "—")
                    metricRow(copy.text("Head forward tilt", "頭部前傾"), symbol: "person.crop.circle",
                              value: liveMetrics.map { "\($0.relativeAngleDegrees)°" } ?? "—")
                    metricRow(copy.text("Neck flexion", "頸部彎曲"), symbol: "figure.seated.side",
                              value: liveMetrics.map { "\($0.neckFlexionDegrees)°" } ?? "—")
                    metricRow(copy.text("Shoulder balance", "肩膀平衡"), symbol: "arrow.left.and.right",
                              value: liveMetrics.map { "\($0.shoulderBalanceDegrees)°" } ?? "—")
                    metricRow(copy.text("Estimated screen distance", "估算螢幕距離"), symbol: "arrow.up.left.and.arrow.down.right",
                              value: liveMetrics?.screenDistanceCm.map { copy.text("\($0) cm", "\($0) 公分") } ?? "—")
                    if let metrics = liveMetrics {
                        ProgressView(value: Double(metrics.landmarkConfidence), total: 1)
                            .tint(HeadUpStyle.cyan)
                            .accessibilityLabel(copy.text("Detection confidence", "偵測信心"))
                        Text(copy.text("Detection confidence \(Int(metrics.landmarkConfidence * 100))%", "偵測信心 \(Int(metrics.landmarkConfidence * 100))%"))
                            .font(.caption).foregroundStyle(HeadUpStyle.secondary)
                    }
                }
                .padding(.top, 16)
            } label: {
                Label(copy.text("Posture details", "姿勢詳細數據"), systemImage: "slider.horizontal.3")
                    .font(.headline).frame(minHeight: 44)
            }
            .accessibilityIdentifier("postureDetails")
        }
    }

    private var liveMetrics: PostureMetrics? { monitor.postureStatus.hasLivePose ? monitor.metrics : nil }

    private func metricRow(_ title: String, symbol: String, value: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: symbol).foregroundStyle(HeadUpStyle.cyan).frame(width: 22)
            Text(title).font(.subheadline).foregroundStyle(HeadUpStyle.secondary)
            Spacer(minLength: 8)
            Text(value).font(.headline).monospacedDigit().fixedSize()
        }
        .accessibilityElement(children: .combine)
    }
}

private struct SessionActions: View {
    @ObservedObject var monitor: MonitoringCoordinator
    @ObservedObject var window: PosturePictureInPicture
    let copy: HeadUpCopy
    @Environment(\.dynamicTypeSize) private var typeSize
    private var stopped: Bool { window.state == .stopped }

    var body: some View {
        let layout = typeSize >= .xxLarge ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))
        layout {
            MonitoringAction(monitor: monitor, copy: copy, fillsWidth: true)
            Button {
                if stopped { monitor.openPictureInPicture() }
                else { window.stop() }
            } label: {
                Label(copy.text(stopped ? "PiP" : window.state == .starting ? "Cancel" : "Close",
                                stopped ? "小視窗" : window.state == .starting ? "取消" : "關閉"),
                      systemImage: stopped ? "pip.enter" : "pip.exit")
                    .font(.subheadline.bold())
                    .frame(maxWidth: typeSize >= .xxLarge ? .infinity : nil, minHeight: 44)
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.roundedRectangle(radius: 16))
            .accessibilityLabel(copy.text(stopped ? "Open camera window" : window.state == .starting ? "Cancel opening" : "Close camera window",
                                          stopped ? "開啟相機小視窗" : window.state == .starting ? "取消開啟" : "關閉相機小視窗"))
            .disabled(stopped && (!monitor.isMonitoring || monitor.isCalibrating || monitor.status == .starting))
            .accessibilityIdentifier("pictureInPictureToggle")
        }
        if window.state == .starting {
            Text(copy.text("Opening camera window…", "正在開啟相機小視窗…")).font(.footnote)
        } else if window.state == .active {
            Text(copy.text("Small window active. You can switch apps now.", "小視窗已開啟，現在可切換至其他 App。"))
                .font(.footnote).foregroundStyle(HeadUpStyle.cyan)
        } else if monitor.isMonitoring, let message = window.errorMessage {
            Text(message).font(.footnote).foregroundStyle(HeadUpStyle.danger)
        }
    }
}

private struct FloatingWindowControls: View {
    @ObservedObject var store: HeadUpStore
    @ObservedObject var monitor: MonitoringCoordinator
    @ObservedObject var window: PosturePictureInPicture
    let copy: HeadUpCopy

    var body: some View {
        HeadUpCard {
            VStack(alignment: .leading, spacing: 12) {
                Label(copy.text("Monitor while using other apps", "使用其他 App 時繼續偵測"), systemImage: "pip")
                    .font(.headline)
                if !monitor.isMonitoring {
                    Text(copy.text("Start monitoring, then tap PiP before switching apps.", "開始偵測後，點「小視窗」再切換 App。"))
                        .font(.footnote).foregroundStyle(HeadUpStyle.secondary)
                } else if monitor.isCalibrating {
                    Text(copy.text("Finish calibration before opening the window.", "請先完成校準，再開啟小視窗。"))
                        .font(.subheadline).foregroundStyle(HeadUpStyle.warning)
                } else if window.state == .stopped {
                    Text(copy.text("Open the window before switching apps and keep it visible.", "切換 App 前先開啟小視窗，並保持視窗可見。"))
                        .font(.footnote).foregroundStyle(HeadUpStyle.secondary)
                }
                Divider().overlay(.white.opacity(0.08))
                Toggle(copy.text("Island reminders", "靈動島提醒"),
                       isOn: Binding(get: { store.liveActivitiesEnabled }, set: monitor.setLiveActivitiesEnabled))
                    .accessibilityIdentifier("scanLiveActivitiesToggle")
                LiveActivityAvailability(store: store, service: monitor.liveActivity, copy: copy)
                #if targetEnvironment(simulator)
                Text(copy.text("A physical device is required to test camera monitoring in the small window.", "小視窗相機偵測需以實體裝置測試。"))
                    .font(.footnote).foregroundStyle(HeadUpStyle.secondary)
                    .accessibilityIdentifier("pictureInPictureDeviceHint")
                #endif
                #if HEADUP_PIP_PREVIEW
                if ProcessInfo.processInfo.arguments.contains("--pip-device-test") {
                    Text("\(monitor.backgroundFrameCount)")
                        .accessibilityIdentifier("backgroundFrameCount")
                }
                #endif
            }
        }
    }
}
