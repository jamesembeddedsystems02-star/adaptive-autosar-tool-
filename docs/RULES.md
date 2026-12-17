# Validation rules

`araconfig validate` runs every rule below. An **error** blocks generation; a
**warning** is reported but does not. A rule marked *fix* has a solving
action: you can apply it in the tool or with `validate --fix`.

## Model consistency (CON)

| Rule | Severity | Checks |
|---|---|---|
| CON-001 | error | Short-names are unique per category, member, port and interface element, and don't clash with built-in types |
| CON-002 | error | Data type references resolve |
| CON-003 | error | Port interface references resolve |
| CON-004 | error | Executable root component resolves |
| CON-005 | error | Process executable and machine resolve |
| CON-006 | error | Deployment service interface resolves |
| CON-008 | error | Service instance deployment, process and port resolve |
| CON-009 | error | Platform module process references resolve |
| CON-012 | warning | Required service has a provider in the project, or an external ECU is expected |
| CON-013 | error | Names and namespaces are valid C++ identifiers and not keywords |
| CON-020..024 | error | Structs and enums are not empty, enum base types are fixed-width integers, enum values are unique, array size > 0, no recursive value types |
| CON-030 | warning | Service interface has at least one element |
| CON-031 | error | Field has a getter, setter or notifier |
| CON-032 | error | Fire-and-forget methods have only IN arguments |
| CON-040 | warning | Component has ports |
| CON-050..053 | error/warning | IPv4 and SD multicast addresses, VLAN range, initial state is a state, function group has an `Off` state |
| CON-060..066 | error | Process has a state dependency, states exist, dependencies resolve, scheduling policy and priority match, core affinity is within the machine's cores, env vars are `KEY=VALUE`, no startup dependency cycle |
| CON-070..077 | error | SOME/IP service id range and uniqueness; every event, method and field is deployed (*fix*); no deployments of unknown elements; event ids 0x8000..0xFFFE, method ids 0x0001..0x7FFF; ids unique; event groups reference known events; every event is in a group |
| CON-080..090 | error/warning | Instance kind matches port kind; port interface matches deployment interface; port belongs to the process's root component; one instance per port; instance id range; endpoint exists on the machine; no duplicate offers; UDP/TCP ports set when used; SD TTL > cyclic offer delay (warning); SD delay min <= max; port range |
| CON-100..102 | error | DLT app id is 1..4 characters and unique; FILE sink has a path |
| CON-110 | error | Storage size > 0 |
| CON-120..122 | error | Alive and deadline supervision parameters are consistent; the recovery function group/state exists |
| CON-130 | error | IAM grant target exists |

## ISO 26262 functional safety (FS)

A process's ASIL is the ASIL of its executable's root component. A
communication path's ASIL is the higher of the interface ASIL and the
process ASIL.

| Rule | Severity | Checks |
|---|---|---|
| FS-001 | error, *fix* | Every ASIL process has a Platform Health Management supervision (error detection, ISO 26262-6 7.4.12) |
| FS-002 | warning | ASIL process doesn't use SCHED_OTHER (freedom from interference in time) |
| FS-003 | warning | ASIL process has a memory limit (freedom from interference in memory) |
| FS-004 | error, *fix* | ASIL process reports its execution state |
| FS-005 | warning | ASIL C/D process is pinned to cores |
| FS-010 | error, *fix* | ASIL B+ communication is E2E protected |
| FS-011 | error | An ASIL consumer doesn't depend on a lower-ASIL provider without decomposition |
| FS-020 | error, *fix* | Safety data in ASIL B+ storage has redundancy |
| FS-021 | error | Supervision of an ASIL process has a recovery action |

## ISO/SAE 21434 cybersecurity (CS)

| Rule | Severity | Checks |
|---|---|---|
| CS-001 | error, *fix* | Communication across a trust boundary (from the TARA) uses TLS/DTLS/SecOC/IPsec |
| CS-002 | error, *fix* | Each offered or used instance has an IAM grant (least privilege) |
| CS-003 | error | No process runs as uid/gid 0 |
| CS-010 | error, *fix* | Keys are not exportable |
| CS-011 | warning | Keys are HSM/TEE backed |
| CS-012 | error | Minimum key length: RSA 3072, EC 256, symmetric 128 |
| CS-013 | error | No deprecated algorithms (MD5, SHA-1, DES, ECB) |
| CS-014 | error, *fix* | The owning process has a CRYPTO_KEY grant |
| CS-020 | error, *fix* | Confidential storage is encrypted |
| CS-030 | warning | No DEBUG/VERBOSE logging to a remote sink |
| CS-040 | warning | When external interfaces exist, the machine declares secure boot / a trusted platform |

These rules check the design against the safety and security requirements
recorded in the model. They don't replace the hazard analysis (HARA), the
TARA, or the safety and security cases.
