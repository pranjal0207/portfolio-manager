#!/bin/sh
# coverage.sh including the window tests, in a Linux container with a virtual display, so no window
# opens on your screen. Needs: docker; TOOLS and JDATEPICKER as in coverage.sh;
# TZ_JVM=Area/City picks the JVM time zone.
set -e
: "${TOOLS:?set TOOLS}"; : "${JDATEPICKER:?set JDATEPICKER}"
IMAGE=portfolio-manager-xvfb
docker build -q -t $IMAGE - <<'DOCKERFILE' >/dev/null
FROM eclipse-temurin:11-jdk-jammy
RUN apt-get update && apt-get install -y --no-install-recommends xvfb xauth libxrender1 libxtst6 libxi6 fontconfig fonts-dejavu-core
DOCKERFILE
# Files are copied in, not mounted, so this works where Docker may not read the folder.
C=$(docker create --init -e SWING=1 -e TOOLS=/tools -e JDATEPICKER=/jdatepicker.jar -e TZ_JVM -w /repo $IMAGE \
  xvfb-run -a sh test/coverage.sh)
trap 'docker rm -f $C >/dev/null' EXIT
docker cp "$TOOLS/." $C:/tools
docker cp "$JDATEPICKER" $C:/jdatepicker.jar
docker cp src $C:/repo/src
docker cp test $C:/repo/test
status=0; docker start -a $C || status=$?
mkdir -p out && docker cp $C:/repo/out/. out/   # reports and the JUnit log
exit $status
