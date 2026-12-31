#!/bin/sh
set -eu
sdk="$1"; build="$2"; here="$(dirname "$0")"; work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
for p in have index; do
 "$sdk/jerry-snapshot" generate -o "$work/$p.bc" "$here/compiled-$p-bridge.js"
 [ "$p" = index ] && page=index || page=link
 "$sdk/jerry" --mem-stats --exec-snapshot "$work/$p.bc" --exec-snapshot "$build/pages/$page/index.bc" "$here/compiled-$p-run.js"
done
