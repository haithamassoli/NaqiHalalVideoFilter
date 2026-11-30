#!/bin/bash
# Tests android-release-guard.sh in throwaway git repos: a bare origin and a clone of it, with a copy of the
# guard and a made-up build.gradle.kts. A fake `gh` comes first on PATH, so nothing reaches GitHub, and the
# git config of this machine is left out, so nothing reaches the real checkout or its remotes.
# Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
set -u
GUARD="$(cd "$(dirname "$0")" && pwd)/android-release-guard.sh"
TMP=$(mktemp -d) || exit 1
trap 'rm -rf "$TMP"' EXIT
cd "$TMP" || exit 1 # never run setup from the real checkout
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 \
  GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.com \
  GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.com
unset GITHUB_REPOSITORY GIT_DIR GIT_WORK_TREE
FAILED=0

# Stand-in for `gh run list`: prints $FAKE_CI (default: a passing run) the way the guard's --jq formats it,
# or fails like an API error when it is "error". Any other call, such as one that drops the workflow, push
# or commit filter, fails, so every passing case also checks the query.
mkdir -p "$TMP/bin" "$TMP/nogh"
cat >"$TMP/bin/gh" <<'GH'
#!/bin/bash
want="run list -R haithamassoli/NaqiHalalVideoFilter --workflow android.yml --event push --commit $(git rev-parse HEAD) --json status,conclusion --jq *"
# shellcheck disable=SC2053 # $want is a glob pattern on purpose
[[ "$*" == $want ]] || { echo "unexpected gh call: $*" >&2; exit 1; }
[ "${FAKE_CI-}" = error ] && { echo "HTTP 502" >&2; exit 1; }
printf '%s\n' "${FAKE_CI-completed success}"
GH
chmod +x "$TMP/bin/gh"
# A PATH with only what the guard runs, and no gh.
for tool in git sed; do ln -s "$(command -v "$tool")" "$TMP/nogh/$tool"; done
export PATH="$TMP/bin:$PATH"

# $TMP/work: a clone on main, in sync with $TMP/origin.git, versionName 1.10.0. $TMP/other: a second clone
# that moves origin ahead. One && chain, so a failed step stops the run before anything else happens.
fresh() {
  cd "$TMP" &&
    rm -rf "$TMP/origin.git" "$TMP/work" "$TMP/other" &&
    git init -q --bare -b main "$TMP/origin.git" &&
    git clone -q "$TMP/origin.git" "$TMP/work" 2>/dev/null &&
    cd "$TMP/work" &&
    git checkout -q -B main &&
    mkdir -p .github/scripts apps/android/app &&
    cp "$GUARD" .github/scripts/android-release-guard.sh &&
    printf 'android {\n    defaultConfig {\n        versionCode = 33\n        versionName = "%s"\n    }\n}\n' \
      "${1:-1.10.0}" >apps/android/app/build.gradle.kts &&
    git add -A && git commit -q -m init && git push -q origin main &&
    git clone -q "$TMP/origin.git" "$TMP/other"
  # shellcheck disable=SC2181 # the chain above is too long for an if
  [ $? = 0 ] || { echo "FAIL test setup"; exit 1; }
}

advance_origin() {
  (cd "$TMP/other" && git commit -q --allow-empty -m remote && git push -q origin main)
}

# expect <name> <exit code> <text the output must contain> -- <guard args>
# $RUN overrides the guard's path (from a subdirectory), $RUN_PATH the PATH it runs with.
expect() {
  local name=$1 code=$2 text=$3 out rc
  shift 4
  out=$(PATH=${RUN_PATH:-$PATH} "${RUN:-.github/scripts/android-release-guard.sh}" "$@" 2>&1)
  rc=$?
  if [ "$rc" = "$code" ] && [[ "$out" == *"$text"* ]]; then
    echo "ok   $name"
  else
    echo "FAIL $name (exit $rc, wanted $code with \"$text\")"
    printf '%s\n' "$out" | sed 's/^/     /'
    FAILED=1
  fi
}

fresh
expect "clean, current main with green CI passes" 0 "Ready to release v1.10.0" -- 1.10.0
expect "prints the release command pinned to HEAD" 0 \
  "gh release create v1.10.0 --target $(git rev-parse HEAD) naqi-1.10.0.apk" -- 1.10.0
cd apps/android && RUN=../../.github/scripts/android-release-guard.sh \
  expect "passes from a subdirectory"        0 "Ready to release v1.10.0" -- 1.10.0
cd "$TMP/work" || exit 1
expect "no version refused"                  2 "Usage"                    --
expect "two arguments refused"               2 "Usage"                    -- 1.10.0 extra
expect "version with a v refused"            1 "not X.Y.Z"                -- v1.10.0
expect "version other than versionName refused" 1 "is '1.10.0', not '1.11.0'" -- 1.11.0

fresh 1.10.0-beta1
expect "pre-release version passes"          0 "Ready to release v1.10.0-beta1" -- 1.10.0-beta1

fresh; echo x >>apps/android/app/build.gradle.kts
expect "unstaged edit refused"               1 "working tree has changes" -- 1.10.0

fresh; echo x >>apps/android/app/build.gradle.kts; git add apps/android/app/build.gradle.kts
expect "staged edit refused"                 1 "working tree has changes" -- 1.10.0

fresh; touch apps/android/app/Stray.kt
expect "untracked file refused"              1 "working tree has changes" -- 1.10.0

fresh; git checkout -q -b feature
expect "other branch refused"                1 "On branch 'feature', not main" -- 1.10.0

fresh; git checkout -q --detach
expect "detached HEAD refused"               1 "not main"                 -- 1.10.0

fresh; git commit -q --allow-empty -m local
expect "ahead of origin refused"             1 "HEAD is not origin/main"  -- 1.10.0

fresh; advance_origin
expect "behind origin refused"               1 "HEAD is not origin/main"  -- 1.10.0

# origin/main stays stale under this refspec, so only FETCH_HEAD sees the new commit.
fresh; advance_origin; git config remote.origin.fetch '+refs/heads/nothing:refs/remotes/origin/nothing'
expect "behind under a custom refspec refused" 1 "HEAD is not origin/main" -- 1.10.0

fresh; git remote set-url origin "$TMP/missing.git"
expect "fetch failure refused"               1 "Could not fetch"          -- 1.10.0

fresh; git tag v1.10.0
expect "local tag refused"                   1 "v1.10.0 already exists locally" -- 1.10.0

fresh; (cd "$TMP/other" && git tag v1.10.0 && git push -q origin v1.10.0)
expect "tag only on origin refused"          1 "v1.10.0 already exists on origin" -- 1.10.0

fresh; export FAKE_CI="in_progress "
expect "CI still running refused"            1 "not 'completed success'"  -- 1.10.0
export FAKE_CI="completed failure"
expect "CI failed refused"                   1 "completed failure"        -- 1.10.0
export FAKE_CI="completed cancelled"
expect "CI cancelled refused"                1 "completed cancelled"      -- 1.10.0
export FAKE_CI=""
expect "no CI run on HEAD refused"           1 "no push run found"        -- 1.10.0
export FAKE_CI=error
expect "CI lookup failure refused"           1 "Could not read the Android workflow" -- 1.10.0
unset FAKE_CI

fresh; RUN_PATH=$TMP/nogh \
  expect "missing gh refused"                1 "gh not found"             -- 1.10.0

# Every problem is reported at once.
fresh; git checkout -q -b feature; touch stray
expect "several problems listed together"    1 "working tree has changes" -- 1.11.0
if [ "$(.github/scripts/android-release-guard.sh 1.11.0 2>&1 | grep -c '^Refused:')" = 3 ]; then
  echo "ok   branch, changes and versionName all refused"
else
  echo "FAIL branch, changes and versionName all refused"; FAILED=1
fi

[ "$FAILED" = 0 ] && echo "android-release-guard.sh: all tests passed"
exit $FAILED
