package com.araconfig.core.arxml;

import com.araconfig.core.model.Model;
import com.araconfig.core.model.Model.Argument;
import com.araconfig.core.model.Model.CryptoKeySlot;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.Direction;
import com.araconfig.core.model.Model.Enumerator;
import com.araconfig.core.model.Model.Event;
import com.araconfig.core.model.Model.EventDeployment;
import com.araconfig.core.model.Model.EventGroup;
import com.araconfig.core.model.Model.Executable;
import com.araconfig.core.model.Model.Field;
import com.araconfig.core.model.Model.FieldDeployment;
import com.araconfig.core.model.Model.FunctionGroup;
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
import com.araconfig.core.model.Model.SchedPolicy;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Model.SomeipDeployment;
import com.araconfig.core.model.Model.StateDependency;
import com.araconfig.core.model.Model.StructMember;
import com.araconfig.core.model.Model.SwComponent;
import com.araconfig.core.model.Model.Transport;
import com.araconfig.core.model.Model.TypeCategory;
import com.araconfig.core.model.Project;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Reads AUTOSAR ARXML into a {@link Project}.
 *
 * <p>Reads files written by {@link ArxmlWriter} without loss, and reads the
 * standard elements of ARXML written by other tools (service interfaces,
 * C++ implementation data types, adaptive components, executables, machines,
 * processes, SOME/IP deployments and instances). References are resolved by
 * their last path segment, so the package layout of the source tool does not
 * matter. Several files can be merged into one project.
 *
 * <p>The parser refuses DTDs and external entities (XXE protection): ARXML
 * from suppliers is untrusted input.
 */
public final class ArxmlReader {

    private static final Map<String, String> TYPE_ALIASES = new HashMap<>();

    static {
        String[][] a = {
            {"uint8_t", "uint8"}, {"uint16_t", "uint16"}, {"uint32_t", "uint32"}, {"uint64_t", "uint64"},
            {"int8_t", "int8"}, {"int16_t", "int16"}, {"int32_t", "int32"}, {"int64_t", "int64"},
            {"float", "float32"}, {"double", "float64"}, {"boolean", "bool"}, {"String", "string"},
            {"std_string", "string"}, {"UInt8", "uint8"}, {"UInt16", "uint16"}, {"UInt32", "uint32"},
            {"UInt64", "uint64"}, {"SInt8", "int8"}, {"SInt16", "int16"}, {"SInt32", "int32"},
            {"SInt64", "int64"}, {"Float32", "float32"}, {"Float64", "float64"}, {"Boolean", "bool"},
        };
        for (String[] x : a) {
            TYPE_ALIASES.put(x[0], x[1]);
        }
    }

    private final Project p;
    private final List<String> warnings = new ArrayList<>();

    private ArxmlReader(Project project) {
        this.p = project;
    }

    /** Elements AraConfig models; anything else found in ELEMENTS is reported as not imported. */
    private static final java.util.Set<String> HANDLED = java.util.Set.of(
            "STD-CPP-IMPLEMENTATION-DATA-TYPE", "SERVICE-INTERFACE", "ADAPTIVE-APPLICATION-SW-COMPONENT-TYPE",
            "EXECUTABLE", "MODE-DECLARATION-GROUP", "MACHINE", "MACHINE-DESIGN", "ETHERNET-CLUSTER",
            "NETWORK-ENDPOINT", "STARTUP-CONFIG-SET", "STARTUP-CONFIG", "PROCESS-TO-MACHINE-MAPPING-SET", "PROCESS",
            "SOMEIP-SERVICE-INTERFACE-DEPLOYMENT", "PROVIDED-SOMEIP-SERVICE-INSTANCE",
            "REQUIRED-SOMEIP-SERVICE-INSTANCE", "SERVICE-INSTANCE-TO-PORT-PROTOTYPE-MAPPING");

    /** Result of an import: the project and everything that was not imported cleanly. */
    public record Import(Project project, List<String> warnings, List<Path> files) {
    }

    /** Reads one or more ARXML files into a new project. */
    public static Project read(Path... files) {
        return importFiles(files).project();
    }

    /**
     * Reads ARXML files and/or project folders (all {@code *.arxml} below a
     * folder, in sorted order) into one project, collecting import warnings.
     */
    public static Import importFiles(Path... inputs) {
        List<Path> files = new ArrayList<>();
        for (Path in : inputs) {
            if (Files.isDirectory(in)) {
                try (java.util.stream.Stream<Path> s = Files.walk(in)) {
                    s.filter(f -> f.toString().toLowerCase(Locale.ROOT).endsWith(".arxml")).sorted()
                            .forEach(files::add);
                } catch (IOException e) {
                    throw new ArxmlException("Cannot list " + in + ": " + e.getMessage(), e);
                }
            } else {
                files.add(in);
            }
        }
        if (files.isEmpty()) {
            throw new ArxmlException("No ARXML files found in " + java.util.Arrays.toString(inputs));
        }
        Project project = new Project();
        ArxmlReader r = new ArxmlReader(project);
        boolean first = true;
        for (Path f : files) {
            try (InputStream in = Files.newInputStream(f)) {
                r.merge(parse(in), first);
            } catch (IOException e) {
                throw new ArxmlException("Cannot read " + f + ": " + e.getMessage(), e);
            }
            first = false;
        }
        return new Import(project, List.copyOf(r.warnings), List.copyOf(files));
    }

    public static Project read(InputStream in) {
        Project project = new Project();
        new ArxmlReader(project).merge(parse(in), true);
        return project;
    }

    static Document parse(InputStream in) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            return b.parse(in);
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new ArxmlException("Invalid ARXML: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ helpers
    private static List<Element> all(Node scope, String tag) {
        List<Element> out = new ArrayList<>();
        NodeList nl = scope instanceof Document ? ((Document) scope).getElementsByTagNameNS("*", tag)
                : ((Element) scope).getElementsByTagNameNS("*", tag);
        for (int i = 0; i < nl.getLength(); i++) {
            out.add((Element) nl.item(i));
        }
        return out;
    }

    private static Element child(Element parent, String tag) {
        List<Element> c = Sdg.children(parent, tag);
        return c.isEmpty() ? null : c.get(0);
    }

    private static List<Element> kids(Element parent, String container, String tag) {
        return Sdg.children(child(parent, container), tag);
    }

    private static String txt(Element parent, String tag, String dflt) {
        Element c = child(parent, tag);
        return c == null ? dflt : c.getTextContent().trim();
    }

    private static int num(Element parent, String tag, int dflt) {
        String s = txt(parent, tag, null);
        if (s == null || s.isEmpty()) {
            return dflt;
        }
        try {
            return Integer.decode(s);
        } catch (NumberFormatException e) {
            throw new ArxmlException("Element " + tag + " of '" + name(parent) + "' is not a number: " + s);
        }
    }

    private static boolean bool(Element parent, String tag, boolean dflt) {
        String s = txt(parent, tag, null);
        return s == null ? dflt : "true".equalsIgnoreCase(s) || "1".equals(s);
    }

    private static String name(Element e) {
        return txt(e, "SHORT-NAME", "");
    }

    private static String desc(Element e) {
        Element d = child(e, "DESC");
        return d == null ? "" : d.getTextContent().trim();
    }

    private static String last(String path) {
        if (path == null) {
            return "";
        }
        String s = path.trim();
        return s.substring(s.lastIndexOf('/') + 1);
    }

    private static String refLast(Element parent, String tag) {
        return last(txt(parent, tag, ""));
    }

    private static String typeName(String raw) {
        return TYPE_ALIASES.getOrDefault(raw, raw);
    }

    private static String packageOf(Element e) {
        for (Node n = e.getParentNode(); n instanceof Element; n = n.getParentNode()) {
            if ("AR-PACKAGE".equals(Sdg.local(n))) {
                return name((Element) n);
            }
        }
        return "";
    }

    /** {@code ADMIN-DATA/SDGS/SDG[@GID=AraConfig.kind]} of an element, or null. */
    private static Element sdg(Element e, String kind) {
        for (Element s : kids(child(e, "ADMIN-DATA"), "SDGS", "SDG")) {
            if ((Sdg.GID_PREFIX + "." + kind).equals(s.getAttribute("GID"))) {
                return s;
            }
        }
        return null;
    }

    private static void applySdg(Element e, String kind, Object target) {
        Element s = sdg(e, kind);
        if (s != null) {
            Sdg.read(s, target);
        }
    }

    private static List<String> sdValues(Element sdg, String gid) {
        List<String> out = new ArrayList<>();
        for (Element sd : Sdg.children(sdg, "SD")) {
            if (gid.equals(sd.getAttribute("GID"))) {
                out.add(sd.getTextContent().trim());
            }
        }
        return out;
    }

    private static String namespace(Element e) {
        List<String> parts = new ArrayList<>();
        for (Element sp : kids(e, "NAMESPACES", "SYMBOL-PROPS")) {
            parts.add(txt(sp, "SYMBOL", name(sp)));
        }
        return String.join("::", parts);
    }

    private static <T extends Model.Element> T upsert(List<T> list, String name, Supplier<T> make) {
        for (T t : list) {
            if (t.name.equals(name)) {
                return t;
            }
        }
        T t = make.get();
        list.add(t);
        return t;
    }

    private static <E extends Enum<E>> E enumOf(Class<E> c, String s, E dflt) {
        if (s == null || s.isEmpty()) {
            return dflt;
        }
        String norm = s.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (E e : c.getEnumConstants()) {
            if (e.name().equals(norm) || e.name().endsWith(norm)) {
                return e;
            }
        }
        return dflt;
    }

    // ------------------------------------------------------------------ merge
    private void merge(Document doc, boolean first) {
        Element rootEl = doc.getDocumentElement();
        if (rootEl == null || !"AUTOSAR".equals(Sdg.local(rootEl))) {
            throw new ArxmlException("Not an ARXML file (root element must be AUTOSAR)");
        }
        if (first) {
            List<Element> pk = Sdg.children(child(rootEl, "AR-PACKAGES"), "AR-PACKAGE");
            if (!pk.isEmpty()) {
                p.packageRoot = name(pk.get(0));
                Element proj = sdg(pk.get(0), "Project");
                if (proj != null) {
                    sdValues(proj, "name").forEach(v -> p.name = v);
                    sdValues(proj, "autosarRelease").forEach(v -> p.autosarRelease = v);
                } else {
                    p.name = p.packageRoot;
                }
            }
        }
        unsupported(doc);
        dataTypes(doc);
        interfaces(doc);
        components(doc);
        executables(doc);
        machines(doc);
        processes(doc);
        deployments(doc);
        instances(doc);
        platform(doc);
    }

    private void unsupported(Document doc) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (Element els : all(doc, "ELEMENTS")) {
            for (Node n = els.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element && !HANDLED.contains(Sdg.local(n))) {
                    counts.merge(Sdg.local(n), 1, Integer::sum);
                }
            }
        }
        counts.forEach((tag, c) -> warnings.add(c + " " + tag + " element(s) not supported by AraConfig "
                + "and not imported (they will be missing from exported ARXML)"));
    }

    private void dataTypes(Document doc) {
        for (Element e : all(doc, "STD-CPP-IMPLEMENTATION-DATA-TYPE")) {
            String n = name(e);
            if (sdg(e, "StdType") != null || Project.BUILTIN_TYPES.containsKey(typeName(n))) {
                continue;
            }
            DataType t = upsert(p.dataTypes, n, () -> new DataType(n));
            t.desc = desc(e);
            t.namespace = namespace(e);
            String cat = txt(e, "CATEGORY", "TYPE_REFERENCE");
            switch (cat) {
                case "STRUCTURE":
                    t.category = TypeCategory.STRUCT;
                    break;
                case "VECTOR":
                    t.category = TypeCategory.VECTOR;
                    break;
                case "ARRAY":
                    t.category = TypeCategory.ARRAY;
                    break;
                default:
                    t.category = TypeCategory.ALIAS;
            }
            t.arraySize = num(e, "ARRAY-SIZE", 0);
            t.members.clear();
            for (Element se : kids(e, "SUB-ELEMENTS", "CPP-IMPLEMENTATION-DATA-TYPE-ELEMENT")) {
                Element tr = child(se, "TYPE-REFERENCE");
                StructMember m = new StructMember(name(se), typeName(refLast(tr, "TYPE-REFERENCE-REF")));
                m.desc = desc(se);
                t.members.add(m);
            }
            Element ta = child(child(e, "TEMPLATE-ARGUMENTS"), "CPP-TEMPLATE-ARGUMENT");
            if (ta != null) {
                t.baseRef = typeName(refLast(ta, "TEMPLATE-TYPE-REF"));
            } else if (child(e, "TYPE-REFERENCE-REF") != null) {
                t.baseRef = typeName(refLast(e, "TYPE-REFERENCE-REF"));
            }
            Element s = sdg(e, "DataType");
            if (s != null) {
                sdValues(s, "category").forEach(v -> t.category = TypeCategory.valueOf(v));
                t.enumerators.clear();
                for (String en : sdValues(s, "enumerator")) {
                    int i = en.indexOf('=');
                    t.enumerators.add(new Enumerator(en.substring(0, i), Long.decode(en.substring(i + 1))));
                }
            }
        }
    }

    private void interfaces(Document doc) {
        for (Element e : all(doc, "SERVICE-INTERFACE")) {
            String n = name(e);
            ServiceInterface si = upsert(p.serviceInterfaces, n, () -> new ServiceInterface(n));
            si.desc = desc(e);
            si.namespace = namespace(e);
            si.majorVersion = num(e, "MAJOR-VERSION", 1);
            si.minorVersion = num(e, "MINOR-VERSION", 0);
            applySdg(e, "ServiceInterface", si);
            si.events.clear();
            for (Element v : kids(e, "EVENTS", "VARIABLE-DATA-PROTOTYPE")) {
                Event ev = new Event(name(v), typeName(refLast(v, "TYPE-TREF")));
                ev.desc = desc(v);
                si.events.add(ev);
            }
            si.fields.clear();
            for (Element v : kids(e, "FIELDS", "FIELD")) {
                Field fl = new Field(name(v), typeName(refLast(v, "TYPE-TREF")));
                fl.desc = desc(v);
                fl.hasGetter = bool(v, "HAS-GETTER", false);
                fl.hasSetter = bool(v, "HAS-SETTER", false);
                fl.hasNotifier = bool(v, "HAS-NOTIFIER", false);
                si.fields.add(fl);
            }
            si.methods.clear();
            for (Element v : kids(e, "METHODS", "CLIENT-SERVER-OPERATION")) {
                Method m = new Method(name(v));
                m.desc = desc(v);
                m.fireAndForget = bool(v, "FIRE-AND-FORGET", false);
                for (Element a : kids(v, "ARGUMENTS", "ARGUMENT-DATA-PROTOTYPE")) {
                    Argument arg = new Argument(name(a), typeName(refLast(a, "TYPE-TREF")),
                            enumOf(Direction.class, txt(a, "DIRECTION", "IN"), Direction.IN));
                    arg.desc = desc(a);
                    m.arguments.add(arg);
                }
                si.methods.add(m);
            }
        }
    }

    private void components(Document doc) {
        for (Element e : all(doc, "ADAPTIVE-APPLICATION-SW-COMPONENT-TYPE")) {
            String n = name(e);
            SwComponent c = upsert(p.components, n, () -> new SwComponent(n));
            c.desc = desc(e);
            applySdg(e, "SwComponent", c);
            c.ports.clear();
            Element ports = child(e, "PORTS");
            for (Node node = ports == null ? null : ports.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element)) {
                    continue;
                }
                Element pe = (Element) node;
                switch (Sdg.local(pe)) {
                    case "P-PORT-PROTOTYPE":
                        c.ports.add(port(pe, PortKind.PROVIDED, "PROVIDED-INTERFACE-TREF"));
                        break;
                    case "R-PORT-PROTOTYPE":
                        c.ports.add(port(pe, PortKind.REQUIRED, "REQUIRED-INTERFACE-TREF"));
                        break;
                    case "PR-PORT-PROTOTYPE":
                        warnings.add("PR-PORT-PROTOTYPE '" + name(pe) + "' of " + n + " imported as provided port");
                        c.ports.add(port(pe, PortKind.PROVIDED, "PROVIDED-REQUIRED-INTERFACE-TREF"));
                        break;
                    default:
                        break;
                }
            }
        }
    }

    private static Port port(Element pe, PortKind kind, String refTag) {
        Port pt = new Port(name(pe), kind, refLast(pe, refTag));
        pt.desc = desc(pe);
        return pt;
    }

    private void executables(Document doc) {
        for (Element e : all(doc, "EXECUTABLE")) {
            String n = name(e);
            Executable x = upsert(p.executables, n, () -> new Executable(n));
            x.desc = desc(e);
            applySdg(e, "Executable", x);
            Element rc = child(e, "ROOT-SW-COMPONENT-PROTOTYPE");
            if (rc != null) {
                x.rootComponentRef = refLast(rc, "APPLICATION-TYPE-TREF");
            }
        }
    }

    private void machines(Document doc) {
        Map<String, Element> groups = new HashMap<>();
        for (Element g : all(doc, "MODE-DECLARATION-GROUP")) {
            groups.put(name(g), g);
        }
        for (Element e : all(doc, "MACHINE")) {
            String n = name(e);
            Machine m = upsert(p.machines, n, () -> new Machine(n));
            m.desc = desc(e);
            applySdg(e, "Machine", m);
            m.functionGroups.clear();
            for (Element fp : kids(e, "FUNCTION-GROUPS", "MODE-DECLARATION-GROUP-PROTOTYPE")) {
                FunctionGroup fg = new FunctionGroup(name(fp));
                Element g = groups.get(refLast(fp, "TYPE-TREF"));
                if (g != null) {
                    for (Element md : kids(g, "MODE-DECLARATIONS", "MODE-DECLARATION")) {
                        fg.states.add(name(md));
                    }
                    fg.initialState = refLast(g, "INITIAL-MODE-REF");
                    fg.desc = desc(g);
                } else {
                    warnings.add("Mode declaration group of function group " + fg.name + " not found");
                }
                m.functionGroups.add(fg);
            }
        }
        Map<String, Element> endpoints = new HashMap<>();
        for (Element e : all(doc, "NETWORK-ENDPOINT")) {
            endpoints.put(name(e), e);
        }
        Map<String, Element> designs = new HashMap<>();
        for (Element d : all(doc, "MACHINE-DESIGN")) {
            designs.put(name(d), d);
        }
        java.util.Set<String> assigned = new java.util.HashSet<>();
        for (Element e : all(doc, "MACHINE")) {
            Machine m = Project.find(p.machines, name(e)).orElseThrow();
            Element d = designs.get(refLast(e, "MACHINE-DESIGN-REF"));
            for (Element c : kids(d, "COMMUNICATION-CONNECTORS", "ETHERNET-COMMUNICATION-CONNECTOR")) {
                String epArxml = refLast(c, "UNICAST-NETWORK-ENDPOINT-REF");
                Element ne = endpoints.get(epArxml);
                if (ne == null) {
                    warnings.add("Machine " + m.name + ": network endpoint '" + epArxml + "' not found");
                    continue;
                }
                assigned.add(epArxml);
                readEndpoint(m, name(c), ne);
            }
        }
        // AraConfig 0.1.0 layout: endpoints in a package named Endpoints_<machine>.
        for (Element e : endpoints.values()) {
            if (assigned.contains(name(e))) {
                continue;
            }
            String pkg = packageOf(e);
            String mname = pkg.startsWith("Endpoints_") ? pkg.substring("Endpoints_".length())
                    : p.machines.size() == 1 ? p.machines.get(0).name : null;
            Machine m = Project.find(p.machines, mname).orElse(null);
            if (m == null) {
                warnings.add("Network endpoint " + name(e) + " is not connected to any machine; ignored");
                continue;
            }
            readEndpoint(m, name(e), e);
        }
    }

    private void readEndpoint(Machine m, String modelName, Element e) {
        String n = modelName;
        NetworkEndpoint ep = upsert(m.endpoints, n, () -> new NetworkEndpoint(n));
        ep.desc = desc(e);
        applySdg(e, "NetworkEndpoint", ep);
        Element ip = child(child(e, "NETWORK-ENDPOINT-ADDRESSES"), "IPV-4-CONFIGURATION");
        if (ip != null) {
            ep.ipAddress = txt(ip, "IPV-4-ADDRESS", ep.ipAddress);
            ep.netmask = txt(ip, "NETWORK-MASK", ep.netmask);
        }
    }

    private void processes(Document doc) {
        Map<String, Element> startup = new HashMap<>();
        for (Element sc : all(doc, "STARTUP-CONFIG")) {
            startup.put(name(sc), sc);
        }
        for (Element e : all(doc, "PROCESS")) {
            String n = name(e);
            Process pr = upsert(p.processes, n, () -> new Process(n));
            pr.desc = desc(e);
            applySdg(e, "Process", pr);
            pr.executableRef = refLast(e, "EXECUTABLE-REF");
            pr.stateDependencies.clear();
            Map<String, StateDependency> byFg = new LinkedHashMap<>();
            for (Element sdc : kids(e, "STATE-DEPENDENT-STARTUP-CONFIGS", "STATE-DEPENDENT-STARTUP-CONFIG")) {
                for (Element ir : kids(sdc, "FUNCTION-GROUP-STATE-IREFS", "FUNCTION-GROUP-STATE-IREF")) {
                    String fg = refLast(ir, "CONTEXT-MODE-DECLARATION-GROUP-PROTOTYPE-REF");
                    String st = refLast(ir, "TARGET-MODE-DECLARATION-REF");
                    byFg.computeIfAbsent(fg, k -> new StateDependency(k)).states.add(st);
                }
                Element sc = startup.get(refLast(sdc, "STARTUP-CONFIG-REF"));
                if (sc != null) {
                    pr.schedulingPolicy = enumOf(SchedPolicy.class, txt(sc, "SCHEDULING-POLICY", null),
                            pr.schedulingPolicy);
                    pr.priority = num(sc, "SCHEDULING-PRIORITY", pr.priority);
                    pr.arguments.clear();
                    for (Element a : kids(sc, "PROCESS-ARGUMENTS", "PROCESS-ARGUMENT")) {
                        pr.arguments.add(txt(a, "ARGUMENT", ""));
                    }
                    pr.environment.clear();
                    for (Element t : kids(sc, "ENVIRONMENT-VARIABLES", "TAG-WITH-OPTIONAL-VALUE")) {
                        pr.environment.add(txt(t, "KEY", "") + "=" + txt(t, "VALUE", ""));
                    }
                }
            }
            pr.stateDependencies.addAll(byFg.values());
        }
        for (Element mp : all(doc, "PROCESS-TO-MACHINE-MAPPING")) {
            Project.find(p.processes, refLast(mp, "PROCESS-REF"))
                    .ifPresent(pr -> pr.machineRef = refLast(mp, "MACHINE-REF"));
        }
    }

    private static Transport transport(Element e) {
        return enumOf(Transport.class, txt(e, "TRANSPORT-PROTOCOL", "UDP"), Transport.UDP);
    }

    private void deployments(Document doc) {
        for (Element e : all(doc, "SOMEIP-SERVICE-INTERFACE-DEPLOYMENT")) {
            String n = name(e);
            SomeipDeployment d = upsert(p.deployments, n, () -> new SomeipDeployment(n));
            d.desc = desc(e);
            d.interfaceRef = refLast(e, "SERVICE-INTERFACE-REF");
            d.serviceId = num(e, "SERVICE-INTERFACE-ID", 0);
            d.events.clear();
            for (Element x : kids(e, "EVENT-DEPLOYMENTS", "SOMEIP-EVENT-DEPLOYMENT")) {
                d.events.add(new EventDeployment(refLast(x, "EVENT-REF"), num(x, "EVENT-ID", 0), transport(x)));
            }
            d.methods.clear();
            for (Element x : kids(e, "METHOD-DEPLOYMENTS", "SOMEIP-METHOD-DEPLOYMENT")) {
                d.methods.add(new MethodDeployment(refLast(x, "METHOD-REF"), num(x, "METHOD-ID", 0), transport(x)));
            }
            d.fields.clear();
            Map<String, String> notifierToField = new HashMap<>();
            for (Element x : kids(e, "FIELD-DEPLOYMENTS", "SOMEIP-FIELD-DEPLOYMENT")) {
                Element g = child(x, "GET");
                Element s = child(x, "SET");
                Element nt = child(x, "NOTIFIER");
                String field = refLast(x, "FIELD-REF");
                FieldDeployment fd = new FieldDeployment(field, g == null ? 0 : num(g, "METHOD-ID", 0),
                        s == null ? 0 : num(s, "METHOD-ID", 0), nt == null ? 0 : num(nt, "EVENT-ID", 0));
                Element any = g != null ? g : s != null ? s : nt;
                fd.transport = any == null ? Transport.TCP : transport(any);
                d.fields.add(fd);
                if (nt != null) {
                    notifierToField.put(name(nt), field);
                }
            }
            d.eventGroups.clear();
            for (Element x : kids(e, "EVENT-GROUPS", "SOMEIP-EVENT-GROUP")) {
                EventGroup eg = new EventGroup(name(x), num(x, "EVENT-GROUP-ID", 0));
                for (Element r : kids(x, "EVENT-REFS", "EVENT-REF")) {
                    String ev = last(r.getTextContent());
                    eg.events.add(notifierToField.getOrDefault(ev, ev));
                }
                d.eventGroups.add(eg);
            }
        }
    }

    private void instances(Document doc) {
        // Document order is kept so that a write/read/write round trip is byte-identical.
        for (Element e : all(doc, "*")) {
            String tag = Sdg.local(e);
            if (!"PROVIDED-SOMEIP-SERVICE-INSTANCE".equals(tag) && !"REQUIRED-SOMEIP-SERVICE-INSTANCE".equals(tag)) {
                continue;
            }
            boolean prov = tag.startsWith("PROVIDED");
            {
                String n = name(e);
                ServiceInstance si = upsert(p.instances, n, () -> new ServiceInstance(n));
                si.desc = desc(e);
                si.kind = prov ? PortKind.PROVIDED : PortKind.REQUIRED;
                applySdg(e, "ServiceInstance", si);
                si.deploymentRef = refLast(e, "SERVICE-INTERFACE-DEPLOYMENT-REF");
                si.instanceId = num(e, prov ? "SERVICE-INSTANCE-ID" : "REQUIRED-SERVICE-INSTANCE-ID", 1);
            }
        }
        for (Element m : all(doc, "SERVICE-INSTANCE-TO-PORT-PROTOTYPE-MAPPING")) {
            Project.find(p.instances, refLast(m, "SERVICE-INSTANCE-REF")).ifPresent(si -> {
                si.processRef = refLast(m, "PROCESS-REF");
                Element ir = child(m, "PORT-PROTOTYPE-IREF");
                String target = txt(ir, "TARGET-PORT-PROTOTYPE-REF", "");
                String[] segs = target.split("/");
                if (segs.length >= 2) {
                    si.portRef = segs[segs.length - 2] + "." + segs[segs.length - 1];
                }
            });
        }
    }

    private void platform(Document doc) {
        for (Element s : all(doc, "SDG")) {
            String gid = s.getAttribute("GID");
            if (!gid.startsWith(Sdg.GID_PREFIX + ".")) {
                continue;
            }
            Element cap = child(s, "SDG-CAPTION");
            if (cap == null) {
                continue;
            }
            String n = name(cap);
            Model.Element target;
            switch (gid.substring(Sdg.GID_PREFIX.length() + 1)) {
                case "LogConfig":
                    target = upsert(p.logConfigs, n, () -> new LogConfig(n));
                    break;
                case "PersistencyStorage":
                    target = upsert(p.storages, n, () -> new PersistencyStorage(n));
                    break;
                case "PhmSupervision":
                    target = upsert(p.supervisions, n, () -> new PhmSupervision(n));
                    break;
                case "CryptoKeySlot":
                    target = upsert(p.keySlots, n, () -> new CryptoKeySlot(n));
                    break;
                case "IamGrant":
                    target = upsert(p.grants, n, () -> new IamGrant(n));
                    break;
                default:
                    continue;
            }
            Sdg.read(s, target);
        }
    }
}
