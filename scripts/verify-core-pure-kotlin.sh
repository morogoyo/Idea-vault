#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CORE_SRC="$ROOT/core/src"
CORE_BUILD="$ROOT/core/build.gradle.kts"
violations=0
while IFS= read -r -d '' file; do
  line_no=0
  while IFS= read -r line || [ -n "$line" ]; do
    line_no=$((line_no + 1))
    if printf '%s\n' "$line" | grep -Eq '\b(android|androidx)\.'; then
      echo "$file:$line_no:$line"
      violations=$((violations + 1))
    fi
  done < "$file"
done < <(find "$CORE_SRC" -type f \( -name '*.kt' -o -name '*.kts' -o -name '*.java' \) -print0)

if grep -Eqi 'androidx\.|com\.google\.android\.|com\.android\.|kotlin\.android|android\.application|android\.library' "$CORE_BUILD"; then
  echo "$CORE_BUILD declares a non-pure-Kotlin / Android dependency or plugin" >&2
  violations=$((violations + 1))
fi

if [ "$violations" -ne 0 ]; then
  echo "verifyCorePureKotlin failed: $violations violation(s) in :core" >&2
  exit 1
fi
echo "verifyCorePureKotlin: no Android references or Android dependencies in :core"
