#!/bin/bash -e
# Fails unless this checkout is fit to cut the Android release v<version> (docs/RELEASING.md, "Android"):
#
#   android-release-guard.sh 1.10.0      before `gh release create v1.10.0 --target <HEAD> naqi-1.10.0.apk`
#
# On success it prints that command with the checked SHA in --target. Without --target, GitHub creates the tag
# on main's tip when the release is published, and a merge during the build would move it off the APK's commit.
#
# It refuses when the working tree has changes (untracked files too: the APK is built from it), HEAD is not
# main or not origin/main after a fetch, the tag v<version> exists locally or on origin, <version> is not
# versionName in apps/android/app/build.gradle.kts, or the Android workflow has no successful push run on
# exactly HEAD (main is not branch-protected, so a PR can merge with red or unfinished CI). It prints every
# problem it finds; the network checks run only once the local ones pass. No page-depth check: an Android
# release goes in at the top of the list (release-depth.sh guards the desktop releases).
# Tested by android-release-guard.test.sh, which puts a fake `gh` first on PATH.
# Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
VERSION=$1
REPO=${GITHUB_REPOSITORY:-haithamassoli/NaqiHalalVideoFilter}
GRADLE=apps/android/app/build.gradle.kts
if [ -z "$VERSION" ] || [ -n "$2" ]; then
  echo "Usage: $0 <version>   (e.g. 1.10.0 or 1.10.0-beta1, without the v)" >&2
  exit 2
fi
TOP=$(git rev-parse --show-toplevel)
cd "$TOP"
TAG=v$VERSION
PROBLEMS=()

if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-beta[0-9]+)?$ ]]; then
  PROBLEMS+=("'$VERSION' is not X.Y.Z or X.Y.Z-betaN (give it without the v)")
fi
BRANCH=$(git rev-parse --abbrev-ref HEAD)
[ "$BRANCH" = main ] || PROBLEMS+=("On branch '$BRANCH', not main")
[ -z "$(git status --porcelain)" ] || PROBLEMS+=("The working tree has changes or untracked files (see git status)")
NAME=$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"[[:space:]]*$/\1/p' "$GRADLE" 2>/dev/null || true)
[ "$NAME" = "$VERSION" ] || PROBLEMS+=("versionName in $GRADLE is '$NAME', not '$VERSION' (bump it on main first)")
if git rev-parse --quiet --verify "refs/tags/$TAG" >/dev/null; then
  PROBLEMS+=("The tag $TAG already exists locally")
fi

# Compare with FETCH_HEAD, not origin/main: a custom fetch refspec may leave origin/main stale.
if [ ${#PROBLEMS[@]} -gt 0 ]; then
  :
elif ! git fetch --quiet origin main; then
  PROBLEMS+=("Could not fetch origin main to check that HEAD is current")
elif [ "$(git rev-parse HEAD)" != "$(git rev-parse --verify FETCH_HEAD)" ]; then
  PROBLEMS+=("HEAD is not origin/main (git pull --ff-only, or merge your commits through a pull request)")
else
  HEAD_SHA=$(git rev-parse HEAD)
  # ls-remote --exit-code: 0 found, 2 not found, anything else failed.
  RC=0
  git ls-remote --quiet --exit-code origin "refs/tags/$TAG" >/dev/null || RC=$?
  if [ "$RC" -eq 0 ]; then
    PROBLEMS+=("The tag $TAG already exists on origin")
  elif [ "$RC" -ne 2 ]; then
    PROBLEMS+=("Could not list the tags on origin to check $TAG")
  fi
  if ! command -v gh >/dev/null 2>&1; then
    PROBLEMS+=("gh not found; it is needed to check the Android workflow on $HEAD_SHA")
  elif ! CI=$(gh run list -R "$REPO" --workflow android.yml --event push --commit "$HEAD_SHA" \
                --json status,conclusion --jq '.[0] // empty | "\(.status) \(.conclusion)"' 2>&1); then
    PROBLEMS+=("Could not read the Android workflow runs on $HEAD_SHA: $CI")
  elif [ "$CI" != "completed success" ]; then
    PROBLEMS+=("Android workflow on $HEAD_SHA: ${CI:-no push run found}, not 'completed success' (wait for it, or fix main)")
  fi
fi

if [ ${#PROBLEMS[@]} -gt 0 ]; then
  for problem in "${PROBLEMS[@]}"; do echo "Refused: $problem" >&2; done
  echo "Cut Android releases from a clean, up-to-date main whose Android workflow passed (docs/RELEASING.md)." >&2
  exit 1
fi
echo "Ready to release $TAG from $HEAD_SHA: OK."
echo "Build and sign naqi-$VERSION.apk from this checkout, then publish it on this commit:"
echo "  gh release create $TAG --target $HEAD_SHA naqi-$VERSION.apk"
