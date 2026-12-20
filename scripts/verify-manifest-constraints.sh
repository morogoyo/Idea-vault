#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
fail=0

scan_sources() {
  local needle="$1"
  local label="$2"
  if grep -R --include='*.kt' --include='*.kts' --include='*.xml' --include='*.toml' --include='*.java' \
      --exclude-dir=.git --exclude-dir=.gradle --exclude-dir=build --exclude-dir=.idea --exclude-dir=.kotlin \
      --exclude='*Test.kt' --exclude='*Test.java' \
      -n "$needle" app core widget sync-contracts gradle build.gradle.kts settings.gradle.kts >/tmp/idea-vault-constraint-hits.txt; then
    echo "constraint failed: $label" >&2
    cat /tmp/idea-vault-constraint-hits.txt >&2
    fail=1
  fi
}

scan_sources "SYSTEM_ALERT_WINDOW" "SYSTEM_ALERT_WINDOW must not appear in Gradle or source"
scan_sources "security-crypto" "androidx.security:security-crypto must not appear in Gradle or source"
scan_sources "EncryptedSharedPreferences" "EncryptedSharedPreferences must not appear in Gradle or source"

MANIFEST="app/src/main/AndroidManifest.xml"
if ! grep -q 'android:allowBackup="false"' "$MANIFEST"; then
  echo "constraint failed: allowBackup must be false" >&2
  fail=1
fi
if ! grep -q 'android:name=".capture.CaptureActivity"' "$MANIFEST"; then
  echo "constraint failed: CaptureActivity missing" >&2
  fail=1
fi
if ! grep -A6 'android:name=".capture.CaptureActivity"' "$MANIFEST" | grep -q 'android:exported="false"'; then
  echo "constraint failed: CaptureActivity must be exported=false" >&2
  fail=1
fi
if ! grep -q 'android:dataExtractionRules="@xml/data_extraction_rules"' "$MANIFEST"; then
  echo "constraint failed: dataExtractionRules missing" >&2
  fail=1
fi
if ! grep -q 'android:fullBackupContent="@xml/backup_rules"' "$MANIFEST"; then
  echo "constraint failed: fullBackupContent missing" >&2
  fail=1
fi

if [ "$fail" -ne 0 ]; then
  exit 1
fi
echo "manifest/constraint checks passed"
