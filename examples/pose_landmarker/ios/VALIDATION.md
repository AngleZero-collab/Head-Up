# iOS validation

Environment: Apple silicon Mac, Xcode 27.0 (27A266a), Swift 6.4 compiler in Swift 5 language mode, iOS 27.0 simulator. Deployment target: iOS/iPadOS 17. Tests on older supported OS versions remain a device-lab follow-up.

Base commit: `70bf9848ed98bc8f2cc7dbd3248d2a00ac036681`. Delivery branch: `codex/ios-port`.

| Check | Result |
| --- | --- |
| Official MediaPipe 1.1.1 dependency resolution | Passed, pinned revision |
| Pure Swift HeadUpCore tests | 36 passed, including the original 29 and 7 PiP lifecycle tests |
| SwiftData tests on iPhone simulator | 6 passed: timing/gaps, fractions, danger episodes, rewards/purchases/reset, midnight, disk relaunch |
| Real MediaPipe model smoke test | Passed: Full model detected 33 finite landmarks in the bundled image |
| Four-tab navigation and settings UI | Passed on iPhone 17 simulator |
| Traditional Chinese language and reset confirmation UI | Passed on iPhone 17 simulator |
| Simulator camera-unavailable UI and empty statistics | Passed on iPhone 17 simulator; final targeted XCTest command succeeded |
| iPad launch and layout inspection | Passed: iPad mini (A17 Pro) simulator, Traditional Chinese, side-by-side scan/results layout |
| Release build for generic iOS device, signing disabled | Passed |
| Android and all non-iOS paths | No changes relative to base |
| Physical iPhone installation | PiP Preview installed and signed on iPhone 15 Pro, iOS 26.6.1 |
| Physical iPad and 30-minute session | Not performed |

The project explicitly links UIKit, Metal and OpenGLES required by the official static MediaPipe package. Its shipped simulator framework supports arm64; this project does not claim Intel simulator support. Xcode emits a SwiftData predicate Sendable diagnostic under targeted concurrency in Swift 5 mode and an informational App Intents extraction warning; neither blocks builds or tests.

Real camera orientation/mirroring, device interruptions, haptic behavior and heat/battery measurements still require physical iPhone and iPad testing. No synthetic pose stream is presented as real monitoring in the simulator. The original sample test image is used only by the explicit inference smoke test.

## Picture in Picture update — 2026-10-26

- PiP Preview simulator build passed on Apple silicon. Two app-hosted tests verify that unsupported cameras/missing source windows cannot enter a background handoff. The simulator UI test confirms the small-window control requires active monitoring and explains physical-device testing.
- Seven new core tests cover foreground, inactive/background without PiP, PiP startup/active handoff, failure/closure, return to foreground, lock and unlock. All 36 core tests passed.
- **Physical iPhone 15 Pro, iOS 26.6.1:** signed PiP Preview build installed. An automated device test started the actual camera and PiP window, brought Safari to the foreground for eight seconds, returned to Heads Up, and verified more than three real MediaPipe inference callbacks were processed while the app's scene was background and PiP was active. After explicit pause, a second background interval produced no additional callbacks. This is real camera inference, not a synthetic stream. It does not assert that a person was in frame or establish posture-estimation accuracy.
- Test launches use isolated in-memory data; no captured video, camera image, Safari content, account identifier or signing team is committed. The numeric background frame counter exists only in the preview's opt-in device test UI.
- Continuous 30-minute monitoring, background warning audibility/haptics, physical iPad PiP, low-power/thermal behavior, rotation after PiP restoration, system close/hide/lock, another app taking the camera and older OS versions remain manual checks. The normal Release configuration excludes `voip`; no App Store eligibility is claimed.

To repeat the real-device smoke test, select **HeadUp PiP Preview**, configure the signing team for app and test targets, and run `HeadUpUITests/testDevicePiPReceivesFramesWhileUsingAnotherApp` on a trusted physical iPhone. The test briefly opens Safari without navigating or interacting with its page, then returns to Heads Up. It skips on simulators and non-preview configurations.

## Dynamic Island implementation — 2026-10-30

The user requested implementation only and stopped further local/device validation. No further tests were started after that instruction.

- Implemented the WidgetKit Live Activity extension, shared attributes and pause intent, serialized/coalesced ActivityKit service, existing-session pause routing, Stats deep link, persisted opt-out with backward-compatible profile decoding, and Little Blue still images extracted from the original videos.
- Before the stop request, the iPhone simulator run completed with **22 app-hosted tests passing**: the existing nine plus thirteen activity service/integration tests. These cover update ordering, throttle, dismissal, denied authorization, cold cleanup, reset/duplicate end, two-second/rapid-fall mapping, stale/no-pose states, zero records, midnight, and preference migration.
- The PiP Preview app and embedded widget extension built for simulator and signed device targets. The physical device UI attempt **did not pass**: after starting PiP, automation could not locate the expanded activity's `activityViewToday` control. It did not establish that the view-today or pause actions work on-device. The cause was not resolved before the user stopped testing.
- Final cleanup retains handles to ended activities for immediate removal on reset/opt-out; this final change has not been rerun through tests. Release configuration, compact/minimal/expanded/Lock Screen layout, direct intent interaction, permission denial, system activity competition, localization/accessibility, lock/resume and physical iPad behavior remain unverified for this feature.
- Existing result screenshots/logs remain outside the repository. No device camera imagery or local signing information is included in the commit.

When validation resumes, run `HeadUpTests/PostureActivityServiceTests`, `HeadUpTests/PostureActivityIntegrationTests`, `HeadUpUITests/testLiveActivityPreferenceAndTodayLink`, and the opt-in device test `HeadUpUITests/testDeviceDynamicIslandTodayAndPause`. The device test requires an unlocked iPhone with Dynamic Island, Live Activities enabled for Heads Up, and an unobstructed system activity surface. Its coordinate-based expansion step may need adjustment to the current system UI; do not interpret it as a successful feature check until the assertions pass.

## Supplied Vision Dragon artwork — 2026-11-01

- Imported the supplied transparent blue/angry PNGs and their blue/red WebP animations without changing image bytes. App and widget use the same asset catalog; animation files are app-only. Replaced the legacy movie stills and Challenge player presentation, while retaining the old movie files as reference.
- Unified the persistent banner, Challenge dragon, PiP footer and Live Activity around the existing coordinator status, including the two-second/rapid-fall alert and non-detecting states. PiP refreshes after calibration/no-pose transitions even when Live Activities are disabled. Added bilingual phone-position guidance and a dragon-state legend on Scan.
- Source/diff and asset-provenance review only. At the user's request, **no build, simulator test or physical-device test was run for this change**. WebP playback, small-size appearance, VoiceOver, Reduce Motion, PiP footer geometry and continuous camera/Live Activity behavior still need runtime validation. The earlier failed Dynamic Island interaction attempt remains unresolved.

## UI/UX and everyday flow update — 2026-11-09

Implemented: status-first Scan, reusable getting-started guide, calibration preparation sheet, persistent skeleton toggle for app/PiP, Live Activity authorization/presentation feedback, daily/weekly Stats with day selection, task/reward shortcuts, points-spending confirmation, owned-item filter, and reliable eye-break save feedback. Existing alert thresholds, camera visibility policy, task rewards and shop prices are unchanged. The new optional skeleton preference defaults to on for existing saved profiles.

**Checks performed:** source review, Swift syntax parsing (`swiftc -frontend -parse`, no type checking/linking), project resource inventory, staged whitespace/scope check. **No app build, unit/UI test, simulator launch or physical-device run was performed**, following the user's instruction. These checks do not establish that the new layouts render correctly or that all new flows pass at runtime. Existing unresolved Dynamic Island device-interaction validation still applies.

When runtime validation is authorized, cover:

- Both languages, iPhone/iPad, largest accessibility text and VoiceOver: Scan hero, details, guide, calibration preparation, all tab shortcuts and owned-reward filter.
- Camera denied → Settings → return; cancel start; calibrate/cancel from Scan and Settings; pause during calibration; toggle skeleton while PiP active; relaunch to confirm preference and Reset to restore defaults.
- Live Activities disabled at system/app level, failed request, system/user dismissal, explicit pause/new start and foreground refresh. The preference must not claim a successfully displayed island when the system denies it.
- No records, less than one minute, less than ten minutes, measured 0%, daily 80% threshold, seven-day metric/date selection and midnight while paused. Compare daily summary values with the Live Activity.
- Redeem cancel/confirm, insufficient points, repeated confirmation, owned filter and persistence failure. Check that points change only on a successful final store transaction and failed eye-break saves never show success.

## Vision Dragon session dashboard — 2026-12-13

Source review and Swift syntax parsing only. The earlier results above apply to their original revisions. This update has no build, type-check, simulator, device or XCTest results. Dynamic Island interaction and the 30-minute hardware run remain open.

Added test cases for timing gaps, distinct red reminders, empty and repeated stops, midnight, preference migration, disk persistence, expiry, reset, display switching and shortcut behavior. These cases are unexecuted.

Pending runtime checks

- Compare Scan, PiP and the Live Activity during good posture, a brief warning, sustained poor posture, a sudden head drop and loss of tracking. Check both languages, large text, Reduce Motion and VoiceOver on iPhone and iPad.
- Toggle haptics and sound independently. Confirm the red reminder still appears with both disabled. Check that settings mirror the shortcuts and survive relaunch.
- Switch lenses, calibrate, lock, restore, and resume. Check that interrupted time earns no credit and the first valid frame after each gap starts timing afresh. Compare the last session with daily records across midnight.
- Pause using Scan, another tab, the Live Activity and background PiP closure. Verify that the saved summary survives an empty attempt. Verify the seven-day event count separately from reminder count.

## Repeat validation

Run the commands in `README.md`. All tests use isolated in-memory data or a temporary disk database. UI tests launch with `--uitesting`; normal app launches use persistent SwiftData storage. The standalone core package can be tested without an iOS simulator or MediaPipe downloads.

Before committing, verify scope from the repository root:

```sh
git diff --cached --check
git diff --cached --name-only
git diff 70bf9848ed98bc8f2cc7dbd3248d2a00ac036681 -- examples/pose_landmarker/android
```

All changed paths must start with `examples/pose_landmarker/ios/`, and the Android diff must be empty. No merge into `main` is part of this delivery.
