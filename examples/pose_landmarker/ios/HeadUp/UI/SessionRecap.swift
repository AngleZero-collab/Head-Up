import SwiftUI
import HeadUpCore

extension HeadUpCopy {
    func sessionClock(_ milliseconds: Int64) -> String {
        let seconds = max(0, milliseconds) / 1_000
        let clock = String(format: "%02lld:%02lld", seconds / 60 % 60, seconds % 60)
        return seconds >= 3_600 ? "\(seconds / 3_600):\(clock)" : clock
    }

    func sessionDuration(_ milliseconds: Int64) -> String {
        guard milliseconds > 0 else { return text("0 seconds", "0 秒") }
        guard milliseconds >= 1_000 else { return text("Less than one second", "不到 1 秒") }
        return Duration.seconds(milliseconds / 1_000).formatted(.units(width: .wide).locale(locale))
    }
}

struct SessionDistributionBar: View {
    let totals: MonitoringSession

    var body: some View {
        GeometryReader { proxy in
            if totals.totalMs > 0 {
                let widthPerMs = proxy.size.width / CGFloat(totals.totalMs)
                HStack(spacing: 0) {
                    HeadUpStyle.cyan.frame(width: CGFloat(totals.goodMs) * widthPerMs)
                    HeadUpStyle.warning.frame(width: CGFloat(totals.attentionMs) * widthPerMs)
                    HeadUpStyle.danger
                }
            } else {
                HeadUpStyle.secondary.opacity(0.2)
            }
        }
        .frame(height: 8)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }
}

struct SessionRecap: View {
    let session: FinishedMonitoringSession
    let copy: HeadUpCopy
    private var totals: MonitoringSession { session.totals }

    var body: some View {
        let date = session.endedAt.formatted(.dateTime.year().month().day().hour().minute().locale(copy.locale))
        let share = totals.goodPercent.map { "\($0)%" }
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 12) {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(HeadUpStyle.cyan)
                    .padding(10)
                    .background(HeadUpStyle.cyan.opacity(0.12), in: Circle())
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text(copy.text("Last camera session", "上次相機偵測"))
                        .font(.headline).accessibilityAddTraits(.isHeader)
                    Text(copy.text("Ended \(date)", "\(date) 結束"))
                        .font(.caption).foregroundStyle(HeadUpStyle.secondary)
                }
            }

            columns {
                metric(copy.text("Valid time", "有效時間"), value: clock(totals.totalMs),
                       spokenValue: copy.sessionDuration(totals.totalMs))
                metric(copy.text("Good posture", "正確比例"), value: share ?? "—",
                       spokenValue: share ?? copy.text("No valid time", "無有效時間"), color: HeadUpStyle.cyan)
                metric(copy.text("Reminders", "提醒次數"), value: "\(totals.reminderCount)")
            }

            VStack(alignment: .leading, spacing: 10) {
                SessionDistributionBar(totals: totals)
                columns {
                    legend(copy.text("Good", "姿勢良好"), color: HeadUpStyle.cyan, time: totals.goodMs)
                    legend(copy.text("Attention", "需要注意"), color: HeadUpStyle.warning, time: totals.attentionMs)
                    legend(copy.text("Poor", "姿勢不良"), color: HeadUpStyle.danger, time: totals.poorMs)
                }
            }

            Text(copy.text("Each red reminder counts once, including sudden head drops.",
                           "每次出現紅色提醒計 1 次，包含突然低頭。"))
                .font(.caption).foregroundStyle(HeadUpStyle.secondary)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(LinearGradient(colors: [HeadUpStyle.cyan.opacity(0.10), .clear],
                                   startPoint: .topLeading, endPoint: .bottomTrailing))
        .background(HeadUpStyle.card.opacity(0.86))
        .clipShape(RoundedRectangle(cornerRadius: 24))
        .overlay(RoundedRectangle(cornerRadius: 24).strokeBorder(HeadUpStyle.cyan.opacity(0.22)))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("lastSessionRecap")
    }

    private func clock(_ milliseconds: Int64) -> String {
        (1..<1_000).contains(milliseconds) ? copy.text("<1s", "<1 秒") : copy.sessionClock(milliseconds)
    }

    private func columns<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .top, spacing: 12) { content() }
            VStack(alignment: .leading, spacing: 10) { content() }
        }
    }

    private func metric(_ title: String, value: String, spokenValue: String? = nil, color: Color = .white) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.caption.weight(.medium)).foregroundStyle(HeadUpStyle.secondary)
            Text(value).font(.system(.title2, design: .rounded, weight: .bold))
                .monospacedDigit().foregroundStyle(color)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(spokenValue ?? value)
    }

    private func legend(_ title: String, color: Color, time: Int64) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                Circle().fill(color).frame(width: 8, height: 8)
                Text(title).font(.caption).foregroundStyle(HeadUpStyle.secondary)
            }
            Text(clock(time)).font(.subheadline.weight(.semibold)).monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(copy.sessionDuration(time))
    }
}
