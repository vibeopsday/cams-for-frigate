#!/usr/bin/env bash
# Automated checks: no hardcoded endpoints, secrets, or telemetry SDKs.
set -euo pipefail
. "$(dirname "$0")/env.sh"
cd "$CAMS_ROOT"
bad=0
if grep -rnE "https?://[^\"' ]*[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}" android/app/src scripts --include=* 2>/dev/null | grep -v "/test/" ; then echo "hardcoded IP URL"; bad=1; fi
if grep -rnEi "firebase|crashlytics|analytics|play-services|sentry" android/app/build.gradle.kts android/gradle/libs.versions.toml android/app/src/main; then echo "forbidden SDK"; bad=1; fi
if git ls-files >/dev/null 2>&1 && git ls-files | grep -E "local.env$|\.jks$"; then echo "secret file tracked"; bad=1; fi
# URLs with embedded credentials (scheme://user:pass@) in any tracked file; {PLACEHOLDER} values are allowed.
if git ls-files >/dev/null 2>&1 && git grep -nIE "[a-zA-Z][a-zA-Z0-9+.-]*://[^/[:space:]\"'@{}:]+:[^/[:space:]\"'{}]+@" -- . ':!scripts/check-rules.sh'; then echo "URL with embedded credentials tracked"; bad=1; fi
# Text the user sees lives in res/values/strings.xml (English) and res/values-ro/strings.xml, never in the code.
if grep -rnE '(Text\(|contentDescription = )"[A-Za-z]' android/app/src/main/kotlin; then echo "user-visible text in code: move it to strings.xml"; bad=1; fi
if ! python3 - "android/app/src/main/res" <<'PY'
import re, sys
base = sys.argv[1]
keys = lambda f: set(re.findall(r'<(?:string|plurals) name="([^"]+)"(?! translatable="false")', open(f).read()))
missing = keys(base + "/values/strings.xml") - keys(base + "/values-ro/strings.xml")
if missing: print("not translated to Romanian:", sorted(missing)); sys.exit(1)
PY
then bad=1; fi
[ $bad -eq 0 ] && echo "Rule checks passed."
exit $bad
