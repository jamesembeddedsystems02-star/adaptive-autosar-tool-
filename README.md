# AraConfig: Adaptive AUTOSAR configuration tool chain

AraConfig designs, configures, validates and generates Adaptive AUTOSAR ECU
software. It follows the same workflow and architecture as Vector's DaVinci
Developer Adaptive and DaVinci Configurator Adaptive: Java on Eclipse/OSGi,
an AUTOSAR model stored as ARXML, rule-based validation with solving actions,
and a headless CLI for CI.

```
 Author / import ARXML  ──►  Validate (+ solving actions)  ──►  Generate
   model + editors             consistency, ISO 26262,           C++ ara::com API, unit tests,
   (Eclipse UI: next)          ISO/SAE 21434 rules               manifests, vsomeip, report
```

## Working with DaVinci and other AUTOSAR tools

Projects are exchanged as **standard AUTOSAR ARXML** (schema r4.0, R20-11 to
R24-11, default R22-11). You can export from DaVinci and import here, or the
other way round. AraConfig reads the standard elements written by other
tools:

- `SERVICE-INTERFACE`
- `STD-CPP-IMPLEMENTATION-DATA-TYPE`
- `ADAPTIVE-APPLICATION-SW-COMPONENT-TYPE`
- `EXECUTABLE`, `MACHINE`, `PROCESS`, `STARTUP-CONFIG`
- `SOMEIP-SERVICE-INTERFACE-DEPLOYMENT`
- `PROVIDED-`/`REQUIRED-SOMEIP-SERVICE-INSTANCE`
- `SERVICE-INSTANCE-TO-PORT-PROTOTYPE-MAPPING`

References are resolved by short-name, so the other tool's package layout
doesn't matter, and several files merge into one project. Data the AUTOSAR
schema has no element for (ASIL, trust boundary, platform modules) is stored
in `ADMIN-DATA/SDGS`, which conforming tools preserve.

DaVinci's own project files and DML are proprietary and not published, so
AraConfig doesn't read or write them.

## Quick start

```bash
./build.sh                                    # JDK 17+, no other dependencies
java -jar build/araconfig.jar new --sample radar-fusion radar.arxml
java -jar build/araconfig.jar validate radar.arxml --report report.html
java -jar build/araconfig.jar generate radar.arxml -o gen
cmake -S gen -B gen/build -DARACONFIG_RUNTIME_DIR=$PWD/runtime && cmake --build gen/build
(cd gen/build && ctest)
```

Full verification (Java tests, then generate the sample, build it with
`-Werror` and run the generated tests):

```bash
JUNIT_CP=junit-4.13.2.jar:hamcrest-core-1.3.jar GTEST_DIR=/path/to/googletest ./test.sh
```

## CLI

| Command | Purpose |
|---|---|
| `new --sample radar-fusion OUT.arxml` | Create the example project |
| `validate FILE... [--report r.html] [--fix -o OUT.arxml]` | Run all rules; optionally apply the solving actions |
| `generate FILE... -o DIR` | Generate code and configuration (refused while errors exist) |
| `export FILE... -o OUT.arxml [--release R23-11]` | Merge files and/or retarget the AUTOSAR release |
| `info FILE...` | Element counts |

Exit codes: `0` ok, `1` validation errors, `2` usage, `3` I/O or ARXML error.

## What is configured

| Area | Elements |
|---|---|
| Application design | C++ data types (alias, struct, vector, array, enum), service interfaces (events, methods, fields, ASIL), adaptive SW components and ports, executables |
| Machine and execution | Machines, network endpoints, function groups and states, processes (state dependencies, execution dependencies, scheduling, core affinity, uid/gid, memory budget, timeouts) |
| Communication | SOME/IP service interface deployments (service/event/method/field ids, transport, event groups), provided and required service instances (instance ids, ports, SD timing, E2E profile, secure channel, trust boundary) |
| Platform modules | Log and Trace (DLT), Persistency, Platform Health Management, Crypto key slots, Identity and Access Management |

## What is generated

| Output | Notes |
|---|---|
| `include/<ns>/<Type>.h` | C++14 data types |
| `include/<ns>/<Iface>_common.h`, `_proxy.h`, `_skeleton.h` | ara::com service API (FindService, OfferService, events, methods, fields) |
| `test/<Iface>_test.cpp` | GoogleTest unit tests for every event, method and field, plus error paths |
| `src/<Process>/main.cpp` | Application template, written once and never overwritten |
| `manifests/<machine>/...json` | Machine, execution, service instance and platform manifests |
| `vsomeip/<machine>.json` | vsomeip 3 configuration |
| `generation_log.json` | Tool version and SHA-256 per file (tool qualification evidence) |

The generated code follows the AUTOSAR C++14 guidelines that apply to
generated code and builds with `-Werror -fno-exceptions`. See
[docs/QUALIFICATION.md](docs/QUALIFICATION.md) for what that does and doesn't
let you claim.

## Repository layout

```
bundles/com.araconfig.core   model, ARXML reader/writer, validation, generators (OSGi bundle)
bundles/com.araconfig.cli    headless CLI (OSGi bundle)
tests/com.araconfig.core.tests  JUnit tests (OSGi test bundle)
runtime/include/ara          ara::core / ara::com API with in-process loopback binding (C++14)
releng/                      Tycho target platform and feature
docs/                        validation rules, qualification notes
examples/radar_fusion        sample ARXML and validation report
```

## Releases

Download `araconfig-<version>.jar` (needs Java 17+), the C++ runtime headers and the example from the
[Releases](../../releases) page. To cut a release, bump `Version.VERSION` and add a `CHANGELOG.md` entry. Then either run the `release` workflow from the Actions tab or push a tag `v<version>`. The workflow runs `test.sh`, builds the artefacts with `package.sh` and publishes the GitHub release with `SHA256SUMS.txt`.

## Build systems

- `./build.sh` / `./test.sh`: offline build with a plain JDK. Used in CI and where Maven Central is unreachable.
- `mvn verify`: Eclipse Tycho build of the OSGi bundles, feature and p2 repository. Needs Maven Central and `download.eclipse.org`.

## Status

0.1.0 contains the headless tool chain: model, ARXML, 77 validation rules,
generators and CLI, covered by 33 Java tests and 24 generated C++ tests.

Next:

1. Eclipse RCP workbench: project explorer, form editors per element, validation view with quick fixes, generate action
2. EMF-based model
3. Native ARXML for platform modules
4. Diagnostics (ara::diag)
5. E2E profile implementation in the runtime

See [docs/QUALIFICATION.md](docs/QUALIFICATION.md) for known limitations.
