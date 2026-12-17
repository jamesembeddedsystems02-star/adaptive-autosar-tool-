# Changelog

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
- 9 more generated unit tests per project (33 in the sample, previously 24).
- **Import warnings** are printed by the CLI, including a list of ARXML element types AraConfig does not support (previously these were dropped silently).
- `app-templates:overwrite=true` regenerates application templates.

### Fixed
- **ARXML:**
  - `STARTUP-CONFIG` is now written inside `STARTUP-CONFIG-SET`
  - `NETWORK-ENDPOINT` is now written inside an `ETHERNET-CLUSTER` physical channel, linked to its machine via `MACHINE-DESIGN` / `ETHERNET-COMMUNICATION-CONNECTOR` (previously both were top-level package elements)
  - 0.1.0 files are still readable
- **Runtime:** a reference cycle between a service binding and its field setter handler leaked memory. Found with AddressSanitizer.

### Verified
- 43 Java tests.
- The generated sample builds with `-Werror -fno-exceptions`, and its 33 generated tests pass, also under AddressSanitizer/UBSan and ThreadSanitizer.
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
