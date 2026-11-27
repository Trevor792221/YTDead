#!/usr/bin/env bash
# Builds the YTDead patch bundle for ReVanced Manager: ReVanced's official patches with the
# "YTDead ad blocking" patch (revanced/overlay) added.
#
#   revanced/build.sh [work-dir]
#   -> <work-dir>/revanced-patches/patches/build/libs/patches-<version>.rvp
#
# ReVanced's build tools are on GitHub Packages, which needs a GitHub login even for public
# packages: set ORG_GRADLE_PROJECT_githubPackagesUsername / ..._githubPackagesPassword
# (in GitHub Actions: github.actor and secrets.GITHUB_TOKEN; locally a token with read:packages).
set -euo pipefail

# ReVanced's patches, from their GitLab repository (no longer published on GitHub).
PATCHES_REPO="https://gitlab.com/ReVanced/revanced-patches.git"
PATCHES_COMMIT="015fe10a23ea5b919a3fda6e7da2c176517ae75d"

here="$(cd "$(dirname "$0")" && pwd)"
work="${1:-$here/build}"
src="$work/revanced-patches"

mkdir -p "$work"
if [ ! -d "$src/.git" ]; then
  git init -q "$src"
  git -C "$src" remote add origin "$PATCHES_REPO"
fi
git -C "$src" fetch -q --depth 1 origin "$PATCHES_COMMIT"
git -C "$src" checkout -q --force FETCH_HEAD
git -C "$src" clean -q -fdx -e build -e .gradle

# The YTDead patch (patches/) and its extension code (extensions/ytdead).
cp -R "$here/overlay/." "$src/"

# Name the bundle so it is told apart from ReVanced's own in ReVanced Manager.
sed -i \
  -e 's|name = "ReVanced Patches"|name = "YTDead Patches"|' \
  -e 's|description = "Patches for ReVanced"|description = "ReVanced patches with YTDead ad blocking"|' \
  "$src/patches/build.gradle.kts"

cd "$src"
./gradlew :patches:buildAndroid --no-daemon
ls -l patches/build/libs/
