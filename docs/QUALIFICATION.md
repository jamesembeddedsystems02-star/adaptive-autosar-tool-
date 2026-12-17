# Using AraConfig in an ISO 26262 / ISO/SAE 21434 project

AraConfig generates code and configuration that go into the product, so you
have to classify and qualify it under ISO 26262-8 clause 11 before you rely
on its output. This page lists what the tool already provides as evidence
and what your project still has to produce.

## What the tool provides

| Evidence | Where |
|---|---|
| Deterministic output: the same model always gives byte-identical files | `GeneratorTest.outputIsDeterministic` |
| A SHA-256 per generated file, plus tool version and model release | `generation_log.json` in every output directory |
| Generation is refused while validation has errors | `Generators.generate`, `GeneratorTest.refusesInvalidModel` |
| Lossless ARXML round trip | `ArxmlTest.roundTripIsLossless` |
| A unit test suite generated for every service interface (offer/find, every event, method and field, error paths) | `test/<Interface>_test.cpp` |
| Generated code compiles with `-Wall -Wextra -Wpedantic -Wconversion -Wsign-conversion -Wshadow -Werror -fno-exceptions` | `test.sh` |
| clang-tidy (bugprone, cert, cppcoreguidelines, hicpp, misc, performance) is clean on generated headers; one documented deviation in the application template | see below |
| Untrusted ARXML is parsed with DTDs and external entities disabled | `ArxmlTest.rejectsExternalEntities` |
| ARXML element types that aren't supported are reported, not silently dropped | `ArxmlTest.unsupportedElementsAreReportedNotSilentlyDropped` |
| The runtime and the generated tests run clean under AddressSanitizer, UBSan and ThreadSanitizer | release checklist |
| A per-run generation report (generators, arguments, scope, files) | `generation_report.html` |
| Atomic save, transactional generation with rollback, stale-file detection | `RobustnessTest` |
| Bounded, cancellable import; malformed input is rejected with a controlled error | `RobustnessTest` |
| References resolved by qualified path; ambiguity and wrong DEST rejected | `RobustnessTest` |
| CLI errors are controlled (invalid paths, output/input collisions) | `CliTest` |
| Java tests also run on Windows | CI job `windows` |
| XSD validation mechanism: file/line findings, cardinality errors, unsupported and mismatched releases, missing schemas | `SchemaTest`, with a synthetic schema in the AUTOSAR namespace |
| Release migration refuses lossy exports and schema-invalid output | `SchemaTest`, `Migration` |
| Elements that aren't modelled are preserved byte-identically; their references follow moved elements | `PreserveTest` |
| SOME/IP payload and header encoding is byte-exact to the PRS_SOMEIP rules; deserialization is bounds-checked | `runtime/test/someip_wire_test.cpp`; generated `SomeipSerialization_test.cpp`; ASan/UBSan fuzzing |
| The runtime declares itself loopback-only (no network, SD, E2E or secure channel); generated tests assert it | `BindingIsInProcessLoopbackOnly` |
| GUI smoke test in a running Eclipse workbench: open, edit, save, reopen, validate via F8, apply fixes | `UiSmokeTest` (CI job `tycho`, xvfb) |
| The packaged desktop application starts and can open, edit, save, reopen and validate a project | `SmokeStartup` run by CI on the Linux product |

## What your project still has to do

1. **Tool classification (TI/TD → TCL).** A generator without independent
   verification of its output is usually TI2. TD depends on your
   verification: the generated unit tests, integration tests and a
   qualified MISRA checker raise detection.
2. **Qualification method** for the TCL you reach. For TCL2/TCL3 that
   usually means "validation of the software tool" (clause 11.4.9). Extend
   the test suites in `tests/` with your own use cases, and keep the
   results under configuration management.
3. **MISRA C++:2023 / AUTOSAR C++14 compliance.** The generator follows the
   rules that apply to generated code: fixed-width types, no exceptions, no
   macros other than include guards, `final` classes, explicit
   constructors, deleted copy operations, braces on every block. A
   compliance claim still needs a qualified checker (Helix QAC, Parasoft,
   Polyspace, ...) and your deviation records. Public members for events,
   fields and methods are required by the ara::com API and need a
   project-level deviation.
4. **ARXML schema validation** against the AUTOSAR XSD for your release
   (`AUTOSAR_00051.xsd` for R22-11). AraConfig validates against your own
   licensed schemas with `validate --schema-dir DIR` or
   `ARACONFIG_SCHEMA_DIR`. The schemas are distributed by AUTOSAR and are not
   bundled here. Run it once on your exported files and keep the result as
   evidence.
5. **Target binding.** The bundled `runtime/` is an in-process loopback
   implementation of the ara::com API for host unit tests and simulation.
   On the ECU, build the same application code against your platform's
   ara::com (for example MICROSAR Adaptive) with its SOME/IP and E2E
   implementation.

## Known limitations of 0.4.0

- The desktop application is smoke-tested on Linux only. The Windows build is
  produced but not launched in CI.
- The desktop application doesn't bundle a Java runtime; Java 17+ must be
  installed.
- Log and Trace, Persistency, PHM, Crypto and IAM settings that AraConfig
  edits are stored as AUTOSAR SDGs on the `PlatformModules` package rather
  than as native AUTOSAR elements (#4). Native platform-module elements read
  from other tools are preserved unchanged, but AraConfig can't edit them.
- The AraConfig test suite validates with a synthetic schema. The output
  hasn't yet been validated against the official AUTOSAR XSDs, because those
  are licensed; run `validate --schema-dir` with your copies.
- Only the in-process loopback binding exists (#6). There is no SOME/IP
  binding; the generated `vsomeip/*.json` is configuration for your
  platform's binding.
- Diagnostics (ara::diag) and Update and Configuration Management are not
  modelled yet.
- E2E profiles are configuration only. The loopback runtime doesn't serialize
  data, so it doesn't compute or check E2E protection.
- Enumerations are exported as `TYPE_REFERENCE` data types, with their
  enumerators stored in an SDG.
- The ARXML layout hasn't yet been checked against the AUTOSAR XSD or by an
  import into DaVinci (#3; needs the licensed schemas).
- Symbolic-link checks are check-then-write. A concurrent process swapping a
  directory for a link between the check and the write isn't prevented.
