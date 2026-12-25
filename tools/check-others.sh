#!/bin/sh
# Lists what the other players in tools/others.txt have changed since we last looked. Changes nothing here,
# except with --seen, which notes the commits listed by the last check as looked at.
# Exit code: 0 = nothing new, 10 = there are new changes, 2 = one or more could not be checked.
cd "$(dirname "$0")/.." || exit 2
LIST=tools/others.txt; KEEP=$(git rev-parse --git-dir)/others; mkdir -p "$KEEP"; code=0
while read -r url seen; do
  case $url in ''|\#*) continue ;; esac
  name=${url##*/}; copy=$KEEP/$name.git
  if [ "$1" = --seen ]; then
    [ -f "$copy/listed" ] && sed "s|^$url .*|$url $(cat "$copy/listed")|" $LIST > "$KEEP/list" && cat "$KEEP/list" > $LIST
    continue
  fi
  # Commits only, no files: small and quick.
  [ -d "$copy" ] || git clone --quiet --bare --filter=tree:0 "$url" "$copy" </dev/null || { rm -rf "$copy"; echo "$name: could not be reached"; code=2; continue; }
  git -C "$copy" fetch --quiet --no-tags --filter=tree:0 origin HEAD </dev/null || { echo "$name: could not be reached"; code=2; continue; }
  new=$(git -C "$copy" rev-parse FETCH_HEAD)
  [ "$new" = "$seen" ] && { echo "$name: nothing new"; echo "$new" > "$copy/listed"; continue; }
  git -C "$copy" merge-base --is-ancestor "$seen" "$new" 2>/dev/null </dev/null || { echo "$name: its history was rewritten since $seen; compare it by hand"; code=2; continue; }
  echo "$name: $(git -C "$copy" rev-list --count --no-merges "$seen..$new") new commit(s), to $(git -C "$copy" rev-parse --short "$new"):"
  git -C "$copy" log --no-merges --date=short --format='  %ad %h %s' "$seen..$new" | cut -c1-200
  echo "$new" > "$copy/listed"; [ $code -eq 0 ] && code=10
done < $LIST
exit $code
