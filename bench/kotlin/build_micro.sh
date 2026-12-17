#!/usr/bin/env bash
# Compile each selected program separately, keeping source line numbers for probes.
set -euo pipefail
shopt -s nullglob
root=$(cd "$(dirname "$0")" && pwd)
: "${KOTLIN_HOME:?Set KOTLIN_HOME to the Kotlin compiler distribution}"
: "${COROUTINES_JAR:?Set COROUTINES_JAR to kotlinx-coroutines-core-jvm.jar}"
stdlib="$KOTLIN_HOME/lib/kotlin-stdlib.jar"
[[ -f "$stdlib" && -f "$COROUTINES_JAR" ]] || { echo "Missing Kotlin runtime or coroutines JAR" >&2; exit 1; }
variant=${VARIANT:-indy}
case "$variant" in
  indy) flags=() ;;
  class) flags=(-Xlambdas=class -Xsam-conversions=class) ;;
  nodefault) flags=(-jvm-default=disable) ;;
  classnd) flags=(-Xlambdas=class -Xsam-conversions=class -jvm-default=disable) ;;
  noassert) flags=(-Xno-param-assertions -Xno-call-assertions) ;;
  *) echo "Unknown variant: $variant" >&2; exit 1 ;;
esac
out="$root/build/$variant"
mkdir -p "$out"
if (( $# == 0 )); then
  set -- "$root"/{micro,k3/micro}/*/MAIN
  for path do
    name=${path%/MAIN}
    programs+=("${name##*/}")
  done
else
  programs=("$@")
fi
for name in "${programs[@]}"; do
  [[ "$name" =~ ^[a-z][a-z0-9]+$ ]] || { echo "Invalid program: $name" >&2; exit 1; }
  src="$root/micro/$name"
  if [[ -f "$root/k3/micro/$name/MAIN" ]]; then src="$root/k3/micro/$name"; fi
  [[ -f "$src/MAIN" ]] || { echo "Unknown program: $name" >&2; exit 1; }
  classes="$out/$name/classes"
  rm -rf -- "$classes"
  mkdir -p "$classes"
  javac --release 8 -g -d "$classes" "$root/kcheck/kcheck/Check.java"
  kt=("$src"/*.kt)
  java=("$src"/*.java)
  if (( ${#kt[@]} )); then
    "$KOTLIN_HOME/bin/kotlinc" -jvm-target 1.8 "${flags[@]}" -cp "$COROUTINES_JAR:$classes" \
      -d "$classes" "${kt[@]}" "${java[@]}"
  fi
  if (( ${#java[@]} )); then
    javac --release 8 -g -cp "$classes:$stdlib:$COROUTINES_JAR" -d "$classes" "${java[@]}"
  fi
  main=$(<"$src/MAIN")
  "${RUN_JAVA:-java}" -cp "$classes:$stdlib:$COROUTINES_JAR" "$main"
  echo "$name ($variant) ran successfully"
done
