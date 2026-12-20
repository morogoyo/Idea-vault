#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

python3 - <<'PY'
import os, sys
root = os.getcwd()
forbidden = [
    "S" + "erviceOS",
    "N" + "oble Digital",
    "N" + "oble Beacon",
    "service" + "os-crm-angular",
    "wp" + "_crm_general",
    "vps" + "-setup-ai",
    "jenkins" + "-image",
    "C" + "ontabo",
]
skip_dirs = {".git", ".gradle", "build", ".idea", ".kotlin"}
text_ext = {".kt", ".kts", ".xml", ".md", ".yml", ".yaml", ".toml", ".properties", ".java", ".sh", ".txt", ".pro"}
hits = []
for dirpath, dirnames, filenames in os.walk(root):
    dirnames[:] = [d for d in dirnames if d not in skip_dirs]
    for name in filenames:
        ext = os.path.splitext(name)[1].lower()
        if ext not in text_ext and name not in {"gradlew", "gradlew.bat"}:
            continue
        path = os.path.join(dirpath, name)
        try:
            text = open(path, encoding="utf-8", errors="ignore").read()
        except OSError:
            continue
        lower = text.lower()
        for term in forbidden:
            if term.lower() in lower:
                hits.append(os.path.relpath(path, root))
                break
if hits:
    print("public-repo hygiene failed in:", file=sys.stderr)
    for hit in sorted(set(hits)):
        print(" ", hit, file=sys.stderr)
    sys.exit(1)
print("public-repo hygiene: no forbidden internal references found")
PY
