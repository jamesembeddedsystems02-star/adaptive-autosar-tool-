# AraConfig — Adaptive AUTOSAR ARXML Configuration Toolchain

AraConfig designs, configures, validates and generates Adaptive AUTOSAR ECU
software. It follows the same workflow and architecture as Vector's DaVinci
Developer Adaptive and DaVinci Configurator Adaptive: Java on Eclipse/OSGi,
an AUTOSAR model stored as ARXML, rule-based validation with solving actions,
and a headless CLI for CI.

```
 Author / import ARXML  ──►  Validate (+ solving actions)  ──►  Generate
   model + editors             consistency, ISO 26262,           C++ ara::com API, unit tests,
   (Eclipse desktop app)       ISO/SAE 21434 rules               manifests, vsomeip, report
```

## Desktop application

Download `araconfig-desktop-<version>-linux.gtk.x86_64.tar.gz` or
`araconfig-desktop-<version>-win32.win32.x86_64.zip` from the Releases page
and unpack it. Then start `araconfig` (Linux) or `araconfig.exe` (Windows).
You need Java 17 or newer installed.

It opens in the AraConfig perspective:

- **Open a project:** use AraConfig > New Sample Project, or File > Open File... on any `.arxml`.
- **Edit:** select an element in the model tree to edit it in the form. Reference fields offer the valid targets. Right-click a category or list to add elements, or an element to delete it.
- **Validate (F8):** findings appear in the AraConfig Validation view. Double-click a finding with a solving action to apply it.
- **Generate (Shift+F8):** choose generators, model scopes and the output directory.
- **Save (Ctrl+S):** writes ARXML atomically and re-validates.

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

ARXML elements AraConfig doesn't model are kept verbatim and written back on
export, so a DaVinci project survives a round trip. References inside them to
moved elements are updated.

**Schema validation:** with your licensed AUTOSAR schemas in a folder, run
`validate -p PROJECT --schema-dir DIR` (or set `ARACONFIG_SCHEMA_DIR`) to
check every file against the official XSD of its release, with file:line
findings. `export --release R23-11 --schema-dir DIR` migrates a project; it
refuses to write output that would lose data or fail the schema check.
AraConfig doesn't ship AUTOSAR schemas.

DaVinci's own project files and DML are proprietary and not published, so
AraConfig doesn't read or write them.

## Quick start

```bash
./build.sh                                    # JDK 17+, no other dependencies
java -jar build/araconfig.jar new --sample radar-fusion project/radar.arxml
java -jar build/araconfig.jar validate -p project --report report.html
java -jar build/araconfig.jar generate -p project -o gen
cmake -S gen -B gen/build -DARACONFIG_RUNTIME_DIR=$PWD/runtime && cmake --build gen/build
(cd gen/build && ctest)
```

Full verification (Java tests, then generate the sample, build it with
`-Werror` and run the generated tests):

```bash
JUNIT_CP=junit-4.13.2.jar:hamcrest-core-1.3.jar GTEST_DIR=/path/to/googletest ./test.sh
```

## CLI

The CLI follows DaVinci's `DvCliAdaptive`. A project (`-p`) is one or more
ARXML files or folders; every `*.arxml` below a folder is merged. Commands can
be abbreviated (`val`, `l-s`, `list-M-F`).

| Command | Purpose |
|---|---|
| `new --sample radar-fusion OUT.arxml` | Create the example project |
| `info -p PROJECT` | Element counts |
| `list-model-files -p PROJECT` | ARXML files that make up the project |
| `list-scopes -p PROJECT` | Model scopes: `All`, `Machine:`, `Executable:`, `Process:` |
| `list-generators` | Generators and their arguments |
| `validate -p PROJECT [--report r.html] [--fix -o OUT.arxml]` | Run all rules on the whole project; optionally apply the solving actions |
| `generate -p PROJECT -o DIR [-m G1,G2] [-x G] [--scope S] [--generator-arg G:key=value]` | Validate, then run the selected generators for the selected scope (refused while errors exist) |
| `export -p PROJECT -o OUT.arxml [--release R23-11]` | Merge into one file and/or retarget the AUTOSAR release |

Example, matching Vector's CI script:

```bash
araconfig generate -p project --output src-gen -m cpp-api,com-config,vsomeip \
  --scope Machine:AdasEcu --generator-arg vsomeip:log-level=debug
```

Import warnings go to stderr, including ARXML element types AraConfig doesn't
support. Those elements are not imported, so they'll be missing from exported
ARXML.

Exit codes: `0` ok, `1` validation errors, `2` usage, `3` I/O or ARXML error.

## What is configured

| Area | Elements |
|---|---|
| Application design | C++ data types (alias, struct, vector, array, enum), service interfaces (events, methods, fields, ASIL), adaptive SW components and ports, executables |
| Machine and execution | Machines, network endpoints, function groups and states, processes (state dependencies, execution dependencies, scheduling, core affinity, uid/gid, memory budget, timeouts) |
| Communication | SOME/IP service interface deployments (service/event/method/field ids, transport, event groups), provided and required service instances (instance ids, ports, SD timing, E2E profile, secure channel, trust boundary) |
| Platform modules | Log and Trace (DLT), Persistency, Platform Health Management, Crypto key slots, Identity and Access Management |

## What is generated

| Generator | Output |
|---|---|
| `cpp-api` | `include/<ns>/<Type>.h` data types with SOME/IP `Serialize`/`Deserialize` (PRS_SOMEIP wire format); `include/<ns>/<Iface>_common.h`, `_proxy.h`, `_skeleton.h` (ara::com: FindService, StartFindService, OfferService, events, methods incl. kPoll, fields); instance-specifier mappings |
| `cpp-tests` | `test/<Iface>_test.cpp`: GoogleTest for every event, method and field, error paths, find/offer, poll mode, version check. `test/SomeipSerialization_test.cpp`: SOME/IP round trip and malformed-input tests for every data type |
| `app-templates` | `src/<Process>/main.cpp`, written once and kept on regeneration (`app-templates:overwrite=true` to replace) |
| `cmake` | `CMakeLists.txt` |
| `exec-manifest` | `manifests/<machine>/<process>/execution_manifest.json` |
| `com-config` | `com_design.json` (generation time: interfaces, ids, versions) and `com_runtime.json` (deployed: instances, endpoints, ports, SD, E2E, secure channel) |
| `platform-manifest` | `platform_manifest.json`: Log and Trace, Persistency, PHM, Crypto, IAM |
| `machine-manifest` | `manifests/<machine>/machine_manifest.json` |
| `vsomeip` | `vsomeip/<machine>.json` (vsomeip 3) |

Every run also writes `generation_log.json` (tool version, scope, generators,
SHA-256 per file) and `generation_report.html`. Generation is one transaction:
if anything fails, the output directory is restored. Files that are no longer
generated are reported as stale; `--remove-stale` deletes them if they're
unmodified. Writes through symbolic links are refused.

The JSON schemas are AraConfig's own. They aren't MICROSAR's Forge/runtime
formats.

The generated code follows the AUTOSAR C++14 guidelines that apply to
generated code and builds with `-Werror -fno-exceptions`. See
[docs/QUALIFICATION.md](docs/QUALIFICATION.md) for what that does and doesn't
let you claim.

## Repository layout

```
bundles/com.araconfig.core   model, ARXML reader/writer, validation, generators (OSGi bundle)
bundles/com.araconfig.cli    headless CLI (OSGi bundle)
bundles/com.araconfig.ui     Eclipse workbench UI: model editor, validation view, commands, perspective
tests/com.araconfig.core.tests  JUnit tests (OSGi test bundle)
tests/com.araconfig.ui.tests    GUI smoke tests in a running workbench
releng/com.araconfig.product desktop application (Linux, Windows)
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
- `mvn verify`: Eclipse Tycho build of the OSGi bundles, the desktop application (Linux, Windows), the GUI tests and the p2 repository. Needs Maven 3.9.x (Tycho 4 doesn't run on Maven 3.10), Maven Central and `download.eclipse.org`. Run it under `xvfb-run` on a headless Linux machine.

## Status

0.4.0 adds XSD validation with your own schemas, verified release migration and preservation of elements that aren't modelled. Earlier releases added the Eclipse desktop application (model editor, validation view with quick fixes, F8/Shift+F8, generate dialog) to the headless tool chain (model, ARXML, 77 validation rules, 9 generators, CLI). It is covered by 67 Java tests and 36 generated C++ tests, which also run clean under AddressSanitizer, UBSan and ThreadSanitizer.

Next:

1. EMF-based model
2. Native ARXML for platform modules
3. Diagnostics (ara::diag)
4. E2E profile implementation in the runtime

See [docs/QUALIFICATION.md](docs/QUALIFICATION.md) for known limitations.

## Related projects

- [Adaptive AUTOSAR over Ethernet: SOME/IP Radar Demo (C++17)](https://github.com/jamesembeddedsystems02-star/adaptive-autosar-)
- [Automotive SPICE (ASPICE) Project Documentation Templates](https://github.com/jamesembeddedsystems02-star/aspice-project-documents-)
