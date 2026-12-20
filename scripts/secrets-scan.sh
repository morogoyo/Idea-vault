#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# Pattern scan for credential-shaped strings. Values are never printed.
if git grep -nE \
  -e 'BEGIN (RSA |OPENSSH |EC )?PRIVATE KEY' \
  -e 'AKIA[0-9A-Z]{16}' \
  -e 'ghp_[A-Za-z0-9]{20,}' \
  -e 'xox[baprs]-' \
  -e 'AIza[0-9A-Za-z_-]{20,}' \
  -- ':!.git' ':!gradle/wrapper/gradle-wrapper.jar' >/tmp/idea-vault-secret-hits.txt; then
  echo "secrets scan failed: credential-shaped strings found" >&2
  wc -l /tmp/idea-vault-secret-hits.txt >&2
  exit 1
fi

echo "secrets scan: no credential-shaped strings found"
