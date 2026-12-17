#!/usr/bin/env bash
# Builds the tool and runs the Java unit tests (Linux, macOS, Windows Git Bash).
#   JUNIT_CP  classpath with junit-4.13 and hamcrest-core-1.3 (platform separator)
set -euo pipefail
cd "$(dirname "$0")"
SEP=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";" ;; esac
./build.sh
: "${JUNIT_CP:?set JUNIT_CP to junit-4.13.jar${SEP}hamcrest-core-1.3.jar}"
rm -rf build/test-classes && mkdir -p build/test-classes
javac --release 17 -Xlint:all -Werror -cp "build/classes${SEP}${JUNIT_CP}" -d build/test-classes \
  $(find tests -name '*.java' -not -path 'tests/com.araconfig.ui.tests/*')
java -cp "build/classes${SEP}build/test-classes${SEP}${JUNIT_CP}" org.junit.runner.JUnitCore \
  com.araconfig.core.tests.ValidatorTest com.araconfig.core.tests.ArxmlTest \
  com.araconfig.core.tests.GeneratorTest com.araconfig.core.tests.ScopeAndGeneratorTest \
  com.araconfig.core.tests.RobustnessTest com.araconfig.core.tests.SchemaTest com.araconfig.core.tests.PreserveTest com.araconfig.cli.tests.CliTest
