#!/usr/bin/env bash
# Instructions retired per operation, for both benchmark arms.
#
# Wall-clock is not usable on a shared machine; see InstrSlope's javadoc.
# This counts only our own retired instructions and takes a two-point slope,
# which cancels JVM startup and JIT.
#
#   ./instr-slope.sh deepChain [reps]
#
set -euo pipefail
shape="${1:?usage: instr-slope.sh <shape> [reps]}"
reps="${2:-3}"
lo=1000000
hi=3000000
cpu="${INSTR_SLOPE_CPU:-4}"

# The library comes from the sibling module's build output, not from ~/.m2:
# a stale installed jar would silently measure the wrong tree, and an arm that
# fails to load reports 0 instr/op rather than an error.
here="$(cd "$(dirname "$0")" && pwd)"
lib="$here/../target/classes"
[ -d "$lib" ] || { echo "build the library first: (cd .. && mvn -q compile)" >&2; exit 1; }
cp="$here/target/classes:$lib"

count() { # impl n
  taskset -c "$cpu" perf stat -e instructions -x, \
    java -cp "$cp" io.github.hbtweb.aliensignals.bench.InstrSlope "$1" "$shape" "$2" 2>&1 \
    | grep "instructions/u" | grep -v "not counted" | cut -d, -f1
}

slope() { echo $(( ($(count "$1" $hi) - $(count "$1" $lo)) / (hi - lo) )); }

echo "shape=$shape  (slope over N=$lo..$hi, cpu $cpu)"
for r in $(seq 1 "$reps"); do
  r_ref=$(slope ref); r_opt=$(slope opt)
  printf 'rep%-3s ref=%-8s opt=%-8s delta=%+d instr/op\n' "$r" "$r_ref" "$r_opt" "$((r_opt - r_ref))"
done
echo "note: run-to-run floor is roughly +/-200 instr/op here; smaller deltas are not"
echo "      resolvable. Cheap shapes (bareSignal) do only tens of instr/op, so the"
echo "      floor swamps them entirely and a negative slope just means noise."
