package com.araconfig.core.gen;

import com.araconfig.core.model.Model.CryptoKeySlot;
import com.araconfig.core.model.Model.EventDeployment;
import com.araconfig.core.model.Model.EventGroup;
import com.araconfig.core.model.Model.FieldDeployment;
import com.araconfig.core.model.Model.FunctionGroup;
import com.araconfig.core.model.Model.IamGrant;
import com.araconfig.core.model.Model.LogConfig;
import com.araconfig.core.model.Model.Machine;
import com.araconfig.core.model.Model.NetworkEndpoint;
import com.araconfig.core.model.Model.PersistencyStorage;
import com.araconfig.core.model.Model.PhmSupervision;
import com.araconfig.core.model.Model.PortKind;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Model.SomeipDeployment;
import com.araconfig.core.model.Model.StateDependency;
import com.araconfig.core.model.Model.Transport;
import com.araconfig.core.model.Project;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Generates runtime manifests as JSON:
 * {@code manifests/<machine>/machine_manifest.json},
 * {@code manifests/<machine>/<process>/execution_manifest.json},
 * {@code .../service_instance_manifest.json}, {@code .../platform_manifest.json}
 * and a vsomeip configuration per machine ({@code vsomeip/<machine>.json}).
 *
 * <p>The JSON layout is AraConfig's own and documented in docs/MANIFESTS.md;
 * on a production platform the vendor's manifest format is produced by the
 * vendor's generator from the exported ARXML.
 */
final class ManifestGenerator {

    private final Project p;
    private final Map<String, String> out;

    ManifestGenerator(Project project, Map<String, String> out) {
        this.p = project;
        this.out = out;
    }

    void machines(java.util.Set<String> processes) {
        for (Machine m : machinesInScope(processes)) {
            machine(m);
        }
    }

    void vsomeip(java.util.Set<String> processes, String logLevel) {
        for (Machine m : machinesInScope(processes)) {
            vsomeip(m, logLevel);
        }
    }

    void execution(java.util.Set<String> processes) {
        p.processes.stream().filter(x -> processes.contains(x.name)).forEach(this::execution);
    }

    void communication(java.util.Set<String> processes) {
        p.processes.stream().filter(x -> processes.contains(x.name)).forEach(x -> {
            comDesign(x);
            comRuntime(x);
        });
    }

    void platform(java.util.Set<String> processes) {
        p.processes.stream().filter(x -> processes.contains(x.name)).forEach(this::platform);
    }

    private List<Machine> machinesInScope(java.util.Set<String> processes) {
        List<Machine> list = new ArrayList<>();
        for (Machine m : p.machines) {
            if (processes.size() == p.processes.size()
                    || p.processes.stream().anyMatch(x -> processes.contains(x.name) && x.machineRef.equals(m.name))) {
                list.add(m);
            }
        }
        return list;
    }

    private static String hex(int v) {
        return String.format("0x%04x", v);
    }

    private void machine(Machine m) {
        Map<String, Object> root = Json.obj();
        root.put("machine", m.name);
        root.put("cpuCores", m.cpuCores);
        root.put("trustedPlatform", m.trustedPlatform);
        List<Object> fgs = new ArrayList<>();
        for (FunctionGroup fg : m.functionGroups) {
            Map<String, Object> o = Json.obj();
            o.put("name", fg.name);
            o.put("states", fg.states);
            o.put("initialState", fg.initialState);
            fgs.add(o);
        }
        root.put("functionGroups", fgs);
        List<Object> eps = new ArrayList<>();
        for (NetworkEndpoint ep : m.endpoints) {
            Map<String, Object> o = Json.obj();
            o.put("name", ep.name);
            o.put("ipv4", ep.ipAddress);
            o.put("netmask", ep.netmask);
            o.put("vlan", ep.vlanId);
            o.put("sdMulticast", ep.sdMulticastAddress);
            o.put("sdPort", ep.sdPort);
            eps.add(o);
        }
        root.put("networkEndpoints", eps);
        List<Object> procs = new ArrayList<>();
        p.processes.stream().filter(x -> x.machineRef.equals(m.name)).forEach(x -> procs.add(x.name));
        root.put("processes", procs);
        out.put("manifests/" + m.name + "/machine_manifest.json", Json.write(root));
    }

    private void execution(Process pr) {
        Map<String, Object> root = Json.obj();
        root.put("process", pr.name);
        root.put("executable", pr.executableRef);
        Project.find(p.executables, pr.executableRef).ifPresent(x -> root.put("version", x.version));
        root.put("asil", p.processAsil(pr).name());
        root.put("reportsExecutionState", pr.reportsExecutionState);
        List<Object> sds = new ArrayList<>();
        for (StateDependency sd : pr.stateDependencies) {
            Map<String, Object> o = Json.obj();
            o.put("functionGroup", sd.functionGroup);
            o.put("states", sd.states);
            sds.add(o);
        }
        root.put("stateDependencies", sds);
        root.put("executionDependencies", pr.dependsOn);
        Map<String, Object> sc = Json.obj();
        sc.put("schedulingPolicy", pr.schedulingPolicy.name());
        sc.put("schedulingPriority", pr.priority);
        sc.put("coreAffinity", pr.coreAffinity);
        sc.put("arguments", pr.arguments);
        sc.put("environment", pr.environment);
        sc.put("uid", pr.uid);
        sc.put("gid", pr.gid);
        sc.put("memoryLimitKb", pr.memoryLimitKb);
        sc.put("startupTimeoutMs", pr.startupTimeoutMs);
        sc.put("terminationTimeoutMs", pr.terminationTimeoutMs);
        root.put("startupConfig", sc);
        out.put("manifests/" + pr.machineRef + "/" + pr.name + "/execution_manifest.json", Json.write(root));
    }

    /**
     * Generation-time communication configuration: which service interfaces the
     * process provides or requires, with SOME/IP ids and versions. Consumed by
     * code generation; changing it requires a rebuild.
     */
    private void comDesign(Process pr) {
        Map<String, Object> root = Json.obj();
        root.put("schema", "araconfig.com-design/1");
        root.put("process", pr.name);
        List<Object> list = new ArrayList<>();
        java.util.Set<String> seen = new java.util.TreeSet<>();
        for (ServiceInstance si : p.instances) {
            if (!si.processRef.equals(pr.name) || !seen.add(si.deploymentRef + "/" + si.kind)) {
                continue;
            }
            Optional<SomeipDeployment> d = Project.find(p.deployments, si.deploymentRef);
            if (d.isEmpty()) {
                continue;
            }
            Map<String, Object> o = Json.obj();
            o.put("serviceInterface", d.get().interfaceRef);
            o.put("role", si.kind == PortKind.PROVIDED ? "SKELETON" : "PROXY");
            o.put("deployment", d.get().name);
            o.put("serviceId", hex(d.get().serviceId));
            p.instanceInterface(si).ifPresent(sif -> {
                o.put("majorVersion", sif.majorVersion);
                o.put("minorVersion", sif.minorVersion);
            });
            List<Object> events = new ArrayList<>();
            for (EventDeployment ed : d.get().events) {
                Map<String, Object> e = Json.obj();
                e.put("name", ed.event);
                e.put("id", hex(ed.eventId));
                e.put("transport", ed.transport.name());
                events.add(e);
            }
            o.put("events", events);
            List<Object> methods = new ArrayList<>();
            for (var md : d.get().methods) {
                Map<String, Object> e = Json.obj();
                e.put("name", md.method);
                e.put("id", hex(md.methodId));
                e.put("transport", md.transport.name());
                methods.add(e);
            }
            o.put("methods", methods);
            List<Object> fields = new ArrayList<>();
            for (FieldDeployment fd : d.get().fields) {
                Map<String, Object> e = Json.obj();
                e.put("name", fd.field);
                e.put("getterId", hex(fd.getterId));
                e.put("setterId", hex(fd.setterId));
                e.put("notifierId", hex(fd.notifierId));
                e.put("transport", fd.transport.name());
                fields.add(e);
            }
            o.put("fields", fields);
            List<Object> groups = new ArrayList<>();
            for (EventGroup eg : d.get().eventGroups) {
                Map<String, Object> g = Json.obj();
                g.put("name", eg.name);
                g.put("id", hex(eg.groupId));
                g.put("events", new ArrayList<Object>(eg.events));
                groups.add(g);
            }
            o.put("eventGroups", groups);
            list.add(o);
        }
        root.put("services", list);
        out.put("manifests/" + pr.machineRef + "/" + pr.name + "/com_design.json", Json.write(root));
    }

    /**
     * Runtime communication configuration: instance ids, instance specifiers,
     * network endpoints, ports, service discovery timing, E2E and secure channel.
     * Deployed next to the binary; changing it needs no rebuild.
     */
    private void comRuntime(Process pr) {
        Map<String, Object> root = Json.obj();
        root.put("schema", "araconfig.com-runtime/1");
        root.put("process", pr.name);
        List<Object> list = new ArrayList<>();
        for (ServiceInstance si : p.instances) {
            if (!si.processRef.equals(pr.name)) {
                continue;
            }
            Optional<SomeipDeployment> d = Project.find(p.deployments, si.deploymentRef);
            Map<String, Object> o = Json.obj();
            o.put("name", si.name);
            o.put("kind", si.kind.name());
            o.put("instanceSpecifier", pr.executableRef + "/" + si.portRef.replace('.', '/'));
            o.put("serviceInterface", d.map(x -> x.interfaceRef).orElse(""));
            o.put("serviceId", hex(d.map(x -> x.serviceId).orElse(0)));
            o.put("instanceId", hex(si.instanceId));
            o.put("endpoint", si.endpointRef);
            Project.find(p.machines, pr.machineRef).flatMap(m -> Project.find(m.endpoints, si.endpointRef))
                    .ifPresent(ep -> o.put("ipv4", ep.ipAddress));
            if (si.kind == PortKind.PROVIDED) {
                o.put("udpPort", si.udpPort);
                o.put("tcpPort", si.tcpPort);
                Map<String, Object> sd = Json.obj();
                sd.put("ttlS", si.sdTtlS);
                sd.put("cyclicOfferDelayMs", si.sdCyclicOfferMs);
                sd.put("initialDelayMinMs", si.sdInitialDelayMinMs);
                sd.put("initialDelayMaxMs", si.sdInitialDelayMaxMs);
                o.put("serviceDiscovery", sd);
            }
            o.put("e2eProfile", si.e2eProfile.name());
            o.put("secureChannel", si.secureChannel.name());
            list.add(o);
        }
        root.put("serviceInstances", list);
        out.put("manifests/" + pr.machineRef + "/" + pr.name + "/com_runtime.json", Json.write(root));
    }

    private void platform(Process pr) {
        Map<String, Object> root = Json.obj();
        root.put("process", pr.name);
        List<Object> logs = new ArrayList<>();
        for (LogConfig lc : p.logConfigs) {
            if (lc.processRef.equals(pr.name)) {
                Map<String, Object> o = Json.obj();
                o.put("appId", lc.appId);
                o.put("defaultLogLevel", lc.defaultLevel.name());
                List<Object> sinks = new ArrayList<>(lc.sinks);
                o.put("sinks", sinks);
                o.put("filePath", lc.filePath);
                logs.add(o);
            }
        }
        root.put("logAndTrace", logs);
        List<Object> per = new ArrayList<>();
        for (PersistencyStorage s : p.storages) {
            if (s.processRef.equals(pr.name)) {
                Map<String, Object> o = Json.obj();
                o.put("name", s.name);
                o.put("kind", s.kind.name());
                o.put("uri", s.uri);
                o.put("maxSizeKb", s.maxSizeKb);
                o.put("redundancy", s.redundancy.name());
                o.put("encrypted", s.encrypted);
                per.add(o);
            }
        }
        root.put("persistency", per);
        List<Object> phm = new ArrayList<>();
        for (PhmSupervision s : p.supervisions) {
            if (s.processRef.equals(pr.name)) {
                Map<String, Object> o = Json.obj();
                o.put("name", s.name);
                o.put("kind", s.kind.name());
                o.put("referenceCycleMs", s.referenceCycleMs);
                o.put("expectedIndications", s.expectedIndications);
                o.put("minMargin", s.minMargin);
                o.put("maxMargin", s.maxMargin);
                o.put("deadlineMinMs", s.deadlineMinMs);
                o.put("deadlineMaxMs", s.deadlineMaxMs);
                o.put("failedCyclesTolerance", s.failedCyclesTolerance);
                o.put("recoveryAction", s.recoveryAction.name());
                o.put("recoveryFunctionGroup", s.recoveryFunctionGroup);
                o.put("recoveryState", s.recoveryState);
                phm.add(o);
            }
        }
        root.put("platformHealthManagement", phm);
        List<Object> keys = new ArrayList<>();
        for (CryptoKeySlot k : p.keySlots) {
            if (k.processRef.equals(pr.name)) {
                Map<String, Object> o = Json.obj();
                o.put("name", k.name);
                o.put("algorithm", k.algorithm);
                o.put("keyLengthBits", k.keyLengthBits);
                o.put("exportable", k.exportable);
                o.put("hardwareBacked", k.hardwareBacked);
                keys.add(o);
            }
        }
        root.put("cryptoKeySlots", keys);
        List<Object> grants = new ArrayList<>();
        for (IamGrant g : p.grants) {
            if (g.processRef.equals(pr.name)) {
                Map<String, Object> o = Json.obj();
                o.put("kind", g.kind.name());
                o.put("target", g.targetRef);
                grants.add(o);
            }
        }
        root.put("iamGrants", grants);
        out.put("manifests/" + pr.machineRef + "/" + pr.name + "/platform_manifest.json", Json.write(root));
    }

    /** vsomeip 3 configuration for all processes of a machine. */
    private void vsomeip(Machine m, String logLevel) {
        Map<String, Object> root = Json.obj();
        String unicast = m.endpoints.isEmpty() ? "127.0.0.1" : m.endpoints.get(0).ipAddress;
        root.put("unicast", unicast);
        Map<String, Object> logging = Json.obj();
        logging.put("level", logLevel);
        logging.put("console", "true");
        root.put("logging", logging);
        List<Object> apps = new ArrayList<>();
        List<Object> services = new ArrayList<>();
        int appId = 0x1001;
        String routing = null;
        for (Process pr : p.processes) {
            if (!pr.machineRef.equals(m.name)) {
                continue;
            }
            Map<String, Object> a = Json.obj();
            a.put("name", pr.name);
            a.put("id", hex(appId++));
            apps.add(a);
            if (routing == null) {
                routing = pr.name;
            }
            for (ServiceInstance si : p.instances) {
                if (!si.processRef.equals(pr.name) || si.kind != PortKind.PROVIDED) {
                    continue;
                }
                Optional<SomeipDeployment> d = Project.find(p.deployments, si.deploymentRef);
                if (d.isEmpty()) {
                    continue;
                }
                Map<String, Object> s = Json.obj();
                s.put("service", hex(d.get().serviceId));
                s.put("instance", hex(si.instanceId));
                if (si.udpPort != 0) {
                    s.put("unreliable", String.valueOf(si.udpPort));
                }
                if (si.tcpPort != 0) {
                    Map<String, Object> rel = Json.obj();
                    rel.put("port", String.valueOf(si.tcpPort));
                    rel.put("enable-magic-cookies", "false");
                    s.put("reliable", rel);
                }
                List<Object> events = new ArrayList<>();
                for (EventDeployment ed : d.get().events) {
                    Map<String, Object> e = Json.obj();
                    e.put("event", hex(ed.eventId));
                    e.put("is_field", "false");
                    e.put("is_reliable", ed.transport == Transport.TCP ? "true" : "false");
                    events.add(e);
                }
                for (FieldDeployment fd : d.get().fields) {
                    if (fd.notifierId != 0) {
                        Map<String, Object> e = Json.obj();
                        e.put("event", hex(fd.notifierId));
                        e.put("is_field", "true");
                        e.put("is_reliable", fd.transport == Transport.TCP ? "true" : "false");
                        events.add(e);
                    }
                }
                s.put("events", events);
                List<Object> groups = new ArrayList<>();
                for (EventGroup eg : d.get().eventGroups) {
                    Map<String, Object> g = Json.obj();
                    g.put("eventgroup", hex(eg.groupId));
                    List<Object> ids = new ArrayList<>();
                    for (String ev : eg.events) {
                        d.get().events.stream().filter(x -> x.event.equals(ev)).forEach(x -> ids.add(hex(x.eventId)));
                        d.get().fields.stream().filter(x -> x.field.equals(ev)).forEach(x -> ids.add(hex(x.notifierId)));
                    }
                    g.put("events", ids);
                    groups.add(g);
                }
                s.put("eventgroups", groups);
                services.add(s);
            }
        }
        root.put("applications", apps);
        root.put("services", services);
        root.put("routing", routing == null ? "" : routing);
        Map<String, Object> sd = Json.obj();
        sd.put("enable", "true");
        NetworkEndpoint ep = m.endpoints.isEmpty() ? null : m.endpoints.get(0);
        sd.put("multicast", ep == null ? "224.224.224.245" : ep.sdMulticastAddress);
        sd.put("port", String.valueOf(ep == null ? 30490 : ep.sdPort));
        sd.put("protocol", "udp");
        Optional<ServiceInstance> first = p.instances.stream().filter(si -> si.kind == PortKind.PROVIDED
                && p.instanceMachine(si).map(x -> x.name.equals(m.name)).orElse(false)).findFirst();
        first.ifPresent(si -> {
            sd.put("initial_delay_min", String.valueOf(si.sdInitialDelayMinMs));
            sd.put("initial_delay_max", String.valueOf(si.sdInitialDelayMaxMs));
            sd.put("cyclic_offer_delay", String.valueOf(si.sdCyclicOfferMs));
            sd.put("ttl", String.valueOf(si.sdTtlS));
        });
        root.put("service-discovery", sd);
        out.put("vsomeip/" + m.name + ".json", Json.write(root));
    }
}
