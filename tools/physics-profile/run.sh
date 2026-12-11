#!/usr/bin/env bash
set -eu
root="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
javac -d "$tmp" "$root/tools/physics-profile/SizeAgent.java"
printf 'Premain-Class: SizeAgent\n' > "$tmp/manifest"
jar cfm "$tmp/size.jar" "$tmp/manifest" -C "$tmp" SizeAgent.class
export AM_PHYSICS_PROFILE=1 AM_PHYSICS_SIZE=1 AM_PHYSICS_AGENT="$tmp/size.jar"
"$root/gradlew" -p "$root/pc" -I "$root/tools/physics-profile/profile.gradle" runPhysicsProfile "$@"
