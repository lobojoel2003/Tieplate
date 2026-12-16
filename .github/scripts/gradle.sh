#!/usr/bin/env bash
# Runs Gradle and, if it fails, reports the "What went wrong" section and any
# compiler or lint errors as a GitHub annotation, so a failure can be read from
# the check run without opening the log.
set -uo pipefail
log="$(mktemp)"
./gradlew --console=plain "$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
if [ "$status" -ne 0 ]; then
  summary="$(grep -E -A12 "What went wrong|^e: |Error:|Lint found|FAILED$|Exception" "$log" | grep -v '^--$' | head -80)"
  summary="${summary//'%'/'%25'}"
  summary="${summary//$'\r'/}"
  summary="${summary//$'\n'/'%0A'}"
  echo "::error title=Gradle failed (gradle $*)::${summary}"
fi
exit "$status"
