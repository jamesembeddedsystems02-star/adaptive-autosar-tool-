package com.araconfig.core.model;

import com.araconfig.core.model.Model.Argument;
import com.araconfig.core.model.Model.Asil;
import com.araconfig.core.model.Model.CryptoKeySlot;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.Direction;
import com.araconfig.core.model.Model.E2EProfile;
import com.araconfig.core.model.Model.Enumerator;
import com.araconfig.core.model.Model.Event;
import com.araconfig.core.model.Model.EventDeployment;
import com.araconfig.core.model.Model.EventGroup;
import com.araconfig.core.model.Model.Executable;
import com.araconfig.core.model.Model.Field;
import com.araconfig.core.model.Model.FieldDeployment;
import com.araconfig.core.model.Model.FunctionGroup;
import com.araconfig.core.model.Model.GrantKind;
import com.araconfig.core.model.Model.IamGrant;
import com.araconfig.core.model.Model.LogConfig;
import com.araconfig.core.model.Model.Machine;
import com.araconfig.core.model.Model.Method;
import com.araconfig.core.model.Model.MethodDeployment;
import com.araconfig.core.model.Model.NetworkEndpoint;
import com.araconfig.core.model.Model.PersistencyStorage;
import com.araconfig.core.model.Model.PhmSupervision;
import com.araconfig.core.model.Model.Port;
import com.araconfig.core.model.Model.PortKind;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.Redundancy;
import com.araconfig.core.model.Model.SchedPolicy;
import com.araconfig.core.model.Model.SecureChannel;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Model.SomeipDeployment;
import com.araconfig.core.model.Model.StateDependency;
import com.araconfig.core.model.Model.StructMember;
import com.araconfig.core.model.Model.SwComponent;
import com.araconfig.core.model.Model.Transport;
import com.araconfig.core.model.Model.TypeCategory;

/** Ready-made example projects. */
public final class Samples {

    private Samples() {
    }

    /**
     * Front radar, sensor fusion (ASIL B) and an HMI consumer on a separate
     * infotainment ECU behind a trust boundary. Validates without errors.
     */
    public static Project radarFusion() {
        Project p = new Project();
        p.name = "RadarFusion";
        p.packageRoot = "RadarFusion";

        DataType cls = new DataType("ObjectClass");
        cls.namespace = "radar::types";
        cls.category = TypeCategory.ENUM;
        cls.baseRef = "uint8";
        cls.enumerators.add(new Enumerator("kUnknown", 0));
        cls.enumerators.add(new Enumerator("kCar", 1));
        cls.enumerators.add(new Enumerator("kPedestrian", 2));
        cls.enumerators.add(new Enumerator("kTruck", 3));
        DataType obj = new DataType("RadarObject");
        obj.namespace = "radar::types";
        obj.category = TypeCategory.STRUCT;
        obj.desc = "One radar detection after clustering";
        obj.members.add(new StructMember("id", "uint32"));
        obj.members.add(new StructMember("distanceM", "float32"));
        obj.members.add(new StructMember("velocityMps", "float32"));
        obj.members.add(new StructMember("azimuthDeg", "float32"));
        obj.members.add(new StructMember("classification", "ObjectClass"));
        DataType objs = new DataType("ObjectList");
        objs.namespace = "radar::types";
        objs.category = TypeCategory.VECTOR;
        objs.baseRef = "RadarObject";
        DataType status = new DataType("SensorStatus");
        status.namespace = "radar::types";
        status.category = TypeCategory.ENUM;
        status.baseRef = "uint8";
        status.enumerators.add(new Enumerator("kOk", 0));
        status.enumerators.add(new Enumerator("kDegraded", 1));
        status.enumerators.add(new Enumerator("kFailed", 2));
        DataType track = new DataType("FusedTrack");
        track.namespace = "radar::types";
        track.category = TypeCategory.STRUCT;
        track.members.add(new StructMember("trackId", "uint32"));
        track.members.add(new StructMember("xM", "float32"));
        track.members.add(new StructMember("yM", "float32"));
        track.members.add(new StructMember("confidence", "float32"));
        DataType tracks = new DataType("TrackList");
        tracks.namespace = "radar::types";
        tracks.category = TypeCategory.VECTOR;
        tracks.baseRef = "FusedTrack";
        p.dataTypes.add(cls);
        p.dataTypes.add(obj);
        p.dataTypes.add(objs);
        p.dataTypes.add(status);
        p.dataTypes.add(track);
        p.dataTypes.add(tracks);

        ServiceInterface radar = new ServiceInterface("RadarService");
        radar.namespace = "radar::services";
        radar.asil = Asil.B;
        radar.desc = "Front radar object list";
        radar.events.add(new Event("Objects", "ObjectList"));
        Method cal = new Method("Calibrate");
        cal.arguments.add(new Argument("gain", "float32", Direction.IN));
        cal.arguments.add(new Argument("success", "bool", Direction.OUT));
        radar.methods.add(cal);
        Field st = new Field("Status", "SensorStatus");
        radar.fields.add(st);
        ServiceInterface fusion = new ServiceInterface("FusionService");
        fusion.namespace = "radar::services";
        fusion.asil = Asil.B;
        fusion.events.add(new Event("Tracks", "TrackList"));
        Method reset = new Method("Reset");
        reset.fireAndForget = true;
        fusion.methods.add(reset);
        Field range = new Field("DetectionRangeM", "float32");
        range.hasSetter = true;
        fusion.fields.add(range);
        p.serviceInterfaces.add(radar);
        p.serviceInterfaces.add(fusion);

        SwComponent radarSwc = new SwComponent("RadarFrontSwc");
        radarSwc.asil = Asil.B;
        radarSwc.ports.add(new Port("RadarOut", PortKind.PROVIDED, "RadarService"));
        SwComponent fusionSwc = new SwComponent("FusionSwc");
        fusionSwc.asil = Asil.B;
        fusionSwc.ports.add(new Port("RadarIn", PortKind.REQUIRED, "RadarService"));
        fusionSwc.ports.add(new Port("FusionOut", PortKind.PROVIDED, "FusionService"));
        SwComponent hmiSwc = new SwComponent("HmiSwc");
        hmiSwc.ports.add(new Port("FusionIn", PortKind.REQUIRED, "FusionService"));
        p.components.add(radarSwc);
        p.components.add(fusionSwc);
        p.components.add(hmiSwc);
        for (String[] e : new String[][] {{"RadarFrontExe", "RadarFrontSwc"}, {"FusionExe", "FusionSwc"},
                {"HmiExe", "HmiSwc"}}) {
            Executable x = new Executable(e[0]);
            x.rootComponentRef = e[1];
            p.executables.add(x);
        }

        p.machines.add(machine("AdasEcu", "192.168.10.10", "AdasFG", "Off", "Running", "Degraded"));
        p.machines.add(machine("InfotainmentEcu", "192.168.10.20", null));

        p.processes.add(process("RadarProc", "RadarFrontExe", "AdasEcu", 60, 1, 65536,
                new StateDependency("AdasFG", "Running", "Degraded")));
        Process fusionProc = process("FusionProc", "FusionExe", "AdasEcu", 50, 2, 131072,
                new StateDependency("AdasFG", "Running", "Degraded"));
        fusionProc.dependsOn.add("RadarProc");
        p.processes.add(fusionProc);
        Process hmi = process("HmiProc", "HmiExe", "InfotainmentEcu", 0, -1, 0,
                new StateDependency("MachineFG", "Running"));
        hmi.schedulingPolicy = SchedPolicy.SCHED_OTHER;
        p.processes.add(hmi);

        SomeipDeployment rd = new SomeipDeployment("RadarServiceSomeip");
        rd.interfaceRef = "RadarService";
        rd.serviceId = 0x1101;
        rd.events.add(new EventDeployment("Objects", 0x8001, Transport.UDP));
        rd.methods.add(new MethodDeployment("Calibrate", 0x0001, Transport.TCP));
        rd.fields.add(new FieldDeployment("Status", 0x0002, 0, 0x8002));
        EventGroup g1 = new EventGroup("ObjectsGroup", 1);
        g1.events.add("Objects");
        EventGroup g2 = new EventGroup("StatusGroup", 2);
        g2.events.add("Status");
        rd.eventGroups.add(g1);
        rd.eventGroups.add(g2);
        SomeipDeployment fd = new SomeipDeployment("FusionServiceSomeip");
        fd.interfaceRef = "FusionService";
        fd.serviceId = 0x1102;
        fd.events.add(new EventDeployment("Tracks", 0x8001, Transport.UDP));
        fd.methods.add(new MethodDeployment("Reset", 0x0001, Transport.TCP));
        fd.fields.add(new FieldDeployment("DetectionRangeM", 0x0002, 0x0003, 0x8002));
        EventGroup g3 = new EventGroup("TracksGroup", 1);
        g3.events.add("Tracks");
        g3.events.add("DetectionRangeM");
        fd.eventGroups.add(g3);
        p.deployments.add(rd);
        p.deployments.add(fd);

        p.instances.add(instance("RadarFrontProvided", PortKind.PROVIDED, "RadarServiceSomeip", "RadarProc",
                "RadarFrontSwc.RadarOut", 30501, 30502, false));
        p.instances.add(instance("RadarFrontRequired", PortKind.REQUIRED, "RadarServiceSomeip", "FusionProc",
                "FusionSwc.RadarIn", 0, 0, false));
        p.instances.add(instance("FusionProvided", PortKind.PROVIDED, "FusionServiceSomeip", "FusionProc",
                "FusionSwc.FusionOut", 30511, 30512, true));
        p.instances.add(instance("FusionRequiredHmi", PortKind.REQUIRED, "FusionServiceSomeip", "HmiProc",
                "HmiSwc.FusionIn", 0, 0, true));

        String[][] logs = {{"RadarProc", "RADR"}, {"FusionProc", "FUSN"}, {"HmiProc", "HMI1"}};
        for (String[] l : logs) {
            LogConfig lc = new LogConfig(l[0] + "_Log");
            lc.processRef = l[0];
            lc.appId = l[1];
            p.logConfigs.add(lc);
        }
        for (String proc : new String[] {"RadarProc", "FusionProc"}) {
            PhmSupervision s = new PhmSupervision(proc + "_Alive");
            s.processRef = proc;
            s.referenceCycleMs = 50;
            s.expectedIndications = 1;
            s.failedCyclesTolerance = 2;
            p.supervisions.add(s);
        }
        PersistencyStorage cal2 = new PersistencyStorage("FusionCalibration");
        cal2.processRef = "FusionProc";
        cal2.uri = "/var/ara/per/fusion_calibration";
        cal2.holdsSafetyData = true;
        cal2.redundancy = Redundancy.CRC;
        p.storages.add(cal2);
        CryptoKeySlot k1 = new CryptoKeySlot("FusionTlsKey");
        k1.processRef = "FusionProc";
        k1.algorithm = "ECDSA-P256";
        k1.keyLengthBits = 256;
        CryptoKeySlot k2 = new CryptoKeySlot("HmiTlsKey");
        k2.processRef = "HmiProc";
        k2.algorithm = "ECDSA-P256";
        k2.keyLengthBits = 256;
        p.keySlots.add(k1);
        p.keySlots.add(k2);
        for (ServiceInstance si : p.instances) {
            grant(p, si.processRef, si.kind == PortKind.PROVIDED ? GrantKind.COM_OFFER : GrantKind.COM_FIND, si.name);
        }
        grant(p, "FusionProc", GrantKind.CRYPTO_KEY, "FusionTlsKey");
        grant(p, "HmiProc", GrantKind.CRYPTO_KEY, "HmiTlsKey");
        grant(p, "FusionProc", GrantKind.PERSISTENCY, "FusionCalibration");
        return p;
    }

    private static Machine machine(String name, String ip, String fgName, String... states) {
        Machine m = new Machine(name);
        m.trustedPlatform = true;
        NetworkEndpoint ep = new NetworkEndpoint("eth0");
        ep.ipAddress = ip;
        m.endpoints.add(ep);
        FunctionGroup mfg = new FunctionGroup("MachineFG");
        mfg.states.addAll(java.util.List.of("Off", "Startup", "Running", "Shutdown"));
        m.functionGroups.add(mfg);
        if (fgName != null) {
            FunctionGroup fg = new FunctionGroup(fgName);
            fg.states.addAll(java.util.List.of(states));
            m.functionGroups.add(fg);
        }
        return m;
    }

    private static Process process(String name, String exe, String machine, int prio, int core, int memKb,
            StateDependency dep) {
        Process pr = new Process(name);
        pr.executableRef = exe;
        pr.machineRef = machine;
        pr.stateDependencies.add(dep);
        pr.schedulingPolicy = SchedPolicy.SCHED_FIFO;
        pr.priority = prio;
        if (core >= 0) {
            pr.coreAffinity.add(core);
        }
        pr.memoryLimitKb = memKb;
        return pr;
    }

    private static ServiceInstance instance(String name, PortKind kind, String dep, String proc, String port,
            int udp, int tcp, boolean boundary) {
        ServiceInstance si = new ServiceInstance(name);
        si.kind = kind;
        si.deploymentRef = dep;
        si.instanceId = 1;
        si.processRef = proc;
        si.portRef = port;
        si.endpointRef = "eth0";
        si.udpPort = udp;
        si.tcpPort = tcp;
        si.e2eProfile = E2EProfile.PROFILE_04;
        si.crossesTrustBoundary = boundary;
        si.secureChannel = boundary ? SecureChannel.TLS : SecureChannel.NONE;
        return si;
    }

    private static void grant(Project p, String proc, GrantKind kind, String target) {
        IamGrant g = new IamGrant(proc + "_" + kind + "_" + target);
        g.processRef = proc;
        g.kind = kind;
        g.targetRef = target;
        p.grants.add(g);
    }
}
