#!/usr/bin/env bash
# Offline build of the headless tool chain (core + CLI) with plain javac.
# The Maven/Tycho build (pom.xml) is the production build; this script needs
# only a JDK 17+ and is used where Maven Central is not reachable.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/classes && mkdir -p build/classes
javac --release 17 -Xlint:all -Werror -d build/classes $(find bundles -path '*/src/main/java/*.java' -not -path 'bundles/com.araconfig.ui/*')
jar --create --file build/araconfig.jar --main-class com.araconfig.cli.Main -C build/classes .
echo "built build/araconfig.jar"
