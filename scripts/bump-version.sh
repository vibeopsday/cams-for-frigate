#!/usr/bin/env bash
# Raises the app version in android/version.properties. Usage: bump-version.sh [patch|minor|major]   (default: patch)
# versionCode always goes up by 1 (Android needs it to increase for upgrades).
set -euo pipefail
. "$(dirname "$0")/env.sh"
file="$CAMS_ROOT/android/version.properties"
name="$(grep '^versionName=' "$file" | cut -d= -f2)"
code="$(grep '^versionCode=' "$file" | cut -d= -f2)"
IFS=. read -r major minor patch <<<"$name"
case "${1:-patch}" in
  patch) patch=$((patch + 1)) ;;
  minor) minor=$((minor + 1)); patch=0 ;;
  major) major=$((major + 1)); minor=0; patch=0 ;;
  *) fail "usage: bump-version.sh [patch|minor|major]" ;;
esac
printf 'versionName=%s.%s.%s\nversionCode=%s\n' "$major" "$minor" "$patch" "$((code + 1))" > "$file"
echo "Version: $name ($code) -> $major.$minor.$patch ($((code + 1)))"
