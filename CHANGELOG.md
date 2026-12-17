# Changelog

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
