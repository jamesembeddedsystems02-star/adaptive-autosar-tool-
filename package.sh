#!/usr/bin/env bash
# Builds the release artefacts into dist/ (run ./test.sh first).
#   araconfig-<v>.jar                  CLI + core, run with: java -jar araconfig-<v>.jar
#   araconfig-runtime-<v>.tar.gz       C++14 ara::core / ara::com headers for generated code
#   araconfig-example-<v>.zip          radar-fusion ARXML, validation report, generated output
#   SHA256SUMS.txt
set -euo pipefail
cd "$(dirname "$0")"
V=$(sed -n 's/.*VERSION = "\(.*\)";/\1/p' bundles/com.araconfig.core/src/main/java/com/araconfig/core/Version.java)
if [[ -n "${RELEASE_TAG:-}" && "${RELEASE_TAG#v}" != "$V" ]]; then
  echo "tag $RELEASE_TAG does not match Version.VERSION $V" >&2; exit 1
fi
test -f build/araconfig.jar && test -d build/sample/gen || { echo "run ./test.sh first" >&2; exit 1; }
rm -rf dist && mkdir -p dist
cp build/araconfig.jar "dist/araconfig-$V.jar"
tar --sort=name --owner=0 --group=0 --mtime='2026-01-01' -czf "dist/araconfig-runtime-$V.tar.gz" runtime
( cd build/sample && rm -rf ex && mkdir -p ex && cp -r radar_fusion.arxml validation_report.html gen ex/ \
  && cd ex && zip -qr "../../../dist/araconfig-example-$V.zip" . )
( cd dist && sha256sum * > SHA256SUMS.txt )
ls -l dist
