#!/usr/bin/env bash
# Runs gradle with the given args; on failure, republishes the key error lines as a GitHub annotation
# so failures are readable from the run summary / API without downloading raw logs.
set +e
gradle --no-daemon --stacktrace "$@" > build.log 2>&1
code=$?
tail -n 40 build.log
if [ $code -ne 0 ]; then
  msg=$(grep -E "^e: |What went wrong|FAILED|Caused by|AssertionError|error:|Unresolved|Execution failed" -A3 build.log | head -120 \
        | sed 's/%/%25/g' | awk '{printf "%s%%0A", $0}')
  echo "::error title=Gradle failure::${msg}"
fi
exit $code
