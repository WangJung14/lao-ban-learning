#!/usr/bin/env bash
set -euo pipefail
# Pinned upstream formatter. No writes to Git and no repository credentials.
jar="${RUNNER_TEMP:-/tmp}/google-java-format-1.25.2.jar"
curl --fail --silent --show-error --location --retry 3 \
  https://repo.maven.apache.org/maven2/com/google/googlejavaformat/google-java-format/1.25.2/google-java-format-1.25.2-all-deps.jar -o "$jar"
mapfile -t files < scripts/task08-java-format-files.txt
java -jar "$jar" --aosp --replace "${files[@]}"
python3 - <<'PY'
import base64
import pathlib
import subprocess
for path in subprocess.check_output(["git","diff","--name-only","--","backend/src"], text=True).splitlines():
    raw = pathlib.Path(path).read_bytes()
    print("FMT_BEGIN " + path)
    encoded = base64.b64encode(raw).decode("ascii")
    for i in range(0, len(encoded), 3000):
        print("FMT_DATA " + encoded[i:i+3000])
    print("FMT_END")
PY
