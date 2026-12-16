#!/usr/bin/env bash
set -euo pipefail

here=$(cd -- "$(dirname -- "$0")" && pwd)
if [[ $# -ne 5 || $1 == --help ]]; then
    cat <<'HELP'
Usage: run.sh contextual|spark-filtered APP.jar MAIN_CLASS JRE_DIR NEW_OUTPUT_DIR

Use Java 21. In a sibling cfl-idr-with-gll checkout (feature/par-packed-loops),
initialize submodules with git submodule update --init and run ./gradlew shadowJar.
In Qilin run
./gradlew -PucfsDir=../cfl-idr-with-gll/ucfs :qilin.ucfs:installDist

CFLIDR_JAR overrides the sibling shadow JAR. JAVA_HEAP sets the heap per JVM.
The two JVMs run sequentially. Both inputs depend on the result of s-2c.
Only contextual retains variable and allocation contexts. The filtered Spark
graph is for graph size and resource experiments only.
HELP
    if [[ ${1:-} == --help ]]; then exit 0; fi
    exit 2
fi
case $1 in
    contextual) exporter=ExportSinglePar; solver=BenchmarkCallLoops; extra=(packed solve) ;;
    spark-filtered) exporter=ExportFiltered; solver=PackedPAR; extra=() ;;
    *) echo "Unknown graph mode: $1" >&2; exit 2 ;;
esac
lib="$here/../../build/install/qilin.ucfs/lib"
cfl=${CFLIDR_JAR:-"$here/../../../../cfl-idr-with-gll/build/libs/cfl-idr-with-gll-all.jar"}
[[ -d $lib && -r $cfl ]] || { echo 'Build both projects first. See --help.' >&2; exit 1; }
[[ -r $2 && -d $4 ]] || { echo 'Check the application JAR and JRE directory.' >&2; exit 1; }
mkdir -- "$5"
jvm=("-Xmx${JAVA_HEAP:-8g}" -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError)
java "${jvm[@]}" -Xss4m -cp "$lib/*" "qilin.ucfs.after.$exporter" "$5/input" \
    --pointstoanalysis s-2c --singleentry --apppath "$2" --mainclass "$3" --jre "$4" --clinitmode ONFLY --emptycontextforignoretypes --mergeheap --precisearray --preciseexceptions
# Keep Qilin's dependencies out of the PAR process.
java "${jvm[@]}" -Xss64m -Ducfs.rsm.bulk-derivatives=true -cp "$cfl" \
    "$here/$solver.java" "$5/input" "$5/result" "${extra[@]}"
