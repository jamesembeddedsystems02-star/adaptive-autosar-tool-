package com.araconfig.core.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Adaptive AUTOSAR design and deployment model.
 *
 * <p>The model mirrors the subset of the AUTOSAR R22-11 meta-model that an
 * Adaptive ECU project needs: application design (data types, service
 * interfaces, adaptive SW components, executables), machine and execution
 * design (machines, function groups, processes), SOME/IP deployment (service
 * interface deployments and service instances) and platform modules
 * (Log and Trace, Persistency, Platform Health Management, Crypto, IAM).
 *
 * <p>References are kept as short-names and resolved through {@link Project}.
 * Properties that the AUTOSAR schema has no element for (ASIL, trust
 * boundary, ...) are carried in ARXML as special data groups (SDG) under
 * {@code ADMIN-DATA}, which AUTOSAR tools must preserve.
 */
public final class Model {

    private Model() {
    }

    /** Common base: every element has a short-name and a description. */
    public abstract static class Element {
        public String name;
        public String desc = "";

        protected Element(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    // ------------------------------------------------------------------ enums
    public enum Asil {
        QM, A, B, C, D;

        public boolean atLeast(Asil other) {
            return ordinal() >= other.ordinal();
        }
    }

    public enum TypeCategory { ALIAS, STRUCT, VECTOR, ARRAY, ENUM }

    public enum Direction { IN, OUT, INOUT }

    public enum PortKind { PROVIDED, REQUIRED }

    public enum Transport { UDP, TCP }

    public enum SchedPolicy { SCHED_OTHER, SCHED_FIFO, SCHED_RR }

    public enum E2EProfile { NONE, PROFILE_04, PROFILE_07, PROFILE_22 }

    public enum SecureChannel { NONE, TLS, DTLS, SECOC, IPSEC }

    public enum LogLevel { OFF, FATAL, ERROR, WARN, INFO, DEBUG, VERBOSE }

    public enum LogSink { CONSOLE, FILE, REMOTE }

    public enum StorageKind { KEY_VALUE, FILE }

    public enum Redundancy { NONE, CRC, M_OUT_OF_N }

    public enum SupervisionKind { ALIVE, DEADLINE, LOGICAL }

    public enum RecoveryAction { NONE, RESTART_PROCESS, SWITCH_FG_STATE, WATCHDOG_RESET }

    public enum GrantKind { COM_OFFER, COM_FIND, CRYPTO_KEY, PERSISTENCY }

    // ------------------------------------------------------------------ application design
    public static final class StructMember extends Element {
        public String typeRef;

        public StructMember(String name, String typeRef) {
            super(name);
            this.typeRef = typeRef;
        }
    }

    public static final class Enumerator extends Element {
        public long value;

        public Enumerator(String name, long value) {
            super(name);
            this.value = value;
        }
    }

    public static final class DataType extends Element {
        public String namespace = "";
        public TypeCategory category = TypeCategory.ALIAS;
        /** Aliased type, element type of vector/array, or enum underlying type. */
        public String baseRef = "uint32";
        public int arraySize;
        public final List<StructMember> members = new ArrayList<>();
        public final List<Enumerator> enumerators = new ArrayList<>();

        public DataType(String name) {
            super(name);
        }
    }

    public static final class Argument extends Element {
        public String typeRef;
        public Direction direction = Direction.IN;

        public Argument(String name, String typeRef, Direction direction) {
            super(name);
            this.typeRef = typeRef;
            this.direction = direction;
        }
    }

    public static final class Event extends Element {
        public String typeRef;

        public Event(String name, String typeRef) {
            super(name);
            this.typeRef = typeRef;
        }
    }

    public static final class Method extends Element {
        public final List<Argument> arguments = new ArrayList<>();
        public boolean fireAndForget;

        public Method(String name) {
            super(name);
        }
    }

    public static final class Field extends Element {
        public String typeRef;
        public boolean hasGetter = true;
        public boolean hasSetter;
        public boolean hasNotifier = true;

        public Field(String name, String typeRef) {
            super(name);
            this.typeRef = typeRef;
        }
    }

    public static final class ServiceInterface extends Element {
        public String namespace = "";
        public int majorVersion = 1;
        public int minorVersion;
        public Asil asil = Asil.QM;
        public final List<Event> events = new ArrayList<>();
        public final List<Method> methods = new ArrayList<>();
        public final List<Field> fields = new ArrayList<>();

        public ServiceInterface(String name) {
            super(name);
        }
    }

    public static final class Port extends Element {
        public PortKind kind;
        public String interfaceRef;

        public Port(String name, PortKind kind, String interfaceRef) {
            super(name);
            this.kind = kind;
            this.interfaceRef = interfaceRef;
        }
    }

    public static final class SwComponent extends Element {
        public Asil asil = Asil.QM;
        public final List<Port> ports = new ArrayList<>();

        public SwComponent(String name) {
            super(name);
        }
    }

    /** An executable instantiates exactly one root adaptive SW component. */
    public static final class Executable extends Element {
        public String version = "1.0.0";
        public String rootComponentRef = "";

        public Executable(String name) {
            super(name);
        }
    }

    // ------------------------------------------------------------------ machine & execution
    public static final class NetworkEndpoint extends Element {
        public String ipAddress = "192.168.10.10";
        public String netmask = "255.255.255.0";
        public int vlanId;
        public String sdMulticastAddress = "224.224.224.245";
        public int sdPort = 30490;

        public NetworkEndpoint(String name) {
            super(name);
        }
    }

    public static final class FunctionGroup extends Element {
        public final List<String> states = new ArrayList<>();
        public String initialState = "Off";

        public FunctionGroup(String name) {
            super(name);
        }
    }

    public static final class Machine extends Element {
        public int cpuCores = 4;
        /** Secure boot / trusted execution chain available on the hardware. */
        public boolean trustedPlatform;
        public final List<NetworkEndpoint> endpoints = new ArrayList<>();
        public final List<FunctionGroup> functionGroups = new ArrayList<>();

        public Machine(String name) {
            super(name);
        }
    }

    public static final class StateDependency {
        public String functionGroup;
        public final List<String> states = new ArrayList<>();

        public StateDependency(String functionGroup, String... states) {
            this.functionGroup = functionGroup;
            this.states.addAll(List.of(states));
        }
    }

    public static final class Process extends Element {
        public String executableRef = "";
        public String machineRef = "";
        public final List<StateDependency> stateDependencies = new ArrayList<>();
        public final List<String> dependsOn = new ArrayList<>();
        public SchedPolicy schedulingPolicy = SchedPolicy.SCHED_OTHER;
        public int priority;
        public final List<Integer> coreAffinity = new ArrayList<>();
        public final List<String> arguments = new ArrayList<>();
        public final List<String> environment = new ArrayList<>();
        public int uid = 1000;
        public int gid = 1000;
        public int memoryLimitKb;
        public int startupTimeoutMs = 2000;
        public int terminationTimeoutMs = 1000;
        public boolean reportsExecutionState = true;

        public Process(String name) {
            super(name);
        }
    }

    // ------------------------------------------------------------------ SOME/IP deployment
    public static final class EventDeployment {
        public String event;
        public int eventId;
        public Transport transport = Transport.UDP;

        public EventDeployment(String event, int eventId, Transport transport) {
            this.event = event;
            this.eventId = eventId;
            this.transport = transport;
        }
    }

    public static final class MethodDeployment {
        public String method;
        public int methodId;
        public Transport transport = Transport.TCP;

        public MethodDeployment(String method, int methodId, Transport transport) {
            this.method = method;
            this.methodId = methodId;
            this.transport = transport;
        }
    }

    public static final class FieldDeployment {
        public String field;
        public int getterId;
        public int setterId;
        public int notifierId;
        public Transport transport = Transport.TCP;

        public FieldDeployment(String field, int getterId, int setterId, int notifierId) {
            this.field = field;
            this.getterId = getterId;
            this.setterId = setterId;
            this.notifierId = notifierId;
        }
    }

    public static final class EventGroup extends Element {
        public int groupId;
        /** Event names and field names (notifiers). */
        public final List<String> events = new ArrayList<>();

        public EventGroup(String name, int groupId) {
            super(name);
            this.groupId = groupId;
        }
    }

    public static final class SomeipDeployment extends Element {
        public String interfaceRef = "";
        public int serviceId;
        public final List<EventDeployment> events = new ArrayList<>();
        public final List<MethodDeployment> methods = new ArrayList<>();
        public final List<FieldDeployment> fields = new ArrayList<>();
        public final List<EventGroup> eventGroups = new ArrayList<>();

        public SomeipDeployment(String name) {
            super(name);
        }
    }

    public static final class ServiceInstance extends Element {
        public PortKind kind = PortKind.PROVIDED;
        public String deploymentRef = "";
        public int instanceId = 1;
        public String processRef = "";
        /** {@code Component.Port} this instance is mapped to. */
        public String portRef = "";
        public String endpointRef = "";
        public int udpPort;
        public int tcpPort;
        public int sdTtlS = 3;
        public int sdCyclicOfferMs = 1000;
        public int sdInitialDelayMinMs = 10;
        public int sdInitialDelayMaxMs = 100;
        public E2EProfile e2eProfile = E2EProfile.NONE;
        public SecureChannel secureChannel = SecureChannel.NONE;
        /** Peer sits outside the ECU trust zone (TARA result, ISO/SAE 21434). */
        public boolean crossesTrustBoundary;

        public ServiceInstance(String name) {
            super(name);
        }
    }

    // ------------------------------------------------------------------ platform modules
    public static final class LogConfig extends Element {
        public String processRef = "";
        public String appId = "APP1";
        public LogLevel defaultLevel = LogLevel.WARN;
        public final List<LogSink> sinks = new ArrayList<>(List.of(LogSink.CONSOLE));
        public String filePath = "";

        public LogConfig(String name) {
            super(name);
        }
    }

    public static final class PersistencyStorage extends Element {
        public String processRef = "";
        public StorageKind kind = StorageKind.KEY_VALUE;
        public String uri = "/var/ara/per";
        public int maxSizeKb = 64;
        public Redundancy redundancy = Redundancy.NONE;
        public boolean encrypted;
        public boolean holdsSafetyData;
        public boolean holdsConfidentialData;

        public PersistencyStorage(String name) {
            super(name);
        }
    }

    public static final class PhmSupervision extends Element {
        public String processRef = "";
        public SupervisionKind kind = SupervisionKind.ALIVE;
        public int referenceCycleMs = 100;
        public int expectedIndications = 1;
        public int minMargin;
        public int maxMargin;
        public int deadlineMinMs;
        public int deadlineMaxMs;
        public int failedCyclesTolerance;
        public RecoveryAction recoveryAction = RecoveryAction.RESTART_PROCESS;
        public String recoveryFunctionGroup = "";
        public String recoveryState = "";

        public PhmSupervision(String name) {
            super(name);
        }
    }

    public static final class CryptoKeySlot extends Element {
        public String processRef = "";
        /** AES-GCM, AES-CMAC, HMAC-SHA256, ECDSA-P256, RSA, ... */
        public String algorithm = "AES-GCM";
        public int keyLengthBits = 256;
        public boolean exportable;
        public boolean hardwareBacked = true;

        public CryptoKeySlot(String name) {
            super(name);
        }
    }

    /**
     * An ARXML package element AraConfig does not model (for example a
     * PERSISTENCY-KEY-VALUE-DATABASE written by another tool). It is kept
     * verbatim and written back under its original package path, so a round
     * trip does not lose it. It is not editable or validated by AraConfig.
     */
    public static final class ForeignElement extends Element {
        /** XML tag, e.g. PERSISTENCY-KEY-VALUE-DATABASE. */
        public final String tag;
        /** Absolute path of the owning package, e.g. /Vendor/Persistency. */
        public final String packagePath;
        /** The element as XML (whitespace-only text removed). */
        public final String xml;

        public ForeignElement(String name, String tag, String packagePath, String xml) {
            super(name);
            this.tag = tag;
            this.packagePath = packagePath;
            this.xml = xml;
        }
    }

    public static final class IamGrant extends Element {
        public String processRef = "";
        public GrantKind kind = GrantKind.COM_FIND;
        /** Service instance, key slot or storage name. */
        public String targetRef = "";

        public IamGrant(String name) {
            super(name);
        }
    }
}
