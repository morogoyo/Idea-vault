# Sprint 0 spike results

This note separates checks that CI and the local Gradle build can prove from measurements that still need a physical tablet or emulator. No device timings or hardware specs are invented here.

## (a) CI-verified checks

These commands were run on the Sprint 0 VM build for `feature/iv-sprint0-bootstrap-and-spikes`.

| Check | Command | Result |
|---|---|---|
| Pure-Kotlin import guard | `./scripts/verify-core-pure-kotlin.sh` | PASS — no `android` / `androidx` imports in `:core` |
| Pure-Kotlin import guard | `./gradlew verifyCorePureKotlin` | PASS — scanned 15 files; BUILD SUCCESSFUL |
| Unit tests | `./gradlew test` | PASS — 29 tests, 0 failures (debug+release unit-test tasks included) |
| Debug build | `./gradlew assembleDebug` | PASS — BUILD SUCCESSFUL; `app/build/outputs/apk/debug/app-debug.apk` |
| Android Lint | `./gradlew lintDebug` | PASS — BUILD SUCCESSFUL |
| Public-repo hygiene | `./scripts/public-repo-hygiene.sh` and `./gradlew hygieneCheck` | PASS — no forbidden internal references |
| Secrets scan | `./scripts/secrets-scan.sh` | PASS — no credential-shaped strings found |

What these checks cover:

- `:core` is a Kotlin/JVM module and the import guard fails the build if any `import android.` or `import androidx.` line is present.
- Widget size-bucket mapping and locked capture-only state are unit-tested: locked renders expose zero idea previews, titles or snippets, and Compact / Medium / Large map from the provisional dp breakpoints.
- Voice lock-gating is unit-tested: recording is blocked while the keyguard is locked.
- `:sync-contracts` adapter contract tests cover write, idempotent retry, collision rename and rejection of live database files.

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
