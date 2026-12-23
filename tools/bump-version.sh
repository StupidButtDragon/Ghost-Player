#!/bin/sh
# Gives the app its next version: tools/bump-version.sh [patch|minor|major]. versionCode always goes up by one.
set -e
cd "$(dirname "$0")/.."
F=app/build.gradle.kts
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' $F); name=$(sed -n 's/^ *versionName = "\([0-9.]*\)"$/\1/p' $F)
IFS=. read -r a b c <<V
$name
V
case "${1:-patch}" in
  patch) c=$((c+1));; minor) b=$((b+1)); c=0;; major) a=$((a+1)); b=0; c=0;;
  *) echo "usage: $0 [patch|minor|major]"; exit 1;;
esac
sed -i.bak "s/versionCode = $code\$/versionCode = $((code+1))/; s/versionName = \"$name\"/versionName = \"$a.$b.$c\"/" $F && rm -f $F.bak
echo "$name ($code) -> $a.$b.$c ($((code+1)))"
