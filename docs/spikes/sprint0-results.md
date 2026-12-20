# Sprint 0 spike results

This note separates checks that CI and the local Gradle build can prove from measurements that still need a physical tablet or emulator. No device timings or hardware specs are invented here.

## (a) CI-verified checks

These commands were run on the Sprint 0 VM build for `feature/iv-sprint0-bootstrap-and-spikes`.

| Check | Command | Result |
|---|---|---|
| Pure-Kotlin import guard | `./scripts/verify-core-pure-kotlin.sh` | PASS — no Android references or Android dependencies in `:core` |
| Pure-Kotlin import guard | `./gradlew :core:verifyCorePureKotlin` | PASS — scanned 15 files; BUILD SUCCESSFUL |
| Unit tests | `./gradlew testDebugUnitTest` plus `:core:test` and `:sync-contracts:test` | PASS — 26 debug/JVM tests, 0 failures |
| Debug build | `./gradlew assembleDebug` | PASS — BUILD SUCCESSFUL |
| Android Lint | `./gradlew lintDebug` | PASS — BUILD SUCCESSFUL |
| Public-repo hygiene | `./scripts/public-repo-hygiene.sh` | PASS — no forbidden internal references |
| Secrets scan | `./scripts/secrets-scan.sh` | PASS — no credential-shaped strings found |

What these checks cover:

- `:core` is a Kotlin/JVM module. The purity guard fails the build on `android.` / `androidx.` references anywhere in `:core` Kotlin source, not only `import` lines, and fails if `core/build.gradle.kts` declares Android plugins or Android dependencies.
- Widget size-bucket mapping and locked capture-only state are unit-tested: locked renders expose zero idea previews, titles or snippets, and Compact / Medium / Large map from the provisional dp breakpoints.
- Compact capture-row math is unit-tested: `3 × 48 dp + 2 × 8 dp gaps + 2 × 8 dp padding = 176 dp`, which fits the 180 dp Compact minimum.
- Voice lock-gating is unit-tested: recording is blocked while the device or keyguard is locked.
- Palm-rejection helpers are unit-tested, including canceled MotionEvent-equivalent flags.
- `:sync-contracts` adapter contract tests cover write, idempotent retry, collision rename and rejection of live database files.

## Android 8+ widget lock refresh

Starting with Android 8 (API 26), manifest-declared receivers do not receive implicit broadcasts such as `USER_PRESENT`, `SCREEN_OFF`, and `SCREEN_ON`. Idea Vault therefore:

- Re-reads `KeyguardManager.isDeviceLocked || KeyguardManager.isKeyguardLocked` on every widget render in `provideGlance`.
- Registers a runtime `BroadcastReceiver` for those lock/screen actions while the app process is active.
- Refreshes widget state from `MainActivity.onResume`.

A process that is not running cannot receive the runtime broadcasts. The next widget render still evaluates the current lock state before drawing content. Physical confirmation of lock/unlock re-render on the target launcher remains a Spike A tablet check.

## (b) Pending physical tablet / emulator latency checks

A physical tablet was not available for this Sprint 0 branch. Record the following on the target device before treating Spike A or Spike B as PASS. Leave cells blank until measured.

| Item | Recorded value |
|---|---|
| Tablet model | |
| Android version | |
| Stylus type | |
| Launcher | |
| StrongBox availability | |
| Launcher grid (columns × rows) | |
| Compact widget dp size | |
| Medium widget dp size | |
| Large widget dp size | |
| Widget resize verification (`horizontal\|vertical`, ≥3 buckets) | |
| Locked widget shows capture buttons only | |
| Lock/unlock widget re-render on the target launcher | |
| Text capture open p50 / p90 (cold, ≥5 runs) | |
| Text capture open p50 / p90 (warm, ≥5 runs) | |
| Stylus capture open p50 / p90 (cold, ≥5 runs) | |
| Stylus capture open p50 / p90 (warm, ≥5 runs) | |
| Voice "recording started" p50 / p90 (cold, ≥5 runs) | |
| Ink latency figure | |
| Palm rejection (zero palm-draw while stylus down) | |
| Strokes reload identically | |

Instrumented harness stubs live under `app/src/androidTest/` (`CaptureOpenLatencyHarnessTest`, `InkLatencyHarnessTest`). They log timestamps only and do not assert device latency.

Provisional Glance breakpoints used until Spike A records the launcher grid:

- Compact: 180 × 110 dp
- Medium: 320 × 200 dp
- Large: 560 × 380 dp
