#!/usr/bin/env bash
# Generate the `ref` arm of the paired benchmark from the current library
# sources. See PROVENANCE.md for why the benchmark has two arms at all.
#
# ref is GENERATED, not committed: a checked-in copy of the library is 13 files
# of duplication that drifts silently, and drift is precisely what makes the two
# arms stop being comparable.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/../src/main/java/io/github/hbtweb/aliensignals"
dst="$here/src/main/java/io/github/hbtweb/aliensignals/ref"

[ -d "$src" ] || { echo "library sources not found at $src" >&2; exit 1; }

mkdir -p "$dst"
rm -f "$dst"/*.java
for f in "$src"/*.java; do
  sed 's/^package io\.github\.hbtweb\.aliensignals;/package io.github.hbtweb.aliensignals.ref;/' \
    "$f" > "$dst/$(basename "$f")"
done
echo "regenerated $(ls -1 "$dst"/*.java | wc -l) files into ref/ from the current tree"
