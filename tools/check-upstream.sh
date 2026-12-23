#!/bin/sh
# Lists what the original app (IMD TV) has changed since we last merged it. Changes nothing here.
# Exit code: 0 = up to date, 10 = there are new changes, anything else = the check failed.
set -e
cd "$(dirname "$0")/.."
URL=https://github.com/majorleeevil/imd-tv
git remote get-url upstream >/dev/null 2>&1 || git remote add upstream "$URL"
git fetch --quiet --no-tags upstream main
base=$(git merge-base HEAD upstream/main) || { echo "No shared history: run this in a full clone (git fetch --unshallow)"; exit 2; }
ver() { git show "$1:app/build.gradle.kts" | sed -n 's/.*versionName = "\(.*\)".*/\1/p'; }
n=$(git rev-list --count "$base..upstream/main")
echo "Original: $(ver upstream/main) at $(git rev-parse --short upstream/main). We include it up to $(ver "$base") at $(git rev-parse --short "$base")."
[ "$n" -eq 0 ] && { echo "Up to date with the original."; exit 0; }
echo "$n new commit(s):"; git log --no-merges --date=short --format='  %ad %h %s' "$base..upstream/main" | cut -c1-220
echo "Files both sides changed (likely conflicts):"
git diff --name-only "$base" HEAD | sort > /tmp/ours.$$; git diff --name-only "$base" upstream/main | sort | comm -12 /tmp/ours.$$ - | sed 's/^/  /'; rm -f /tmp/ours.$$
exit 10
