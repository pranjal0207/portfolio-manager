#!/bin/sh
# Compile everything, run the JUnit tests under JaCoCo, write line-coverage reports.
# Needs (never committed): TOOLS dir with junit-4.13.2.jar, hamcrest-core-1.3.jar,
# org.jacoco.agent-0.8.12-runtime.jar, org.jacoco.cli-0.8.12-nodeps.jar; and JDATEPICKER=path to jdatepicker-1.3.4.jar.
# usage: TOOLS=/path JDATEPICKER=/path/jdatepicker-1.3.4.jar sh test/coverage.sh      (run from the repo root)
set -e
: "${TOOLS:?set TOOLS}"; : "${JDATEPICKER:?set JDATEPICKER}"
CP="$TOOLS/junit-4.13.2.jar:$TOOLS/hamcrest-core-1.3.jar"
JACOCO="java -jar $TOOLS/org.jacoco.cli-0.8.12-nodeps.jar"
rm -rf out; mkdir -p out/all out/test out/scope
javac -Xlint:-options -cp "$JDATEPICKER" -d out/all $(find src -name '*.java')
javac -Xlint:-options -cp "out/all:$CP:$JDATEPICKER" -d out/test $(find test -name '*.java')

CLASSES="unit.ConnectionHolderTest unit.StrategyFactoryTest unit.DBHandlerTest unit.ModelTest unit.GUIControllerTest unit.CsvAndHttpTest unit.ModelsAndUtilsTest unit.TextBasedViewImplTest fold.FoldUnitTest"
# The window tests open real windows: SWING=1 only under a virtual display (test/swing.sh).
if [ -n "$SWING" ]; then CLASSES="$CLASSES views.ViewsTest"; fi
java -javaagent:$TOOLS/org.jacoco.agent-0.8.12-runtime.jar=destfile=out/jacoco.exec \
  ${TZ_JVM:+-Duser.timezone=$TZ_JVM} -cp "out/all:out/test:$CP:$JDATEPICKER" org.junit.runner.JUnitCore $CLASSES | tee out/junit.log | grep -E "^(OK|Tests run|[0-9]+\))"

# Scope rule: every class under src/ EXCEPT the Swing views (package views, except GUIView,
# TextBasedView, TextBasedViewImpl, which contain no Swing code) and the default-package Runner.
(cd out/all && find . -name '*.class') | while read -r f; do
  case "$f" in
    ./Runner.class) continue ;;
    ./views/GUIView.class|./views/TextBasedView.class|./views/TextBasedViewImpl.class) ;;
    ./views/*) continue ;;
  esac
  mkdir -p "out/scope/$(dirname "$f")"; cp "out/all/$f" "out/scope/$f"
done
$JACOCO report out/jacoco.exec --classfiles out/scope --sourcefiles src --csv out/scope.csv --html out/scope-html --xml out/scope.xml >/dev/null 2>&1
$JACOCO report out/jacoco.exec --classfiles out/all --sourcefiles src --csv out/all.csv >/dev/null 2>&1
for f in scope all; do
  echo "== $f =="
  awk -F, 'NR>1{m[$2]+=$8;c[$2]+=$9;M+=$8;C+=$9} END{for(p in m) printf "%-12s lines %d/%d = %.2f%%\n",p,c[p],m[p]+c[p],100*c[p]/(m[p]+c[p]); printf "TOTAL        lines %d/%d = %.2f%%\n",C,M+C,100*C/(M+C)}' out/$f.csv
done
