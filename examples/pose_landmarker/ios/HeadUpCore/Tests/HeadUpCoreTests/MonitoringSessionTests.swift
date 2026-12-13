import XCTest
@testable import HeadUpCore

final class MonitoringSessionTests: XCTestCase {
    func testTracksMillisecondsByZoneAndTruncatesGoodPercent() {
        var session = MonitoringSession()
        XCTAssertNil(session.goodPercent)
        session.record(zone: .safe, elapsedMs: 2_000, isAlerting: false)
        session.record(zone: .warning, elapsedMs: 250, isAlerting: false)
        session.record(zone: .danger, elapsedMs: 750, isAlerting: false)
        XCTAssertEqual(session.goodMs, 2_000)
        XCTAssertEqual(session.attentionMs, 250)
        XCTAssertEqual(session.poorMs, 750)
        XCTAssertEqual(session.totalMs, 3_000)
        XCTAssertEqual(session.goodPercent, 66)
        XCTAssertEqual(session.reminderCount, 0)
    }

    func testCountsOnlyAlertStartsIncludingTheFirstFrame() {
        var session = MonitoringSession()
        session.record(zone: .danger, elapsedMs: 0, isAlerting: true)
        XCTAssertEqual(session.reminderCount, 1)
        XCTAssertNil(session.goodPercent)
        session.record(zone: .danger, elapsedMs: 100, isAlerting: true)
        XCTAssertEqual(session.reminderCount, 1)
        session.record(zone: .safe, elapsedMs: 100, isAlerting: false)
        session.record(zone: .danger, elapsedMs: 100, isAlerting: true)
        XCTAssertEqual(session.reminderCount, 2)
    }

    func testInvalidIntervalsAreIgnoredAndBreakAlertContinuity() {
        for elapsedMs: Int64 in [-1, 2_001] {
            var session = MonitoringSession()
            session.record(zone: .danger, elapsedMs: 100, isAlerting: true)
            session.record(zone: .danger, elapsedMs: elapsedMs, isAlerting: true)
            session.record(zone: .danger, elapsedMs: 0, isAlerting: true)
            XCTAssertEqual(session.totalMs, 100)
            XCTAssertEqual(session.reminderCount, 2)
        }
    }

    func testInterruptionPreservesTotalsAndAllowsAnotherReminder() {
        var session = MonitoringSession()
        session.record(zone: .danger, elapsedMs: 500, isAlerting: true)
        session.interrupt()
        session.record(zone: .danger, elapsedMs: 0, isAlerting: true)
        XCTAssertEqual(session.poorMs, 500)
        XCTAssertEqual(session.reminderCount, 2)
    }
}
