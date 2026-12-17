#!/usr/bin/env bash
# Full verification: Java unit tests, then generate the sample project,
# build the generated C++ with -Werror and run its GoogleTest suite.
#   JUNIT_CP     classpath with junit-4.13 and hamcrest-core-1.3
#   GTEST_DIR    GoogleTest source tree (else find_package(GTest))
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
: "${JUNIT_CP:?set JUNIT_CP to junit-4.13.jar:hamcrest-core-1.3.jar}"
mkdir -p build/test-classes
javac --release 17 -Xlint:all -Werror -cp "build/classes:$JUNIT_CP" -d build/test-classes \
  $(find tests -name '*.java')
java -cp "build/classes:build/test-classes:$JUNIT_CP" org.junit.runner.JUnitCore \
  com.araconfig.core.tests.ValidatorTest com.araconfig.core.tests.ArxmlTest \
  com.araconfig.core.tests.GeneratorTest com.araconfig.core.tests.ScopeAndGeneratorTest com.araconfig.cli.tests.CliTest

W=build/sample && rm -rf "$W" && mkdir -p "$W"
java -jar build/araconfig.jar new --sample radar-fusion "$W/radar_fusion.arxml"
java -jar build/araconfig.jar validate "$W/radar_fusion.arxml" --report "$W/validation_report.html"
java -jar build/araconfig.jar generate "$W/radar_fusion.arxml" -o "$W/gen"
cmake -S "$W/gen" -B "$W/build" -DARACONFIG_RUNTIME_DIR="$PWD/runtime" \
  ${GTEST_DIR:+-DARACONFIG_GTEST_DIR="$GTEST_DIR"} -DCMAKE_BUILD_TYPE=Debug >/dev/null
cmake --build "$W/build" -j"$(nproc)"
(cd "$W/build" && ctest --output-on-failure)
echo "ALL CHECKS PASSED"
