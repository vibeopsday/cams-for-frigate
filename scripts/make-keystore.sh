#!/usr/bin/env bash
# Creates a release keystore in ./keystore/ with a random password and records it in local.env.
set -euo pipefail
. "$(dirname "$0")/env.sh"
cd "$CAMS_ROOT"
[ -f local.env ] && grep -q '^CAMS_KEYSTORE=.\+' local.env && fail "local.env already defines CAMS_KEYSTORE"
mkdir -p keystore
pass="$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)"
keytool -genkeypair -keystore keystore/cams.jks -alias cams -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$pass" -keypass "$pass" -dname "CN=Cams" >/dev/null
umask 077
{ echo "CAMS_KEYSTORE=keystore/cams.jks"; echo "CAMS_KEYSTORE_PASSWORD=$pass"; echo "CAMS_KEY_ALIAS=cams"; echo "CAMS_KEY_PASSWORD=$pass"; } >> local.env
echo "Keystore created: keystore/cams.jks (credentials in local.env). Back both up; losing them prevents app upgrades."
