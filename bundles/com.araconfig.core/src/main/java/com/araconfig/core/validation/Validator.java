package com.araconfig.core.validation;

import com.araconfig.core.model.Model;
import com.araconfig.core.model.Model.Argument;
import com.araconfig.core.model.Model.Asil;
import com.araconfig.core.model.Model.CryptoKeySlot;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.E2EProfile;
import com.araconfig.core.model.Model.Element;
import com.araconfig.core.model.Model.Event;
import com.araconfig.core.model.Model.EventDeployment;
import com.araconfig.core.model.Model.Executable;
import com.araconfig.core.model.Model.Field;
import com.araconfig.core.model.Model.FieldDeployment;
import com.araconfig.core.model.Model.FunctionGroup;
import com.araconfig.core.model.Model.GrantKind;
import com.araconfig.core.model.Model.IamGrant;
import com.araconfig.core.model.Model.LogConfig;
import com.araconfig.core.model.Model.LogLevel;
import com.araconfig.core.model.Model.LogSink;
import com.araconfig.core.model.Model.Machine;
import com.araconfig.core.model.Model.Method;
import com.araconfig.core.model.Model.MethodDeployment;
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
import com.araconfig.core.model.Model.TypeCategory;
import com.araconfig.core.model.Project;
import com.araconfig.core.validation.Diagnostic.Domain;
import com.araconfig.core.validation.Diagnostic.Fix;
import com.araconfig.core.validation.Diagnostic.Severity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Rule engine. Rule ids:
 * <ul>
 *   <li>{@code CON-xxx} model consistency (references, ids, ranges)</li>
 *   <li>{@code FS-xxx} ISO 26262 functional safety design rules</li>
 *   <li>{@code CS-xxx} ISO/SAE 21434 cybersecurity design rules</li>
 * </ul>
 * See {@code docs/RULES.md} for the rationale of each rule.
 */
public final class Validator {

    private static final Pattern CPP_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
    private static final Pattern CPP_NS = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)(::[A-Za-z][A-Za-z0-9_]*)*");
    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");
    private static final Set<String> CPP_KEYWORDS = Set.of(
            "alignas", "alignof", "and", "asm", "auto", "bool", "break", "case", "catch", "char", "class",
            "const", "constexpr", "continue", "default", "delete", "do", "double", "else", "enum", "explicit",
            "export", "extern", "false", "float", "for", "friend", "goto", "if", "inline", "int", "long",
            "mutable", "namespace", "new", "noexcept", "not", "nullptr", "operator", "or", "private",
            "protected", "public", "register", "return", "short", "signed", "sizeof", "static", "struct",
            "switch", "template", "this", "throw", "true", "try", "typedef", "typename", "union", "unsigned",
            "using", "virtual", "void", "volatile", "while");

    private final Project p;
    private final List<Diagnostic> out = new ArrayList<>();

    private Validator(Project project) {
        this.p = project;
    }

    public static List<Diagnostic> validate(Project project) {
        Validator v = new Validator(project);
        v.run();
        return v.out;
    }

    public static boolean hasErrors(List<Diagnostic> diags) {
        return diags.stream().anyMatch(d -> d.severity() == Severity.ERROR);
    }

    private void run() {
        uniqueNames();
        identifiers();
        dataTypes();
        serviceInterfaces();
        components();
        executables();
        machines();
        processes();
        deployments();
        instances();
        platformModules();
        safety();
        security();
    }

    // ------------------------------------------------------------------ helpers
    private void add(String id, Severity s, Domain d, String el, String msg) {
        out.add(new Diagnostic(id, s, d, el, msg, null));
    }

    private void add(String id, Severity s, Domain d, String el, String msg, String fixText, Runnable fix) {
        out.add(new Diagnostic(id, s, d, el, msg, new Fix() {
            @Override
            public String description() {
                return fixText;
            }

            @Override
            public void apply() {
                fix.run();
            }
        }));
    }

    private void err(String id, String el, String msg) {
        add(id, Severity.ERROR, Domain.CONSISTENCY, el, msg);
    }

    private void typeRef(String el, String ref) {
        if (!p.isTypeKnown(ref)) {
            err("CON-002", el, "Unresolved data type reference '" + ref + "'");
        }
    }

    private static String path(String cat, Element e) {
        return cat + "/" + e.name;
    }

    // ------------------------------------------------------------------ consistency
    private void uniqueNames() {
        Set<String> all = new HashSet<>();
        for (Map.Entry<String, List<? extends Element>> c : p.categories().entrySet()) {
            Set<String> seen = new HashSet<>();
            for (Element e : c.getValue()) {
                if (e.name == null || e.name.isEmpty()) {
                    err("CON-001", c.getKey(), "Element without short-name");
                } else if (!seen.add(e.name)) {
                    err("CON-001", path(c.getKey(), e), "Duplicate short-name in " + c.getKey());
                }
            }
            all.addAll(seen);
        }
        for (DataType t : p.dataTypes) {
            if (Project.BUILTIN_TYPES.containsKey(t.name)) {
                err("CON-001", path("Data Types", t), "Name collides with built-in type");
            }
        }
    }

    private void checkId(String el, String name) {
        if (name == null || !CPP_ID.matcher(name).matches() || CPP_KEYWORDS.contains(name)) {
            err("CON-013", el, "'" + name + "' is not a valid C++ identifier (or is a reserved keyword)");
        }
    }

    private void checkNs(String el, String ns) {
        if (ns != null && !ns.isEmpty() && !CPP_NS.matcher(ns).matches()) {
            err("CON-013", el, "Namespace '" + ns + "' is not a valid C++ namespace");
        }
    }

    private void identifiers() {
        for (DataType t : p.dataTypes) {
            String el = path("Data Types", t);
            checkId(el, t.name);
            checkNs(el, t.namespace);
            t.members.forEach(m -> checkId(el + "/" + m.name, m.name));
            t.enumerators.forEach(m -> checkId(el + "/" + m.name, m.name));
        }
        for (ServiceInterface si : p.serviceInterfaces) {
            String el = path("Service Interfaces", si);
            checkId(el, si.name);
            checkNs(el, si.namespace);
            si.events.forEach(e -> checkId(el + "/" + e.name, e.name));
            si.fields.forEach(e -> checkId(el + "/" + e.name, e.name));
            for (Method m : si.methods) {
                checkId(el + "/" + m.name, m.name);
                m.arguments.forEach(a -> checkId(el + "/" + m.name + "/" + a.name, a.name));
            }
        }
        for (SwComponent c : p.components) {
            checkId(path("SW Components", c), c.name);
            c.ports.forEach(pt -> checkId(path("SW Components", c) + "/" + pt.name, pt.name));
        }
    }

    private void dataTypes() {
        Map<String, DataType> byName = new HashMap<>();
        p.dataTypes.forEach(t -> byName.put(t.name, t));
        for (DataType t : p.dataTypes) {
            String el = path("Data Types", t);
            switch (t.category) {
                case STRUCT:
                    if (t.members.isEmpty()) {
                        err("CON-020", el, "Structure has no members");
                    }
                    Set<String> names = new HashSet<>();
                    for (StructMember m : t.members) {
                        typeRef(el + "/" + m.name, m.typeRef);
                        if (!names.add(m.name)) {
                            err("CON-001", el + "/" + m.name, "Duplicate structure member");
                        }
                    }
                    break;
                case ENUM:
                    if (t.enumerators.isEmpty()) {
                        err("CON-020", el, "Enumeration has no enumerators");
                    }
                    if (!Set.of("uint8", "uint16", "uint32", "int8", "int16", "int32").contains(t.baseRef)) {
                        err("CON-021", el, "Enumeration underlying type must be a fixed-width integer");
                    }
                    Set<Long> values = new HashSet<>();
                    for (var en : t.enumerators) {
                        if (!values.add(en.value)) {
                            err("CON-022", el + "/" + en.name, "Duplicate enumerator value " + en.value);
                        }
                    }
                    break;
                case ARRAY:
                    if (t.arraySize <= 0) {
                        err("CON-023", el, "Array size must be > 0");
                    }
                    typeRef(el, t.baseRef);
                    break;
                default:
                    typeRef(el, t.baseRef);
            }
            // Recursive containment (struct A contains A, or A->B->A by value) is not
            // representable in C++.
            if (containsSelf(t, t, byName, new HashSet<>())) {
                err("CON-024", el, "Type contains itself by value (recursive type)");
            }
        }
    }

    private boolean containsSelf(DataType root, DataType cur, Map<String, DataType> byName, Set<String> seen) {
        if (!seen.add(cur.name)) {
            return false;
        }
        List<String> refs = new ArrayList<>();
        if (cur.category == TypeCategory.STRUCT) {
            cur.members.forEach(m -> refs.add(m.typeRef));
        } else if (cur.category == TypeCategory.ARRAY || cur.category == TypeCategory.ALIAS) {
            refs.add(cur.baseRef);
        }
        for (String r : refs) {
            if (root.name.equals(r)) {
                return true;
            }
            DataType next = byName.get(r);
            if (next != null && containsSelf(root, next, byName, seen)) {
                return true;
            }
        }
        return false;
    }

    private void serviceInterfaces() {
        for (ServiceInterface si : p.serviceInterfaces) {
            String el = path("Service Interfaces", si);
            if (si.events.isEmpty() && si.methods.isEmpty() && si.fields.isEmpty()) {
                add("CON-030", Severity.WARNING, Domain.CONSISTENCY, el, "Service interface has no elements");
            }
            Set<String> names = new HashSet<>();
            for (Event e : si.events) {
                typeRef(el + "/" + e.name, e.typeRef);
                if (!names.add(e.name)) {
                    err("CON-001", el + "/" + e.name, "Duplicate element name in interface");
                }
            }
            for (Field fl : si.fields) {
                typeRef(el + "/" + fl.name, fl.typeRef);
                if (!names.add(fl.name)) {
                    err("CON-001", el + "/" + fl.name, "Duplicate element name in interface");
                }
                if (!fl.hasGetter && !fl.hasSetter && !fl.hasNotifier) {
                    err("CON-031", el + "/" + fl.name, "Field needs at least a getter, setter or notifier");
                }
            }
            for (Method m : si.methods) {
                if (!names.add(m.name)) {
                    err("CON-001", el + "/" + m.name, "Duplicate element name in interface");
                }
                for (Argument a : m.arguments) {
                    typeRef(el + "/" + m.name + "/" + a.name, a.typeRef);
                    if (m.fireAndForget && a.direction != Model.Direction.IN) {
                        err("CON-032", el + "/" + m.name, "Fire-and-forget method cannot have OUT/INOUT arguments");
                    }
                }
            }
        }
    }

    private void components() {
        for (SwComponent c : p.components) {
            String el = path("SW Components", c);
            if (c.ports.isEmpty()) {
                add("CON-040", Severity.WARNING, Domain.CONSISTENCY, el, "Component has no ports");
            }
            Set<String> names = new HashSet<>();
            for (Port pt : c.ports) {
                if (!names.add(pt.name)) {
                    err("CON-001", el + "/" + pt.name, "Duplicate port name");
                }
                if (Project.find(p.serviceInterfaces, pt.interfaceRef).isEmpty()) {
                    err("CON-003", el + "/" + pt.name, "Unresolved service interface '" + pt.interfaceRef + "'");
                }
            }
        }
    }

    private void executables() {
        for (Executable e : p.executables) {
            if (Project.find(p.components, e.rootComponentRef).isEmpty()) {
                err("CON-004", path("Executables", e), "Unresolved root component '" + e.rootComponentRef + "'");
            }
        }
    }

    private void machines() {
        for (Machine m : p.machines) {
            String el = path("Machines", m);
            for (var ep : m.endpoints) {
                if (!IPV4.matcher(ep.ipAddress).matches()) {
                    err("CON-050", el + "/" + ep.name, "Invalid IPv4 address '" + ep.ipAddress + "'");
                }
                if (!IPV4.matcher(ep.sdMulticastAddress).matches()
                        || Integer.parseInt(ep.sdMulticastAddress.split("\\.")[0]) < 224
                        || Integer.parseInt(ep.sdMulticastAddress.split("\\.")[0]) > 239) {
                    err("CON-050", el + "/" + ep.name, "SD multicast address must be in 224.0.0.0/4");
                }
                if (ep.vlanId < 0 || ep.vlanId > 4094) {
                    err("CON-051", el + "/" + ep.name, "VLAN id must be 0..4094");
                }
            }
            for (FunctionGroup fg : m.functionGroups) {
                if (!fg.states.contains(fg.initialState)) {
                    err("CON-052", el + "/" + fg.name, "Initial state '" + fg.initialState + "' is not a state");
                }
                if (!fg.states.contains("Off")) {
                    add("CON-053", Severity.WARNING, Domain.CONSISTENCY, el + "/" + fg.name,
                            "Function group has no 'Off' state (required by Execution Management)");
                }
            }
        }
    }

    private void processes() {
        for (Process pr : p.processes) {
            String el = path("Processes", pr);
            if (Project.find(p.executables, pr.executableRef).isEmpty()) {
                err("CON-005", el, "Unresolved executable '" + pr.executableRef + "'");
            }
            Optional<Machine> m = Project.find(p.machines, pr.machineRef);
            if (m.isEmpty()) {
                err("CON-005", el, "Unresolved machine '" + pr.machineRef + "'");
            }
            if (pr.stateDependencies.isEmpty()) {
                err("CON-060", el, "Process has no function-group state dependency; it would never be started");
            }
            for (StateDependency sd : pr.stateDependencies) {
                Optional<FunctionGroup> fg = m.flatMap(mm -> Project.find(mm.functionGroups, sd.functionGroup));
                if (m.isPresent() && fg.isEmpty()) {
                    err("CON-061", el, "Function group '" + sd.functionGroup + "' not defined on machine");
                }
                fg.ifPresent(g -> sd.states.stream().filter(s -> !g.states.contains(s)).forEach(s -> err(
                        "CON-061", el, "State '" + s + "' not defined in function group '" + g.name + "'")));
            }
            for (String d : pr.dependsOn) {
                if (Project.find(p.processes, d).isEmpty()) {
                    err("CON-062", el, "Unresolved process dependency '" + d + "'");
                }
            }
            if (pr.schedulingPolicy == SchedPolicy.SCHED_OTHER && pr.priority != 0) {
                err("CON-063", el, "SCHED_OTHER requires priority 0");
            }
            if (pr.schedulingPolicy != SchedPolicy.SCHED_OTHER && (pr.priority < 1 || pr.priority > 99)) {
                err("CON-063", el, "Real-time scheduling priority must be 1..99");
            }
            int cores = m.map(mm -> mm.cpuCores).orElse(Integer.MAX_VALUE);
            for (int c : pr.coreAffinity) {
                if (c < 0 || c >= cores) {
                    err("CON-064", el, "Core affinity " + c + " outside machine cores 0.." + (cores - 1));
                }
            }
            for (String env : pr.environment) {
                if (!env.contains("=")) {
                    err("CON-065", el, "Environment entry '" + env + "' must be KEY=VALUE");
                }
            }
        }
        // Startup dependency cycles deadlock Execution Management.
        Map<String, List<String>> g = new HashMap<>();
        p.processes.forEach(pr -> g.put(pr.name, pr.dependsOn));
        Set<String> done = new HashSet<>();
        for (Process pr : p.processes) {
            List<String> cycle = findCycle(pr.name, g, new ArrayList<>(), done);
            if (cycle != null) {
                err("CON-066", "Processes/" + pr.name, "Startup dependency cycle: " + String.join(" -> ", cycle));
                break;
            }
        }
    }

    private static List<String> findCycle(String n, Map<String, List<String>> g, List<String> stack, Set<String> done) {
        if (stack.contains(n)) {
            List<String> c = new ArrayList<>(stack.subList(stack.indexOf(n), stack.size()));
            c.add(n);
            return c;
        }
        if (done.contains(n)) {
            return null;
        }
        stack.add(n);
        for (String d : g.getOrDefault(n, List.of())) {
            List<String> c = findCycle(d, g, stack, done);
            if (c != null) {
                return c;
            }
        }
        stack.remove(stack.size() - 1);
        done.add(n);
        return null;
    }

    private void deployments() {
        Map<Integer, String> serviceIds = new HashMap<>();
        for (SomeipDeployment d : p.deployments) {
            String el = path("SOME/IP Deployments", d);
            if (d.serviceId < 0x0001 || d.serviceId > 0xFFFE) {
                err("CON-070", el, String.format("Service id 0x%04X outside 0x0001..0xFFFE", d.serviceId));
            }
            String prev = serviceIds.put(d.serviceId, d.name);
            if (prev != null) {
                err("CON-071", el, String.format("Service id 0x%04X also used by '%s'", d.serviceId, prev));
            }
            Optional<ServiceInterface> si = Project.find(p.serviceInterfaces, d.interfaceRef);
            if (si.isEmpty()) {
                err("CON-006", el, "Unresolved service interface '" + d.interfaceRef + "'");
                continue;
            }
            ServiceInterface s = si.get();
            Set<Integer> ids = new HashSet<>();
            for (Event e : s.events) {
                Optional<EventDeployment> ed = d.events.stream().filter(x -> e.name.equals(x.event)).findFirst();
                if (ed.isEmpty()) {
                    int next = nextEventId(d);
                    add("CON-072", Severity.ERROR, Domain.CONSISTENCY, el, "Event '" + e.name + "' not deployed",
                            String.format("Deploy with event id 0x%04X over UDP", next),
                            () -> d.events.add(new EventDeployment(e.name, next, Model.Transport.UDP)));
                }
            }
            for (Method m : s.methods) {
                if (d.methods.stream().noneMatch(x -> m.name.equals(x.method))) {
                    int next = nextMethodId(d);
                    add("CON-072", Severity.ERROR, Domain.CONSISTENCY, el, "Method '" + m.name + "' not deployed",
                            String.format("Deploy with method id 0x%04X over TCP", next),
                            () -> d.methods.add(new MethodDeployment(m.name, next, Model.Transport.TCP)));
                }
            }
            for (Field fl : s.fields) {
                if (d.fields.stream().noneMatch(x -> fl.name.equals(x.field))) {
                    err("CON-072", el, "Field '" + fl.name + "' not deployed");
                }
            }
            for (EventDeployment ed : d.events) {
                if (s.events.stream().noneMatch(e -> e.name.equals(ed.event))) {
                    err("CON-073", el, "Event deployment for unknown event '" + ed.event + "'");
                }
                if (ed.eventId < 0x8000 || ed.eventId > 0xFFFE) {
                    err("CON-074", el + "/" + ed.event, "Event id must be in 0x8000..0xFFFE (SOME/IP)");
                }
                if (!ids.add(ed.eventId)) {
                    err("CON-075", el + "/" + ed.event, String.format("Duplicate id 0x%04X", ed.eventId));
                }
            }
            for (MethodDeployment md : d.methods) {
                if (s.methods.stream().noneMatch(m -> m.name.equals(md.method))) {
                    err("CON-073", el, "Method deployment for unknown method '" + md.method + "'");
                }
                if (md.methodId < 0x0001 || md.methodId > 0x7FFF) {
                    err("CON-074", el + "/" + md.method, "Method id must be in 0x0001..0x7FFF (SOME/IP)");
                }
                if (!ids.add(md.methodId)) {
                    err("CON-075", el + "/" + md.method, String.format("Duplicate id 0x%04X", md.methodId));
                }
            }
            for (FieldDeployment fd : d.fields) {
                Optional<Field> fl = s.fields.stream().filter(x -> x.name.equals(fd.field)).findFirst();
                if (fl.isEmpty()) {
                    err("CON-073", el, "Field deployment for unknown field '" + fd.field + "'");
                    continue;
                }
                checkFieldId(el + "/" + fd.field, "getter", fl.get().hasGetter, fd.getterId, false, ids);
                checkFieldId(el + "/" + fd.field, "setter", fl.get().hasSetter, fd.setterId, false, ids);
                checkFieldId(el + "/" + fd.field, "notifier", fl.get().hasNotifier, fd.notifierId, true, ids);
            }
            Set<String> notifiable = new HashSet<>();
            s.events.forEach(e -> notifiable.add(e.name));
            s.fields.stream().filter(x -> x.hasNotifier).forEach(x -> notifiable.add(x.name));
            Set<String> grouped = new HashSet<>();
            for (var eg : d.eventGroups) {
                for (String ev : eg.events) {
                    if (!notifiable.contains(ev)) {
                        err("CON-076", el + "/" + eg.name, "Event group references unknown event '" + ev + "'");
                    }
                    grouped.add(ev);
                }
            }
            for (String ev : notifiable) {
                if (!grouped.contains(ev)) {
                    err("CON-077", el, "Event/notifier '" + ev + "' is in no event group; clients cannot subscribe");
                }
            }
        }
    }

    private void checkFieldId(String el, String what, boolean needed, int id, boolean notifier, Set<Integer> ids) {
        if (!needed) {
            return;
        }
        boolean inRange = notifier ? id >= 0x8000 && id <= 0xFFFE : id >= 0x0001 && id <= 0x7FFF;
        if (!inRange) {
            err("CON-074", el, "Field " + what + " id out of SOME/IP range");
        }
        if (!ids.add(id)) {
            err("CON-075", el, String.format("Duplicate id 0x%04X (field %s)", id, what));
        }
    }

    private static int nextEventId(SomeipDeployment d) {
        int max = 0x8000;
        for (EventDeployment e : d.events) {
            max = Math.max(max, e.eventId + 1);
        }
        for (FieldDeployment f : d.fields) {
            max = Math.max(max, f.notifierId + 1);
        }
        return max;
    }

    private static int nextMethodId(SomeipDeployment d) {
        int max = 1;
        for (MethodDeployment m : d.methods) {
            max = Math.max(max, m.methodId + 1);
        }
        for (FieldDeployment f : d.fields) {
            max = Math.max(max, Math.max(f.getterId, f.setterId) + 1);
        }
        return max;
    }

    private void instances() {
        Map<String, String> provided = new HashMap<>();
        Map<String, String> ports = new HashMap<>();
        for (ServiceInstance si : p.instances) {
            String el = path("Service Instances", si);
            Optional<SomeipDeployment> dep = Project.find(p.deployments, si.deploymentRef);
            if (dep.isEmpty()) {
                err("CON-008", el, "Unresolved deployment '" + si.deploymentRef + "'");
            }
            Optional<Process> pr = Project.find(p.processes, si.processRef);
            if (pr.isEmpty()) {
                err("CON-008", el, "Unresolved process '" + si.processRef + "'");
            }
            Optional<Port> port = p.findPort(si.portRef);
            if (port.isEmpty()) {
                err("CON-008", el, "Unresolved port '" + si.portRef + "'");
            } else {
                Port pt = port.get();
                if (pt.kind != si.kind) {
                    err("CON-080", el, "Instance kind " + si.kind + " does not match port kind " + pt.kind);
                }
                dep.ifPresent(d -> {
                    if (!d.interfaceRef.equals(pt.interfaceRef)) {
                        err("CON-081", el, "Port interface '" + pt.interfaceRef
                                + "' differs from deployment interface '" + d.interfaceRef + "'");
                    }
                });
                String comp = si.portRef.substring(0, si.portRef.indexOf('.'));
                pr.ifPresent(proc -> {
                    String root = Project.find(p.executables, proc.executableRef)
                            .map(e -> e.rootComponentRef).orElse("");
                    if (!root.equals(comp)) {
                        err("CON-082", el, "Port belongs to '" + comp + "' but process runs '" + root + "'");
                    }
                });
                String key = si.processRef + "/" + si.portRef;
                String other = ports.put(key, si.name);
                if (other != null) {
                    err("CON-083", el, "Port already mapped by instance '" + other + "' in the same process");
                }
            }
            if (si.instanceId < 0x0001 || si.instanceId > 0xFFFE) {
                err("CON-084", el, "Instance id outside 0x0001..0xFFFE");
            }
            Optional<Machine> m = p.instanceMachine(si);
            if (m.isPresent()) {
                if (m.get().endpoints.stream().noneMatch(e -> e.name.equals(si.endpointRef))) {
                    err("CON-085", el, "Endpoint '" + si.endpointRef + "' not defined on machine " + m.get().name);
                }
            }
            if (si.kind == PortKind.PROVIDED) {
                String key = si.deploymentRef + "#" + si.instanceId;
                String other = provided.put(key, si.name);
                if (other != null) {
                    err("CON-086", el, "Service instance id already offered by '" + other + "'");
                }
                if (dep.isPresent() && needsUdp(dep.get()) && si.udpPort == 0) {
                    err("CON-087", el, "Deployment uses UDP but no UDP port is set");
                }
                if (dep.isPresent() && needsTcp(dep.get()) && si.tcpPort == 0) {
                    err("CON-087", el, "Deployment uses TCP but no TCP port is set");
                }
                if (si.sdCyclicOfferMs > 0 && si.sdTtlS * 1000 <= si.sdCyclicOfferMs) {
                    add("CON-088", Severity.WARNING, Domain.CONSISTENCY, el,
                            "SD TTL is not longer than the cyclic offer delay; offers will expire");
                }
            }
            if (si.sdInitialDelayMinMs > si.sdInitialDelayMaxMs) {
                err("CON-089", el, "SD initial delay min > max");
            }
            for (int port2 : new int[] {si.udpPort, si.tcpPort}) {
                if (port2 != 0 && (port2 < 1024 || port2 > 65535)) {
                    err("CON-090", el, "Port " + port2 + " outside 1024..65535");
                }
            }
        }
        for (ServiceInstance si : p.instances) {
            if (si.kind == PortKind.REQUIRED && provided.keySet().stream()
                    .noneMatch(k -> k.startsWith(si.deploymentRef + "#"))) {
                add("CON-012", Severity.WARNING, Domain.CONSISTENCY, path("Service Instances", si),
                        "No provider for this required service in the project (external ECU expected?)");
            }
        }
    }

    private static boolean needsUdp(SomeipDeployment d) {
        return d.events.stream().anyMatch(e -> e.transport == Model.Transport.UDP)
                || d.methods.stream().anyMatch(e -> e.transport == Model.Transport.UDP)
                || d.fields.stream().anyMatch(e -> e.transport == Model.Transport.UDP);
    }

    private static boolean needsTcp(SomeipDeployment d) {
        return d.events.stream().anyMatch(e -> e.transport == Model.Transport.TCP)
                || d.methods.stream().anyMatch(e -> e.transport == Model.Transport.TCP)
                || d.fields.stream().anyMatch(e -> e.transport == Model.Transport.TCP);
    }

    private void platformModules() {
        Set<String> appIds = new HashSet<>();
        for (LogConfig lc : p.logConfigs) {
            String el = path("Log and Trace", lc);
            procRef(el, lc.processRef);
            if (lc.appId == null || lc.appId.isEmpty() || lc.appId.length() > 4) {
                err("CON-100", el, "DLT application id must be 1..4 characters");
            } else if (!appIds.add(lc.appId)) {
                err("CON-101", el, "DLT application id '" + lc.appId + "' already used");
            }
            if (lc.sinks.contains(LogSink.FILE) && lc.filePath.isEmpty()) {
                err("CON-102", el, "FILE sink needs a file path");
            }
        }
        for (PersistencyStorage s : p.storages) {
            String el = path("Persistency", s);
            procRef(el, s.processRef);
            if (s.maxSizeKb <= 0) {
                err("CON-110", el, "Storage size must be > 0");
            }
        }
        for (PhmSupervision s : p.supervisions) {
            String el = path("Platform Health Management", s);
            Optional<Process> pr = procRef(el, s.processRef);
            switch (s.kind) {
                case ALIVE:
                    if (s.referenceCycleMs <= 0 || s.expectedIndications <= 0) {
                        err("CON-120", el, "Alive supervision needs a reference cycle and expected indications");
                    }
                    if (s.minMargin > s.expectedIndications) {
                        err("CON-120", el, "Min margin larger than expected indications");
                    }
                    break;
                case DEADLINE:
                    if (s.deadlineMaxMs <= 0 || s.deadlineMinMs > s.deadlineMaxMs) {
                        err("CON-121", el, "Deadline supervision needs 0 <= min <= max, max > 0");
                    }
                    break;
                default:
                    break;
            }
            if (s.recoveryAction == Model.RecoveryAction.SWITCH_FG_STATE) {
                Optional<FunctionGroup> fg = pr.flatMap(x -> Project.find(p.machines, x.machineRef))
                        .flatMap(m -> Project.find(m.functionGroups, s.recoveryFunctionGroup));
                if (fg.isEmpty() || !fg.get().states.contains(s.recoveryState)) {
                    err("CON-122", el, "Recovery function group/state not defined on the process machine");
                }
            }
        }
        for (CryptoKeySlot k : p.keySlots) {
            procRef(path("Crypto Key Slots", k), k.processRef);
        }
        for (IamGrant g : p.grants) {
            String el = path("Identity and Access Management", g);
            procRef(el, g.processRef);
            boolean ok;
            switch (g.kind) {
                case CRYPTO_KEY:
                    ok = Project.find(p.keySlots, g.targetRef).isPresent();
                    break;
                case PERSISTENCY:
                    ok = Project.find(p.storages, g.targetRef).isPresent();
                    break;
                default:
                    ok = Project.find(p.instances, g.targetRef).isPresent();
            }
            if (!ok) {
                err("CON-130", el, "Grant target '" + g.targetRef + "' does not exist for " + g.kind);
            }
        }
    }

    private Optional<Process> procRef(String el, String ref) {
        Optional<Process> pr = Project.find(p.processes, ref);
        if (pr.isEmpty()) {
            err("CON-009", el, "Unresolved process '" + ref + "'");
        }
        return pr;
    }

    // ------------------------------------------------------------------ ISO 26262
    private void safety() {
        for (Process pr : p.processes) {
            Asil asil = p.processAsil(pr);
            if (asil == Asil.QM) {
                continue;
            }
            String el = path("Processes", pr);
            String a = "ASIL " + asil;
            if (p.supervisions.stream().noneMatch(s -> s.processRef.equals(pr.name))) {
                add("FS-001", Severity.ERROR, Domain.SAFETY, el, a + " process has no Platform Health "
                        + "Management supervision (ISO 26262-6 7.4.12, error detection)",
                        "Add alive supervision 100 ms with RESTART_PROCESS", () -> {
                            PhmSupervision s = new PhmSupervision(pr.name + "_Alive");
                            s.processRef = pr.name;
                            p.supervisions.add(s);
                        });
            }
            if (pr.schedulingPolicy == SchedPolicy.SCHED_OTHER) {
                add("FS-002", Severity.WARNING, Domain.SAFETY, el, a + " process uses SCHED_OTHER; timing "
                        + "is not deterministic (freedom from interference in time)");
            }
            if (pr.memoryLimitKb == 0) {
                add("FS-003", Severity.WARNING, Domain.SAFETY, el, a + " process has no memory limit "
                        + "(freedom from interference in memory, resource budget)");
            }
            if (!pr.reportsExecutionState) {
                add("FS-004", Severity.ERROR, Domain.SAFETY, el, a + " process must report its execution "
                        + "state so Execution Management can detect start-up failures",
                        "Enable execution state reporting", () -> pr.reportsExecutionState = true);
            }
            if (asil.atLeast(Asil.C) && pr.coreAffinity.isEmpty()) {
                add("FS-005", Severity.WARNING, Domain.SAFETY, el, a + " process is not pinned to cores; "
                        + "consider core partitioning against QM processes");
            }
        }
        for (ServiceInstance si : p.instances) {
            Optional<ServiceInterface> sif = p.instanceInterface(si);
            if (sif.isEmpty()) {
                continue;
            }
            Asil asil = sif.get().asil;
            Asil procAsil = Project.find(p.processes, si.processRef).map(p::processAsil).orElse(Asil.QM);
            if (procAsil.ordinal() > asil.ordinal()) {
                asil = procAsil;
            }
            String el = path("Service Instances", si);
            if (asil.atLeast(Asil.B) && si.e2eProfile == E2EProfile.NONE) {
                add("FS-010", Severity.ERROR, Domain.SAFETY, el, "ASIL " + asil + " communication without "
                        + "E2E protection (ISO 26262-6 7.4.9; AUTOSAR E2E)",
                        "Apply E2E PROFILE_04", () -> si.e2eProfile = E2EProfile.PROFILE_04);
            }
        }
        // A QM provider cannot deliver data used by an ASIL consumer without decomposition.
        for (ServiceInstance req : p.instances) {
            if (req.kind != PortKind.REQUIRED) {
                continue;
            }
            Asil need = Project.find(p.processes, req.processRef).map(p::processAsil).orElse(Asil.QM);
            for (ServiceInstance prov : p.instances) {
                if (prov.kind == PortKind.PROVIDED && prov.deploymentRef.equals(req.deploymentRef)
                        && prov.instanceId == req.instanceId) {
                    Asil have = Project.find(p.processes, prov.processRef).map(p::processAsil).orElse(Asil.QM);
                    if (have.ordinal() < need.ordinal()) {
                        add("FS-011", Severity.ERROR, Domain.SAFETY, path("Service Instances", req),
                                "ASIL " + need + " consumer depends on ASIL " + have + " provider '" + prov.name
                                        + "' (ASIL decomposition or plausibility check required)");
                    }
                }
            }
        }
        for (PersistencyStorage s : p.storages) {
            Asil asil = Project.find(p.processes, s.processRef).map(p::processAsil).orElse(Asil.QM);
            if (s.holdsSafetyData && asil.atLeast(Asil.B) && s.redundancy == Redundancy.NONE) {
                add("FS-020", Severity.ERROR, Domain.SAFETY, path("Persistency", s), "Safety-relevant "
                        + "data stored without redundancy (data corruption detection)",
                        "Use CRC redundancy", () -> s.redundancy = Redundancy.CRC);
            }
        }
        for (PhmSupervision s : p.supervisions) {
            if (s.recoveryAction == Model.RecoveryAction.NONE) {
                Asil asil = Project.find(p.processes, s.processRef).map(p::processAsil).orElse(Asil.QM);
                if (asil != Asil.QM) {
                    add("FS-021", Severity.ERROR, Domain.SAFETY, path("Platform Health Management", s),
                            "Supervision of ASIL " + asil + " process has no recovery action (safe state)");
                }
            }
        }
    }

    // ------------------------------------------------------------------ ISO/SAE 21434
    private void security() {
        for (ServiceInstance si : p.instances) {
            String el = path("Service Instances", si);
            if (si.crossesTrustBoundary && si.secureChannel == SecureChannel.NONE) {
                Optional<SomeipDeployment> d = Project.find(p.deployments, si.deploymentRef);
                SecureChannel ch = d.map(Validator::needsTcp).orElse(true) ? SecureChannel.TLS : SecureChannel.DTLS;
                add("CS-001", Severity.ERROR, Domain.SECURITY, el, "Communication crosses a trust boundary "
                        + "without a secure channel (ISO/SAE 21434 RQ-08, CAL per TARA)",
                        "Protect with " + ch, () -> si.secureChannel = ch);
            }
            if (si.kind == PortKind.PROVIDED) {
                GrantKind need = GrantKind.COM_OFFER;
                if (p.grants.stream().noneMatch(g -> g.kind == need && g.processRef.equals(si.processRef)
                        && g.targetRef.equals(si.name))) {
                    add("CS-002", Severity.ERROR, Domain.SECURITY, el, "Process '" + si.processRef
                            + "' offers this instance without an IAM grant (least privilege)",
                            "Add COM_OFFER grant", () -> addGrant(si.processRef, GrantKind.COM_OFFER, si.name));
                }
            } else if (p.grants.stream().noneMatch(g -> g.kind == GrantKind.COM_FIND
                    && g.processRef.equals(si.processRef) && g.targetRef.equals(si.name))) {
                add("CS-002", Severity.ERROR, Domain.SECURITY, el, "Process '" + si.processRef
                        + "' uses this instance without an IAM grant (least privilege)",
                        "Add COM_FIND grant", () -> addGrant(si.processRef, GrantKind.COM_FIND, si.name));
            }
        }
        for (Process pr : p.processes) {
            if (pr.uid == 0 || pr.gid == 0) {
                add("CS-003", Severity.ERROR, Domain.SECURITY, path("Processes", pr),
                        "Process runs as root (uid/gid 0); violates least privilege");
            }
        }
        for (CryptoKeySlot k : p.keySlots) {
            String el = path("Crypto Key Slots", k);
            if (k.exportable) {
                add("CS-010", Severity.ERROR, Domain.SECURITY, el, "Key material is exportable",
                        "Make key non-exportable", () -> k.exportable = false);
            }
            if (!k.hardwareBacked) {
                add("CS-011", Severity.WARNING, Domain.SECURITY, el, "Key is not stored in an HSM/TEE");
            }
            String alg = k.algorithm.toUpperCase();
            int min = alg.startsWith("RSA") ? 3072 : alg.startsWith("EC") ? 256 : 128;
            if (k.keyLengthBits < min) {
                add("CS-012", Severity.ERROR, Domain.SECURITY, el, "Key length " + k.keyLengthBits
                        + " bit below " + min + " bit minimum for " + k.algorithm);
            }
            if (alg.contains("MD5") || alg.contains("SHA1") || alg.contains("DES") || alg.contains("ECB")) {
                add("CS-013", Severity.ERROR, Domain.SECURITY, el, "Deprecated algorithm " + k.algorithm);
            }
            if (p.grants.stream().noneMatch(g -> g.kind == GrantKind.CRYPTO_KEY && g.targetRef.equals(k.name)
                    && g.processRef.equals(k.processRef))) {
                add("CS-014", Severity.ERROR, Domain.SECURITY, el, "Owning process has no CRYPTO_KEY grant",
                        "Add CRYPTO_KEY grant", () -> addGrant(k.processRef, GrantKind.CRYPTO_KEY, k.name));
            }
        }
        for (PersistencyStorage s : p.storages) {
            if (s.holdsConfidentialData && !s.encrypted) {
                add("CS-020", Severity.ERROR, Domain.SECURITY, path("Persistency", s),
                        "Confidential data stored unencrypted", "Encrypt storage", () -> s.encrypted = true);
            }
        }
        for (LogConfig lc : p.logConfigs) {
            if (lc.sinks.contains(LogSink.REMOTE) && lc.defaultLevel.ordinal() >= LogLevel.DEBUG.ordinal()) {
                add("CS-030", Severity.WARNING, Domain.SECURITY, path("Log and Trace", lc),
                        "DEBUG/VERBOSE logging to a remote sink may leak sensitive data in production");
            }
        }
        boolean anyBoundary = p.instances.stream().anyMatch(si -> si.crossesTrustBoundary);
        for (Machine m : p.machines) {
            if (anyBoundary && !m.trustedPlatform) {
                add("CS-040", Severity.WARNING, Domain.SECURITY, path("Machines", m),
                        "External interfaces exist but no secure boot / trusted platform is declared");
            }
        }
    }

    private void addGrant(String proc, GrantKind kind, String target) {
        IamGrant g = new IamGrant(proc + "_" + kind + "_" + target);
        g.processRef = proc;
        g.kind = kind;
        g.targetRef = target;
        p.grants.add(g);
    }
}
