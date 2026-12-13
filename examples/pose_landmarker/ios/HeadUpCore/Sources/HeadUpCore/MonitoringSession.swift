/// Posture time and distinct reminders for one monitoring session.
public struct MonitoringSession: Equatable, Sendable, Codable {
    public private(set) var goodMs: Int64 = 0
    public private(set) var attentionMs: Int64 = 0
    public private(set) var poorMs: Int64 = 0
    public private(set) var reminderCount = 0
    private var wasAlerting = false

    public init() {}

    public var totalMs: Int64 { goodMs + attentionMs + poorMs }

    public var goodPercent: Int? {
        guard totalMs > 0 else { return nil }
        return Int(goodMs * 100 / totalMs)
    }

    /// The first frame may start a reminder even when no time has elapsed.
    public mutating func record(zone: PostureZone, elapsedMs: Int64, isAlerting: Bool) {
        guard (0...2_000).contains(elapsedMs) else {
            interrupt()
            return
        }
        switch zone {
        case .safe: goodMs += elapsedMs
        case .warning: attentionMs += elapsedMs
        case .danger: poorMs += elapsedMs
        }
        if isAlerting && !wasAlerting { reminderCount += 1 }
        wasAlerting = isAlerting
    }

    /// End any ongoing reminder while keeping the session totals.
    public mutating func interrupt() {
        wasAlerting = false
    }
}
