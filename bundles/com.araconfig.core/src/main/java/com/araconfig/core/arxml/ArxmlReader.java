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

    /**
     * Resource budget of an import. ARXML from suppliers is untrusted input,
     * so size, element count and nesting depth are checked by a streaming
     * pre-scan before any DOM is built.
     *
     * @param maxFileBytes largest single file
     * @param maxFiles     most files in one import
     * @param maxDepth     deepest element nesting
     * @param maxElements  most elements over all files
     * @param cancelled    polled between files and during the scan (GUI cancel button)
     */
    public record Limits(long maxFileBytes, int maxFiles, int maxDepth, long maxElements,
            java.util.function.BooleanSupplier cancelled) {

        /** Defaults, overridable with system properties {@code araconfig.import.*}. */
        public static Limits defaults() {
            return new Limits(Long.getLong("araconfig.import.maxFileBytes", 512L << 20),
                    Integer.getInteger("araconfig.import.maxFiles", 10_000),
                    Integer.getInteger("araconfig.import.maxDepth", 256),
                    Long.getLong("araconfig.import.maxElements", 20_000_000L), () -> false);
        }
    }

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
        return importFiles(Limits.defaults(), inputs);
    }

    /** As {@link #importFiles(Path...)} with an explicit resource budget. */
    public static Import importFiles(Limits limits, Path... inputs) {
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
        if (files.size() > limits.maxFiles()) {
            throw new ArxmlException("Import limit exceeded: " + files.size() + " files (max " + limits.maxFiles() + ")");
        }
        long[] elements = {0L};
        List<Document> docs = new ArrayList<>();
        for (Path f : files) {
            if (limits.cancelled().getAsBoolean()) {
                throw new ArxmlException("Import cancelled");
            }
            try {
                long size = Files.size(f);
                if (size > limits.maxFileBytes()) {
                    throw new ArxmlException("Import limit exceeded: " + f + " is " + size + " bytes (max "
                            + limits.maxFileBytes() + ")");
                }
                try (InputStream in = Files.newInputStream(f)) {
                    scan(in, f, limits, elements);
                }
                try (InputStream in = Files.newInputStream(f)) {
                    docs.add(parse(in));
                }
            } catch (IOException e) {
                throw new ArxmlException("Cannot read " + f + ": " + e.getMessage(), e);
            } catch (ArxmlException e) {
                throw e.getMessage().startsWith("Invalid ARXML") ? new ArxmlException(f + ": " + e.getMessage(), e) : e;
            }
        }
        Project project = new Project();
        ArxmlReader r = new ArxmlReader(project);
        r.index(docs);
        boolean first = true;
        for (Document d : docs) {
            r.merge(d, first);
            first = false;
        }
        return new Import(project, List.copyOf(r.warnings), List.copyOf(files));
    }

    public static Project read(InputStream in) {
        Project project = new Project();
        Document doc = parse(in);
        ArxmlReader r = new ArxmlReader(project);
        r.index(List.of(doc));
        r.merge(doc, true);
        return project;
    }

    /** Streaming pre-scan: enforces depth and element budgets without building a tree. */
    private static void scan(InputStream in, Path f, Limits limits, long[] elements) {
        javax.xml.stream.XMLInputFactory xf = javax.xml.stream.XMLInputFactory.newFactory();
        xf.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
        xf.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        javax.xml.stream.XMLStreamReader x = null;
        try {
            x = xf.createXMLStreamReader(in);
            int depth = 0;
            while (x.hasNext()) {
                int ev = x.next();
                if (ev == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    elements[0]++;
                    if (depth > limits.maxDepth()) {
                        throw new ArxmlException("Import limit exceeded: " + f + " nests deeper than "
                                + limits.maxDepth() + " elements");
                    }
                    if (elements[0] > limits.maxElements()) {
                        throw new ArxmlException("Import limit exceeded: more than " + limits.maxElements()
                                + " elements");
                    }
                    if ((elements[0] & 0xFFFF) == 0 && limits.cancelled().getAsBoolean()) {
                        throw new ArxmlException("Import cancelled");
                    }
                } else if (ev == javax.xml.stream.XMLStreamConstants.END_ELEMENT) {
                    depth--;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ArxmlException("Invalid ARXML: " + e.getMessage(), e);
        } finally {
            if (x != null) {
                try {
                    x.close();
                } catch (javax.xml.stream.XMLStreamException ignored) {
                    // nothing to release beyond the stream, which the caller closes
                }
            }
        }
    }

    static Document parse(InputStream in) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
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

    /** Absolute AUTOSAR path to element, over all files of the import. */
    private final Map<String, Element> byPath = new HashMap<>();
    private final Map<Element, String> pathOf = new java.util.IdentityHashMap<>();
    private final java.util.Set<String> reportedRefs = new java.util.HashSet<>();

    /** Role elements whose XML tag differs from their meta-class (DEST) name. */
    private static final Map<String, String> ROLE_TYPES = Map.of(
            "NOTIFIER", "SOMEIP-EVENT-DEPLOYMENT", "GET", "SOMEIP-METHOD-DEPLOYMENT",
            "SET", "SOMEIP-METHOD-DEPLOYMENT");

    /**
     * Builds the path index of all documents and rejects element types whose
     * short-names would collide in the flat model ({@code /A/X} and {@code /B/X}).
     */
    void index(List<Document> docs) {
        for (Document d : docs) {
            indexChildren(d.getDocumentElement(), "");
        }
        Map<String, String> seen = new HashMap<>();
        for (Map.Entry<String, Element> e : byPath.entrySet()) {
            String tag = Sdg.local(e.getValue());
            if (!HANDLED.contains(tag) || !isPackageElement(e.getValue())) {
                continue;
            }
            if ("STD-CPP-IMPLEMENTATION-DATA-TYPE".equals(tag) && (sdg(e.getValue(), "StdType") != null
                    || Project.BUILTIN_TYPES.containsKey(typeName(name(e.getValue()))))) {
                continue; // built-in types: every file may carry its own copy; they are not imported
            }
            String key = tag + "|" + name(e.getValue());
            String other = seen.put(key, e.getKey());
            if (other != null && !other.equals(e.getKey())) {
                String a = other.compareTo(e.getKey()) < 0 ? other : e.getKey();
                String b = other.compareTo(e.getKey()) < 0 ? e.getKey() : other;
                throw new ArxmlException("Ambiguous short-name '" + name(e.getValue()) + "' for " + tag + ": " + a
                        + " and " + b + ". AraConfig needs unique short-names per element type; rename one.");
            }
        }
    }

    private static boolean isPackageElement(Element e) {
        Node parent = e.getParentNode();
        return parent instanceof Element && "ELEMENTS".equals(Sdg.local(parent));
    }

    private void indexChildren(Element e, String path) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) {
                continue;
            }
            Element c = (Element) n;
            String sn = txt(c, "SHORT-NAME", null);
            String childPath = path;
            if (sn != null && !"SDG-CAPTION".equals(Sdg.local(c))) {
                childPath = path + "/" + sn;
                Element prev = byPath.get(childPath);
                if (prev != null && !"AR-PACKAGE".equals(Sdg.local(c))) {
                    throw new ArxmlException("Element " + childPath + " is defined more than once");
                }
                if (prev == null) {
                    byPath.put(childPath, c);
                }
                pathOf.put(c, childPath);
            }
            indexChildren(c, childPath);
        }
    }

    /** Target element of a reference, or null when it is not in the imported files. */
    private Element target(Element parent, String tag) {
        Element r = child(parent, tag);
        if (r == null) {
            return null;
        }
        String path = r.getTextContent().trim();
        Element t = byPath.get(path);
        String dest = r.getAttribute("DEST");
        if (t == null) {
            if (!path.isEmpty() && reportedRefs.add(path)) {
                warnings.add("Unresolved reference " + path + (dest.isEmpty() ? "" : " (" + dest + ")")
                        + ": not in the imported files; matched by short-name '" + last(path) + "'");
            }
            return null;
        }
        String type = ROLE_TYPES.getOrDefault(Sdg.local(t), Sdg.local(t));
        if (!dest.isEmpty() && !dest.equals(type)) {
            throw new ArxmlException("Reference " + path + " has DEST=" + dest + " but points to a " + type);
        }
        return t;
    }

    /** Short-name of a reference target: from the resolved element, else the last path segment. */
    private String ref(Element parent, String tag) {
        Element t = target(parent, tag);
        return t != null ? name(t) : last(txt(parent, tag, ""));
    }

    /** Short-name of the nearest identifiable ancestor of a resolved element. */
    private static String ownerName(Element e) {
        for (Node n = e.getParentNode(); n instanceof Element; n = n.getParentNode()) {
            String sn = txt((Element) n, "SHORT-NAME", null);
            if (sn != null) {
                return sn;
            }
        }
        return "";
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
        String loc = rootEl.getAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "schemaLocation");
        String declaredRelease = null;
        if (loc != null && !loc.isBlank()) {
            String[] tokens = loc.trim().split("\\s+");
            String xsd = tokens[tokens.length - 1];
            xsd = xsd.substring(Math.max(xsd.lastIndexOf('/'), xsd.lastIndexOf('\\')) + 1);
            declaredRelease = SchemaValidator.releaseOfSchema(xsd);
            if (declaredRelease == null) {
                throw new ArxmlException("Unsupported AUTOSAR schema " + xsd + " (supported: "
                        + String.join(", ", Project.RELEASE_SCHEMAS.keySet()) + ")");
            }
            if (!first && !declaredRelease.equals(p.autosarRelease)) {
                warnings.add("Files of different AUTOSAR releases merged: " + p.autosarRelease + " and "
                        + declaredRelease + "; the project keeps " + p.autosarRelease);
            }
        } else if (first) {
            warnings.add("No xsi:schemaLocation; assuming AUTOSAR " + p.autosarRelease);
        }
        if (first && declaredRelease != null) {
            p.autosarRelease = declaredRelease;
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

    /**
     * Package elements AraConfig does not model are kept verbatim (whitespace-only
     * text removed) with their package path and written back on export.
     */
    private void unsupported(Document doc) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (Element els : all(doc, "ELEMENTS")) {
            Node pkg = els.getParentNode();
            String pkgPath = pkg instanceof Element ? pathOf.getOrDefault(pkg, "") : "";
            for (Node n = els.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (!(n instanceof Element) || HANDLED.contains(Sdg.local(n))) {
                    continue;
                }
                Element e = (Element) n;
                counts.merge(Sdg.local(e), 1, Integer::sum);
                String name = name(e);
                Model.ForeignElement fe = new Model.ForeignElement(name, Sdg.local(e), pkgPath, serialize(e));
                p.foreign.removeIf(x -> x.packagePath.equals(pkgPath) && x.name.equals(name) && x.tag.equals(fe.tag));
                p.foreign.add(fe);
            }
        }
        counts.forEach((tag, c) -> warnings.add(c + " " + tag + " element(s) not modelled by AraConfig: preserved "
                + "unchanged and written back on export (not editable or validated)"));
    }

    /** Element as XML text without declaration and without whitespace-only text nodes. */
    static String serialize(Element e) {
        Element copy = (Element) e.cloneNode(true);
        stripWhitespace(copy);
        try {
            javax.xml.transform.Transformer t = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(javax.xml.transform.OutputKeys.OMIT_XML_DECLARATION, "yes");
            t.setOutputProperty(javax.xml.transform.OutputKeys.INDENT, "no");
            java.io.StringWriter w = new java.io.StringWriter();
            t.transform(new javax.xml.transform.dom.DOMSource(copy), new javax.xml.transform.stream.StreamResult(w));
            return w.toString();
        } catch (javax.xml.transform.TransformerException ex) {
            throw new ArxmlException("Cannot preserve element " + name(e) + ": " + ex.getMessage(), ex);
        }
    }

    private static void stripWhitespace(Node n) {
        Node c = n.getFirstChild();
        while (c != null) {
            Node next = c.getNextSibling();
            if (c.getNodeType() == Node.TEXT_NODE && c.getTextContent().trim().isEmpty() && hasElementSibling(c)) {
                n.removeChild(c);
            } else if (c.getNodeType() == Node.COMMENT_NODE) {
                n.removeChild(c);
            } else {
                stripWhitespace(c);
            }
            c = next;
        }
    }

    private static boolean hasElementSibling(Node text) {
        for (Node s = text.getParentNode().getFirstChild(); s != null; s = s.getNextSibling()) {
            if (s instanceof Element) {
                return true;
            }
        }
        return false;
    }

    /** Remembers where an imported model object came from (for reference rewriting on export). */
    private void origin(Object model, Element e) {
        String path = pathOf.get(e);
        if (path != null) {
            p.importedPaths.put(model, path);
        }
    }

    private void dataTypes(Document doc) {
        for (Element e : all(doc, "STD-CPP-IMPLEMENTATION-DATA-TYPE")) {
            String n = name(e);
            if (sdg(e, "StdType") != null || Project.BUILTIN_TYPES.containsKey(typeName(n))) {
                continue;
            }
            DataType t = upsert(p.dataTypes, n, () -> new DataType(n));
            origin(t, e);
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
                StructMember m = new StructMember(name(se), typeName(ref(tr, "TYPE-REFERENCE-REF")));
                m.desc = desc(se);
                t.members.add(m);
            }
            Element ta = child(child(e, "TEMPLATE-ARGUMENTS"), "CPP-TEMPLATE-ARGUMENT");
            if (ta != null) {
                t.baseRef = typeName(ref(ta, "TEMPLATE-TYPE-REF"));
            } else if (child(e, "TYPE-REFERENCE-REF") != null) {
                t.baseRef = typeName(ref(e, "TYPE-REFERENCE-REF"));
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
            origin(si, e);
            si.desc = desc(e);
            si.namespace = namespace(e);
            si.majorVersion = num(e, "MAJOR-VERSION", 1);
            si.minorVersion = num(e, "MINOR-VERSION", 0);
            applySdg(e, "ServiceInterface", si);
            si.events.clear();
            for (Element v : kids(e, "EVENTS", "VARIABLE-DATA-PROTOTYPE")) {
                Event ev = new Event(name(v), typeName(ref(v, "TYPE-TREF")));
                origin(ev, v);
                ev.desc = desc(v);
                si.events.add(ev);
            }
            si.fields.clear();
            for (Element v : kids(e, "FIELDS", "FIELD")) {
                Field fl = new Field(name(v), typeName(ref(v, "TYPE-TREF")));
                origin(fl, v);
                fl.desc = desc(v);
                fl.hasGetter = bool(v, "HAS-GETTER", false);
                fl.hasSetter = bool(v, "HAS-SETTER", false);
                fl.hasNotifier = bool(v, "HAS-NOTIFIER", false);
                si.fields.add(fl);
            }
            si.methods.clear();
            for (Element v : kids(e, "METHODS", "CLIENT-SERVER-OPERATION")) {
                Method m = new Method(name(v));
                origin(m, v);
                m.desc = desc(v);
                m.fireAndForget = bool(v, "FIRE-AND-FORGET", false);
                for (Element a : kids(v, "ARGUMENTS", "ARGUMENT-DATA-PROTOTYPE")) {
                    Argument arg = new Argument(name(a), typeName(ref(a, "TYPE-TREF")),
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
            origin(c, e);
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

    private Port port(Element pe, PortKind kind, String refTag) {
        Port pt = new Port(name(pe), kind, ref(pe, refTag));
        origin(pt, pe);
        pt.desc = desc(pe);
        return pt;
    }

    private void executables(Document doc) {
        for (Element e : all(doc, "EXECUTABLE")) {
            String n = name(e);
            Executable x = upsert(p.executables, n, () -> new Executable(n));
            origin(x, e);
            x.desc = desc(e);
            applySdg(e, "Executable", x);
            Element rc = child(e, "ROOT-SW-COMPONENT-PROTOTYPE");
            if (rc != null) {
                x.rootComponentRef = ref(rc, "APPLICATION-TYPE-TREF");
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
            origin(m, e);
            m.desc = desc(e);
            applySdg(e, "Machine", m);
            m.functionGroups.clear();
            for (Element fp : kids(e, "FUNCTION-GROUPS", "MODE-DECLARATION-GROUP-PROTOTYPE")) {
                FunctionGroup fg = new FunctionGroup(name(fp));
                Element g = groups.get(ref(fp, "TYPE-TREF"));
                if (g != null) {
                    for (Element md : kids(g, "MODE-DECLARATIONS", "MODE-DECLARATION")) {
                        fg.states.add(name(md));
                    }
                    fg.initialState = ref(g, "INITIAL-MODE-REF");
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
            Element d = designs.get(ref(e, "MACHINE-DESIGN-REF"));
            for (Element c : kids(d, "COMMUNICATION-CONNECTORS", "ETHERNET-COMMUNICATION-CONNECTOR")) {
                String epArxml = ref(c, "UNICAST-NETWORK-ENDPOINT-REF");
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
            origin(pr, e);
            pr.desc = desc(e);
            applySdg(e, "Process", pr);
            pr.executableRef = ref(e, "EXECUTABLE-REF");
            pr.stateDependencies.clear();
            Map<String, StateDependency> byFg = new LinkedHashMap<>();
            for (Element sdc : kids(e, "STATE-DEPENDENT-STARTUP-CONFIGS", "STATE-DEPENDENT-STARTUP-CONFIG")) {
                for (Element ir : kids(sdc, "FUNCTION-GROUP-STATE-IREFS", "FUNCTION-GROUP-STATE-IREF")) {
                    String fg = ref(ir, "CONTEXT-MODE-DECLARATION-GROUP-PROTOTYPE-REF");
                    String st = ref(ir, "TARGET-MODE-DECLARATION-REF");
                    byFg.computeIfAbsent(fg, k -> new StateDependency(k)).states.add(st);
                }
                Element sc = startup.get(ref(sdc, "STARTUP-CONFIG-REF"));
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
            Project.find(p.processes, ref(mp, "PROCESS-REF"))
                    .ifPresent(pr -> pr.machineRef = ref(mp, "MACHINE-REF"));
        }
    }

    private static Transport transport(Element e) {
        return enumOf(Transport.class, txt(e, "TRANSPORT-PROTOCOL", "UDP"), Transport.UDP);
    }

    private void deployments(Document doc) {
        for (Element e : all(doc, "SOMEIP-SERVICE-INTERFACE-DEPLOYMENT")) {
            String n = name(e);
            SomeipDeployment d = upsert(p.deployments, n, () -> new SomeipDeployment(n));
            origin(d, e);
            d.desc = desc(e);
            d.interfaceRef = ref(e, "SERVICE-INTERFACE-REF");
            d.serviceId = num(e, "SERVICE-INTERFACE-ID", 0);
            d.events.clear();
            for (Element x : kids(e, "EVENT-DEPLOYMENTS", "SOMEIP-EVENT-DEPLOYMENT")) {
                d.events.add(new EventDeployment(ref(x, "EVENT-REF"), num(x, "EVENT-ID", 0), transport(x)));
            }
            d.methods.clear();
            for (Element x : kids(e, "METHOD-DEPLOYMENTS", "SOMEIP-METHOD-DEPLOYMENT")) {
                d.methods.add(new MethodDeployment(ref(x, "METHOD-REF"), num(x, "METHOD-ID", 0), transport(x)));
            }
            d.fields.clear();
            Map<String, String> notifierToField = new HashMap<>();
            for (Element x : kids(e, "FIELD-DEPLOYMENTS", "SOMEIP-FIELD-DEPLOYMENT")) {
                Element g = child(x, "GET");
                Element s = child(x, "SET");
                Element nt = child(x, "NOTIFIER");
                String field = ref(x, "FIELD-REF");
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
                origin(si, e);
                si.desc = desc(e);
                si.kind = prov ? PortKind.PROVIDED : PortKind.REQUIRED;
                applySdg(e, "ServiceInstance", si);
                si.deploymentRef = ref(e, "SERVICE-INTERFACE-DEPLOYMENT-REF");
                si.instanceId = num(e, prov ? "SERVICE-INSTANCE-ID" : "REQUIRED-SERVICE-INSTANCE-ID", 1);
            }
        }
        for (Element m : all(doc, "SERVICE-INSTANCE-TO-PORT-PROTOTYPE-MAPPING")) {
            Project.find(p.instances, ref(m, "SERVICE-INSTANCE-REF")).ifPresent(si -> {
                si.processRef = ref(m, "PROCESS-REF");
                Element ir = child(m, "PORT-PROTOTYPE-IREF");
                Element port = target(ir, "TARGET-PORT-PROTOTYPE-REF");
                if (port != null) {
                    si.portRef = ownerName(port) + "." + name(port);
                } else {
                    String[] segs = txt(ir, "TARGET-PORT-PROTOTYPE-REF", "").split("/");
                    if (segs.length >= 2) {
                        si.portRef = segs[segs.length - 2] + "." + segs[segs.length - 1];
                    }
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
