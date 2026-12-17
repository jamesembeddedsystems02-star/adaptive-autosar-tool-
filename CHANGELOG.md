# Changelog

## Unreleased

### Added
- **SOME/IP wire format (#6, step 1 of 3)** in `runtime/include/ara/com/someip/serializer.h`, following PRS_SOMEIP:
  - big-endian integers
  - `bool` as one byte; values other than 0/1 are malformed
  - IEEE 754 floats
  - strings with a 32-bit length field, UTF-8 BOM and terminating NUL
  - dynamic arrays with a 32-bit byte-length field; fixed arrays and structs without a length field; enums as their underlying type
  - the 16-byte message header, with decoding checks for length, protocol version and message type
- Deserialization is bounds-checked and returns `false` on malformed input.
- **Generated serializers:** every generated struct and enum has `Serialize`/`Deserialize` overloads. Unknown enum values are rejected as malformed.
- **Tests:**
  - generated `test/SomeipSerialization_test.cpp`: a round trip for every data type, every truncation of the encoding rejected, trailing bytes rejected, unknown enum values rejected
  - new runtime unit tests (`runtime/test`) with byte-exact expectations, run by `test.sh`

Steps 2 and 3, the network transport with SOME/IP-SD and the two-process integration test, follow. The runtime still reports the `loopback` binding.

### Verified
- 68 Java tests.
- The generated sample builds with `-Werror` and passes its 44 tests. The 7 runtime tests pass.
- ASan/UBSan are clean, including a 300,000-input random fuzz of the deserializers and the header decoder.
- clang-tidy reports no findings.

## 0.4.0 - 2026-12-18

### Added
- **AUTOSAR XSD validation with your own schemas (#3).** `validate --schema-dir DIR`, or the environment variable `ARACONFIG_SCHEMA_DIR`, checks every project file against the official schema of the release it declares (`AUTOSAR_00049.xsd` … `AUTOSAR_00053.xsd`). Findings are printed as `file:line:column: error: message`, and cardinality and structure errors are reported as the schema defines them. AraConfig does not ship the schemas.
- **Release handling:**
  - the reader takes the project's release from `xsi:schemaLocation`
  - unknown schemas are rejected
  - merging files of different releases gives a warning
  - a document checked against a release other than the one it declares is rejected
- **Migration with a loss check:** `export --release Rxx-11` re-reads the result and refuses to write if anything would change. With a schema directory, it also refuses output that isn't valid against the target release's schema. The export file can't overwrite a project input.
- In the desktop application, F8 adds XSD findings (rule `XSD`, with file:line) to the Validation view when `ARACONFIG_SCHEMA_DIR` is set.
- **Preserved elements (#4).** ARXML package elements AraConfig doesn't model are now kept verbatim and written back on export under their original package path. Examples: a `PERSISTENCY-KEY-VALUE-DATABASE` from DaVinci, or vendor elements. References inside them to elements AraConfig imported are rewritten when AraConfig's package layout moves those elements, so they keep resolving. Round trips stay byte-identical. The desktop app shows them as "Preserved elements (read-only)", and `info` counts them.
- **Binding capabilities (#6).**
  - The runtime reports what its binding can do through `ara::com::runtime::ActiveBinding()`: name `loopback`, plus network, service discovery, serialization, E2E and secure channel, all `false`.
  - The generated CMake has `ARACONFIG_BINDING`, and anything other than `loopback` stops the configure step with an explanation.
  - A generated application warns at startup when its peers run on other machines, or when E2E or secure channels are configured but not applied.
  - Each generated test suite asserts the loopback capabilities. `generation_log.json` records the binding.

### Fixed
- **Merging AraConfig files:** merging two AraConfig-written files failed as "ambiguous" because each carries its own built-in standard types (`/A/StdTypes/int64` and `/B/StdTypes/int64`). Built-in types no longer count as conflicts.

### Verified
- 67 Java tests.
- The generated sample builds with `-Werror -fno-exceptions`, and its 36 generated tests pass.
- clang-tidy reports no findings on the generated code and runtime.

## 0.3.0 - 2026-12-17

### Added
- **Eclipse desktop application** (Linux x86_64, Windows x86_64), in the same style as DaVinci Developer Adaptive:
  - **Model editor:** the model tree (categories, elements and their nested lists) beside a property form. Ids are shown in hex, enums as combos, and references (`...Ref`) get pickers listing valid targets. Elements can be added and deleted from the context menu. Save is atomic and re-runs validation.
  - **AraConfig Validation view:** findings grouped by standard. Double-click a finding to apply its solving action.
  - **Commands:** Validate (F8), Generate (Shift+F8), New Sample Project. They're in the AraConfig menu and on the toolbar.
  - **Generate dialog:** choose generators, model scopes and the output directory, set the vsomeip log level, and optionally remove stale files.
  - **AraConfig perspective** (project explorer, editors, validation view), which opens by default.
- **GUI tests (#1):**
  - a smoke test in a real Eclipse workbench under xvfb: open, edit, save, reopen, validate through the F8 command, apply fixes
  - a smoke test of the packaged Linux application, which CI launches to open, edit, save, reopen and validate the sample project
- The release workflow builds, smoke-tests and attaches the desktop applications to each release.

### Fixed
- **Eclipse/Tycho build:** Tycho 4 doesn't run on the Maven 3.10 that GitHub's runners now ship. It failed with `No implementation for MavenTargetLocationFactory was bound`. CI now pins Maven 3.9.9 and uses Tycho 4.0.13. The Tycho job is no longer experimental; it blocks merges.

### Notes
- The desktop application needs Java 17 or newer installed.
- The offline `build.sh` / `test-java.sh` scripts build the headless tool only. The desktop application is built with `mvn verify` (Maven 3.9.x).

## 0.2.0 - 2026-12-17

### Added
- **DvCliAdaptive-style CLI:**
  - `-p` takes a project as ARXML files or folders (all `*.arxml` below a folder)
  - new commands `list-model-files`, `list-scopes`, `list-generators`
  - abbreviated commands (`val`, `l-s`, `list-M-F`)
  - `--opt=value` syntax
- **Generator plug-ins:**
  - `cpp-api`, `cpp-tests`, `app-templates`, `cmake`
  - `exec-manifest`, `com-config`, `platform-manifest`, `machine-manifest`, `vsomeip`
  - select with `-m`/`-x`; pass arguments with `--generator-arg id:key=value` (unknown arguments are rejected)
- **Model scopes** `All`, `Machine:`, `Executable:`, `Process:` (`--scope`). Generation is limited to the selected processes and the interfaces they use; validation always covers the whole project.
- **`generation_report.html`** for every run: generators, arguments, scope, files per generator. `generation_log.json` now also records scopes, processes and generators.
- **Split communication config** per process: `com_design.json` (generation time: interfaces, ids, versions) and `com_runtime.json` (deployed: instances, endpoints, ports, SD, E2E, secure channel). It replaces `service_instance_manifest.json`.
- **ara::com:**
  - skeleton constructor from `InstanceSpecifier` (an unresolvable specifier terminates, as the spec requires)
  - `StartFindService` / `StopFindService`
  - `MethodCallProcessingMode::kPoll` with `ProcessNextMethodCall()`
  - major-version check in `FindService`
- 10 more generated unit tests per project (34 in the sample, previously 24).
- **Import warnings** are printed by the CLI, including a list of ARXML element types AraConfig does not support (previously these were dropped silently).
- `app-templates:overwrite=true` regenerates application templates.

### Stability and data integrity (review issues #2, #5, #7, #10–#15)
- **Atomic save (#11):** ARXML is serialised in memory, written to a temporary sibling, flushed and moved into place. A failed save leaves the original byte-identical. Applies to save, export, `--fix` and reports.
- **Transactional generation (#12):** all output is rendered and path-checked first, then staged and moved into place. Any failure rolls back files already moved and keeps the previous `generation_log.json`. A directory in the way of a generated file is reported instead of being replaced.
- **Stale files (#12):** files from an earlier run that are no longer generated are reported. `--remove-stale` deletes them, but only if they're unmodified.
- **No writes through symbolic links or junctions (#14):** any link inside the output directory is rejected.
- **Output collisions (#15):** `--report` can't overwrite a project input or the `--fix` output, including through symlinks and `..` aliases. `generate` refuses an output directory that contains the project.
- **Invalid paths (#10):** give a controlled error and exit code instead of an uncaught exception.
- **Import resource budgets (#13):** file size, number of files, nesting depth and element count, checked by a streaming pre-scan before the DOM is built. Imports can be cancelled. Malformed input gives a controlled error. A 7.5 MB / 3,000-interface project imports in about 1.3 s with about 62 MB of heap.
- **Qualified references (#2):**
  - references are resolved by full AUTOSAR path, across files
  - the same short-name in two packages for one element type is rejected as ambiguous
  - a reference whose DEST doesn't match its target is rejected
  - references to files that weren't imported are reported
- **Poll mode (#5):** calls queued with `kPoll` fail with `kServiceNotAvailable` when the service stops, instead of blocking the caller.
- **Windows (#7):** CI runs the Java tests and a CLI smoke test on Windows.

### Fixed
- **ARXML:**
  - `STARTUP-CONFIG` is now written inside `STARTUP-CONFIG-SET`
  - `NETWORK-ENDPOINT` is now written inside an `ETHERNET-CLUSTER` physical channel, linked to its machine via `MACHINE-DESIGN` / `ETHERNET-COMMUNICATION-CONNECTOR` (previously both were top-level package elements)
  - 0.1.0 files are still readable
- **Runtime:** a reference cycle between a service binding and its field setter handler leaked memory. Found with AddressSanitizer.

### Verified
- 57 Java tests.
- The generated sample builds with `-Werror -fno-exceptions`, and its 34 generated tests pass, also under AddressSanitizer/UBSan and ThreadSanitizer.
- clang-tidy reports no findings on the generated code and runtime.

## 0.1.0 - 2026-12-17

First release: the headless tool chain (core + CLI). The Eclipse workbench UI comes in a later release.

### Added
- Adaptive AUTOSAR model covering:
  - application design: data types, service interfaces, components and ports, executables
  - machine and execution: machines, function groups, processes
  - SOME/IP deployments and service instances
  - platform modules: Log and Trace, Persistency, PHM, Crypto, IAM
- ARXML import/export for R20-11 to R24-11 (default R22-11). Write/read/write round trips are byte-identical, foreign ARXML is read by short-name, and the parser is hardened against XXE.
- 77 validation rules for model consistency, ISO 26262 (FS) and ISO/SAE 21434 (CS), with solving actions (`validate --fix`) and an HTML report.
- Generators:
  - C++14 ara::com proxy/skeleton
  - GoogleTest unit tests per interface
  - application templates
  - JSON manifests
  - vsomeip 3 configuration
  - `generation_log.json` with a SHA-256 per file
- CLI commands `new`, `info`, `validate`, `generate`, `export`, with CI exit codes 0/1/2/3.
- C++14 `ara::core` / `ara::com` runtime with an in-process loopback binding for host tests.

### Verified
- 33 Java unit tests.
- The generated sample builds with `-Werror -fno-exceptions`, and its 24 generated GoogleTest tests pass.

### Known limitations
See `docs/QUALIFICATION.md`.
