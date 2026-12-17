package com.araconfig.core.arxml;

import com.araconfig.core.model.Model;
import com.araconfig.core.model.Model.Argument;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.Event;
import com.araconfig.core.model.Model.EventDeployment;
import com.araconfig.core.model.Model.EventGroup;
import com.araconfig.core.model.Model.Executable;
import com.araconfig.core.model.Model.Field;
import com.araconfig.core.model.Model.FieldDeployment;
import com.araconfig.core.model.Model.FunctionGroup;
import com.araconfig.core.model.Model.Machine;
import com.araconfig.core.model.Model.Method;
import com.araconfig.core.model.Model.MethodDeployment;
import com.araconfig.core.model.Model.NetworkEndpoint;
import com.araconfig.core.model.Model.Port;
import com.araconfig.core.model.Model.PortKind;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Model.SomeipDeployment;
import com.araconfig.core.model.Model.StateDependency;
import com.araconfig.core.model.Model.StructMember;
import com.araconfig.core.model.Model.SwComponent;
import com.araconfig.core.model.Project;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.OutputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/**
 * Writes a {@link Project} as AUTOSAR ARXML (schema r4.0, release selectable).
 *
 * <p>Package layout below the project root package:
 * {@code StdTypes, DataTypes, ServiceInterfaces, Components, Executables,
 * ModeDeclarationGroups, Machines, Endpoints_<machine>, StartupConfigs,
 * Processes, Deployments, ServiceInstances, PlatformModules}.
 */
public final class ArxmlWriter {

    public static final String NS = "http://autosar.org/schema/r4.0";
    private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";

    private final Project p;
    private final Document doc;
    private final String root;
    /** Path every model object is written at, for rewriting references of preserved elements. */
    private final java.util.Map<Object, String> written = new java.util.IdentityHashMap<>();

    private ArxmlWriter(Project project) {
        this.p = project;
        this.root = "/" + project.packageRoot;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            this.doc = f.newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new ArxmlException("XML parser unavailable", e);
        }
    }

    /**
     * Saves the project. The ARXML is fully serialised in memory first and then
     * written atomically: if serialisation or the write fails, an existing
     * {@code file} is left byte-identical.
     */
    public static void write(Project project, Path file) {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        write(project, buf);
        try {
            com.araconfig.core.io.SafeFiles.atomicWrite(file, buf.toByteArray());
        } catch (java.io.IOException e) {
            throw new ArxmlException("Cannot write " + file + ": " + e.getMessage(), e);
        }
    }

    /** Serialises the project to ARXML bytes (nothing is written to disk). */
    public static byte[] toBytes(Project project) {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        write(project, buf);
        return buf.toByteArray();
    }

    public static void write(Project project, OutputStream os) {
        ArxmlWriter w = new ArxmlWriter(project);
        try {
            w.build();
        } catch (ArxmlException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ArxmlException("Cannot serialise model: " + e, e);
        }
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.INDENT, "yes");
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            w.doc.setXmlStandalone(true);
            // Always LF: the JDK serialiser uses the platform line separator, which would make
            // the same model produce different bytes (and hashes) on Windows and Linux.
            java.io.StringWriter text = new java.io.StringWriter();
            t.transform(new DOMSource(w.doc), new StreamResult(text));
            os.write(text.toString().replace("\r\n", "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (TransformerException | java.io.IOException e) {
            throw new ArxmlException("Cannot serialise ARXML: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ DOM helpers
    private Element el(Element parent, String tag) {
        Element e = doc.createElementNS(NS, tag);
        parent.appendChild(e);
        return e;
    }

    private Element text(Element parent, String tag, Object value) {
        Element e = el(parent, tag);
        e.setTextContent(value instanceof Boolean ? value.toString() : String.valueOf(value));
        return e;
    }

    private void ref(Element parent, String tag, String dest, String path) {
        Element e = text(parent, tag, path);
        e.setAttribute("DEST", dest);
    }

    private Element identifiable(Element parent, String tag, String name, String desc) {
        Element e = el(parent, tag);
        text(e, "SHORT-NAME", name);
        if (desc != null && !desc.isEmpty()) {
            Element l2 = el(el(e, "DESC"), "L-2");
            l2.setAttribute("L", "EN");
            l2.setTextContent(desc);
        }
        return e;
    }

    /** Must be called right after {@link #identifiable} and CATEGORY. */
    private void admin(Element e, String kind, Object obj, String... standardFields) {
        Element sdg = el(el(el(e, "ADMIN-DATA"), "SDGS"), "SDG");
        sdg.setAttribute("GID", Sdg.GID_PREFIX + "." + kind);
        Sdg.write(doc, sdg, obj, Set.of(standardFields));
        if (!sdg.hasChildNodes()) {
            e.removeChild(sdg.getParentNode().getParentNode());
        }
    }

    private Element pkg(Element packages, String name) {
        Element pk = identifiable(packages, "AR-PACKAGE", name, null);
        return el(pk, "ELEMENTS");
    }

    private String typePath(String ref) {
        return Project.BUILTIN_TYPES.containsKey(ref) ? root + "/StdTypes/" + ref : root + "/DataTypes/" + ref;
    }

    // ------------------------------------------------------------------ build
    private void build() {
        Element ar = doc.createElementNS(NS, "AUTOSAR");
        ar.setAttributeNS(XSI, "xsi:schemaLocation",
                NS + " " + Project.RELEASE_SCHEMAS.getOrDefault(p.autosarRelease, "AUTOSAR_00051.xsd"));
        doc.appendChild(ar);
        Element top = el(ar, "AR-PACKAGES");
        Element rootPkg = identifiable(top, "AR-PACKAGE", p.packageRoot, null);
        Element rootAdmin = el(el(el(rootPkg, "ADMIN-DATA"), "SDGS"), "SDG");
        rootAdmin.setAttribute("GID", Sdg.GID_PREFIX + ".Project");
        Sdg.sd(doc, rootAdmin, "name", p.name);
        Sdg.sd(doc, rootAdmin, "autosarRelease", p.autosarRelease);
        Element pkgs = el(rootPkg, "AR-PACKAGES");

        stdTypes(pkg(pkgs, "StdTypes"));
        dataTypes(pkg(pkgs, "DataTypes"));
        interfaces(pkg(pkgs, "ServiceInterfaces"));
        components(pkg(pkgs, "Components"));
        executables(pkg(pkgs, "Executables"));
        machines(pkgs);
        processes(pkg(pkgs, "StartupConfigs"), pkg(pkgs, "Processes"));
        deployments(pkg(pkgs, "Deployments"));
        instances(pkg(pkgs, "ServiceInstances"));
        platform(pkgs);
        foreign(top);
    }

    // ------------------------------------------------------------------ preserved elements
    /** Writes preserved (not modelled) elements back under their package paths. */
    private void foreign(Element top) {
        if (p.foreign.isEmpty()) {
            return;
        }
        java.util.Map<String, String> remap = new java.util.HashMap<>();
        for (java.util.Map.Entry<Object, String> e : p.importedPaths.entrySet()) {
            String now = written.get(e.getKey());
            if (now != null && !now.equals(e.getValue())) {
                remap.put(e.getValue(), now);
            }
        }
        for (Model.ForeignElement fe : p.foreign) {
            Element els = elementsAt(top, fe.packagePath.isEmpty() ? "/Preserved" : fe.packagePath);
            Element node = (Element) doc.importNode(parseFragment(fe.xml), true);
            dropDefaultNamespaceAttributes(node);
            rewriteReferences(node, remap);
            els.appendChild(node);
        }
    }

    private Element elementsAt(Element top, String path) {
        Element packages = top;
        String[] segs = path.substring(1).split("/");
        Element pkgEl = null;
        for (int i = 0; i < segs.length; i++) {
            pkgEl = null;
            for (Element c : Sdg.children(packages, "AR-PACKAGE")) {
                if (segs[i].equals(childText(c, "SHORT-NAME"))) {
                    pkgEl = c;
                    break;
                }
            }
            if (pkgEl == null) {
                pkgEl = identifiable(packages, "AR-PACKAGE", segs[i], null);
            }
            if (i < segs.length - 1) {
                List<Element> sub = Sdg.children(pkgEl, "AR-PACKAGES");
                packages = sub.isEmpty() ? el(pkgEl, "AR-PACKAGES") : sub.get(0);
            }
        }
        List<Element> els = Sdg.children(pkgEl, "ELEMENTS");
        if (!els.isEmpty()) {
            return els.get(0);
        }
        Element created = doc.createElementNS(NS, "ELEMENTS");
        List<Element> sub = Sdg.children(pkgEl, "AR-PACKAGES");
        if (sub.isEmpty()) {
            pkgEl.appendChild(created);
        } else {
            pkgEl.insertBefore(created, sub.get(0));
        }
        return created;
    }

    private static String childText(Element e, String tag) {
        List<Element> c = Sdg.children(e, tag);
        return c.isEmpty() ? null : c.get(0).getTextContent().trim();
    }

    private static Element parseFragment(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            return f.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)))
                    .getDocumentElement();
        } catch (ParserConfigurationException | org.xml.sax.SAXException | java.io.IOException e) {
            throw new ArxmlException("Preserved element is not well-formed XML: " + e.getMessage(), e);
        }
    }

    private static void dropDefaultNamespaceAttributes(Element e) {
        if (NS.equals(e.getAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns"))) {
            e.removeAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns");
        }
        for (org.w3c.dom.Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                dropDefaultNamespaceAttributes((Element) n);
            }
        }
    }

    /** Leaf elements whose text is a path of a moved model element get the new path. */
    private static void rewriteReferences(Element e, java.util.Map<String, String> remap) {
        boolean leaf = true;
        for (org.w3c.dom.Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                leaf = false;
                rewriteReferences((Element) n, remap);
            }
        }
        if (leaf) {
            String now = remap.get(e.getTextContent().trim());
            if (now != null) {
                e.setTextContent(now);
            }
        }
    }

    private void stdTypes(Element els) {
        for (var e : Project.BUILTIN_TYPES.entrySet()) {
            Element t = identifiable(els, "STD-CPP-IMPLEMENTATION-DATA-TYPE", e.getKey(), null);
            text(t, "CATEGORY", "TYPE_REFERENCE");
            Element sdg = el(el(el(t, "ADMIN-DATA"), "SDGS"), "SDG");
            sdg.setAttribute("GID", Sdg.GID_PREFIX + ".StdType");
            Sdg.sd(doc, sdg, "cppType", e.getValue());
        }
    }

    private void namespaces(Element parent, String ns) {
        if (ns == null || ns.isEmpty()) {
            return;
        }
        Element n = el(parent, "NAMESPACES");
        for (String part : ns.split("::")) {
            Element s = el(n, "SYMBOL-PROPS");
            text(s, "SHORT-NAME", part);
            text(s, "SYMBOL", part);
        }
    }

    private void dataTypes(Element els) {
        for (DataType t : p.dataTypes) {
            Element e = identifiable(els, "STD-CPP-IMPLEMENTATION-DATA-TYPE", t.name, t.desc);
            written.put(t, root + "/DataTypes/" + t.name);
            String cat;
            switch (t.category) {
                case STRUCT:
                    cat = "STRUCTURE";
                    break;
                case VECTOR:
                    cat = "VECTOR";
                    break;
                case ARRAY:
                    cat = "ARRAY";
                    break;
                case ENUM:
                    cat = "TYPE_REFERENCE";
                    break;
                default:
                    cat = "TYPE_REFERENCE";
            }
            text(e, "CATEGORY", cat);
            Element sdg = el(el(el(e, "ADMIN-DATA"), "SDGS"), "SDG");
            sdg.setAttribute("GID", Sdg.GID_PREFIX + ".DataType");
            Sdg.sd(doc, sdg, "category", t.category.name());
            for (var en : t.enumerators) {
                Sdg.sd(doc, sdg, "enumerator", en.name + "=" + en.value);
            }
            if (t.category == Model.TypeCategory.ARRAY) {
                text(e, "ARRAY-SIZE", t.arraySize);
            }
            namespaces(e, t.namespace);
            if (t.category == Model.TypeCategory.STRUCT) {
                Element subs = el(e, "SUB-ELEMENTS");
                for (StructMember m : t.members) {
                    Element se = identifiable(subs, "CPP-IMPLEMENTATION-DATA-TYPE-ELEMENT", m.name, m.desc);
                    Element tr = el(se, "TYPE-REFERENCE");
                    ref(tr, "TYPE-REFERENCE-REF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(m.typeRef));
                }
            } else if (t.category == Model.TypeCategory.VECTOR || t.category == Model.TypeCategory.ARRAY) {
                Element ta = el(el(e, "TEMPLATE-ARGUMENTS"), "CPP-TEMPLATE-ARGUMENT");
                ref(ta, "TEMPLATE-TYPE-REF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(t.baseRef));
            } else {
                ref(e, "TYPE-REFERENCE-REF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(t.baseRef));
            }
        }
    }

    private void interfaces(Element els) {
        for (ServiceInterface si : p.serviceInterfaces) {
            Element e = identifiable(els, "SERVICE-INTERFACE", si.name, si.desc);
            String ip = root + "/ServiceInterfaces/" + si.name;
            written.put(si, ip);
            si.events.forEach(x -> written.put(x, ip + "/" + x.name));
            si.fields.forEach(x -> written.put(x, ip + "/" + x.name));
            si.methods.forEach(x -> written.put(x, ip + "/" + x.name));
            admin(e, "ServiceInterface", si, "namespace", "majorVersion", "minorVersion");
            text(e, "MAJOR-VERSION", si.majorVersion);
            text(e, "MINOR-VERSION", si.minorVersion);
            namespaces(e, si.namespace);
            if (!si.events.isEmpty()) {
                Element evs = el(e, "EVENTS");
                for (Event ev : si.events) {
                    Element v = identifiable(evs, "VARIABLE-DATA-PROTOTYPE", ev.name, ev.desc);
                    ref(v, "TYPE-TREF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(ev.typeRef));
                }
            }
            if (!si.fields.isEmpty()) {
                Element fs = el(e, "FIELDS");
                for (Field fl : si.fields) {
                    Element v = identifiable(fs, "FIELD", fl.name, fl.desc);
                    ref(v, "TYPE-TREF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(fl.typeRef));
                    text(v, "HAS-GETTER", fl.hasGetter);
                    text(v, "HAS-NOTIFIER", fl.hasNotifier);
                    text(v, "HAS-SETTER", fl.hasSetter);
                }
            }
            if (!si.methods.isEmpty()) {
                Element ms = el(e, "METHODS");
                for (Method m : si.methods) {
                    Element op = identifiable(ms, "CLIENT-SERVER-OPERATION", m.name, m.desc);
                    if (!m.arguments.isEmpty()) {
                        Element args = el(op, "ARGUMENTS");
                        for (Argument a : m.arguments) {
                            Element ad = identifiable(args, "ARGUMENT-DATA-PROTOTYPE", a.name, a.desc);
                            ref(ad, "TYPE-TREF", "STD-CPP-IMPLEMENTATION-DATA-TYPE", typePath(a.typeRef));
                            text(ad, "DIRECTION", a.direction.name());
                        }
                    }
                    text(op, "FIRE-AND-FORGET", m.fireAndForget);
                }
            }
        }
    }

    private void components(Element els) {
        for (SwComponent c : p.components) {
            Element e = identifiable(els, "ADAPTIVE-APPLICATION-SW-COMPONENT-TYPE", c.name, c.desc);
            written.put(c, root + "/Components/" + c.name);
            c.ports.forEach(x -> written.put(x, root + "/Components/" + c.name + "/" + x.name));
            admin(e, "SwComponent", c);
            if (!c.ports.isEmpty()) {
                Element ports = el(e, "PORTS");
                for (Port pt : c.ports) {
                    boolean prov = pt.kind == PortKind.PROVIDED;
                    Element pe = identifiable(ports, prov ? "P-PORT-PROTOTYPE" : "R-PORT-PROTOTYPE", pt.name, pt.desc);
                    ref(pe, prov ? "PROVIDED-INTERFACE-TREF" : "REQUIRED-INTERFACE-TREF", "SERVICE-INTERFACE",
                            root + "/ServiceInterfaces/" + pt.interfaceRef);
                }
            }
        }
    }

    private void executables(Element els) {
        for (Executable x : p.executables) {
            Element e = identifiable(els, "EXECUTABLE", x.name, x.desc);
            written.put(x, root + "/Executables/" + x.name);
            admin(e, "Executable", x, "rootComponentRef");
            Element rc = identifiable(e, "ROOT-SW-COMPONENT-PROTOTYPE", x.rootComponentRef, null);
            ref(rc, "APPLICATION-TYPE-TREF", "ADAPTIVE-APPLICATION-SW-COMPONENT-TYPE",
                    root + "/Components/" + x.rootComponentRef);
        }
    }

    /** ARXML short-name of an endpoint: unique within the shared Ethernet channel. */
    static String endpointArxmlName(Machine m, NetworkEndpoint ep) {
        return m.name + "_" + ep.name;
    }

    /**
     * Machines, their function groups (mode declaration groups) and their
     * network endpoints. Endpoints are aggregated by an ETHERNET-PHYSICAL-CHANNEL
     * of one ETHERNET-CLUSTER and linked to the machine through
     * MACHINE-DESIGN / ETHERNET-COMMUNICATION-CONNECTOR, as in the AUTOSAR
     * meta-model (endpoints are not packageable elements).
     */
    private void machines(Element pkgs) {
        Element mdg = pkg(pkgs, "ModeDeclarationGroups");
        boolean anyEndpoint = p.machines.stream().anyMatch(m -> !m.endpoints.isEmpty());
        if (anyEndpoint) {
            Element net = pkg(pkgs, "Network");
            Element cluster = identifiable(net, "ETHERNET-CLUSTER", "EthernetCluster", null);
            Element channel = identifiable(el(el(el(cluster, "ETHERNET-CLUSTER-VARIANTS"),
                    "ETHERNET-CLUSTER-CONDITIONAL"), "PHYSICAL-CHANNELS"), "ETHERNET-PHYSICAL-CHANNEL",
                    "EthernetChannel", null);
            Element eps = el(channel, "NETWORK-ENDPOINTS");
            for (Machine m : p.machines) {
                for (NetworkEndpoint ep : m.endpoints) {
                    Element ne = identifiable(eps, "NETWORK-ENDPOINT", endpointArxmlName(m, ep), ep.desc);
                    admin(ne, "NetworkEndpoint", ep, "ipAddress", "netmask");
                    Element ip = el(el(ne, "NETWORK-ENDPOINT-ADDRESSES"), "IPV-4-CONFIGURATION");
                    text(ip, "IPV-4-ADDRESS", ep.ipAddress);
                    text(ip, "IPV-4-ADDRESS-SOURCE", "FIXED");
                    text(ip, "NETWORK-MASK", ep.netmask);
                }
            }
        }
        Element designs = pkg(pkgs, "MachineDesigns");
        for (Machine m : p.machines) {
            Element d = identifiable(designs, "MACHINE-DESIGN", m.name + "_Design", null);
            if (!m.endpoints.isEmpty()) {
                Element cons = el(d, "COMMUNICATION-CONNECTORS");
                for (NetworkEndpoint ep : m.endpoints) {
                    Element c = identifiable(cons, "ETHERNET-COMMUNICATION-CONNECTOR", ep.name, null);
                    ref(c, "UNICAST-NETWORK-ENDPOINT-REF", "NETWORK-ENDPOINT",
                            root + "/Network/EthernetCluster/EthernetChannel/" + endpointArxmlName(m, ep));
                }
            }
        }
        Element mach = pkg(pkgs, "Machines");
        for (Machine m : p.machines) {
            for (FunctionGroup fg : m.functionGroups) {
                String gname = m.name + "_" + fg.name;
                Element g = identifiable(mdg, "MODE-DECLARATION-GROUP", gname, fg.desc);
                ref(g, "INITIAL-MODE-REF", "MODE-DECLARATION", root + "/ModeDeclarationGroups/" + gname + "/"
                        + fg.initialState);
                Element decls = el(g, "MODE-DECLARATIONS");
                for (String s : fg.states) {
                    identifiable(decls, "MODE-DECLARATION", s, null);
                }
            }
            Element e = identifiable(mach, "MACHINE", m.name, m.desc);
            written.put(m, root + "/Machines/" + m.name);
            admin(e, "Machine", m);
            if (!m.functionGroups.isEmpty()) {
                Element fgs = el(e, "FUNCTION-GROUPS");
                for (FunctionGroup fg : m.functionGroups) {
                    Element fp = identifiable(fgs, "MODE-DECLARATION-GROUP-PROTOTYPE", fg.name, null);
                    ref(fp, "TYPE-TREF", "MODE-DECLARATION-GROUP", root + "/ModeDeclarationGroups/" + m.name + "_"
                            + fg.name);
                }
            }
            ref(e, "MACHINE-DESIGN-REF", "MACHINE-DESIGN", root + "/MachineDesigns/" + m.name + "_Design");
        }
    }

    private void processes(Element startupEls, Element procEls) {
        Element mappingSet = null;
        Element configs = p.processes.isEmpty() ? null
                : el(identifiable(startupEls, "STARTUP-CONFIG-SET", "StartupConfigSet", null), "STARTUP-CONFIGS");
        for (Process pr : p.processes) {
            String scName = pr.name + "_StartupConfig";
            Element sc = identifiable(configs, "STARTUP-CONFIG", scName, null);
            if (!pr.environment.isEmpty()) {
                Element envs = el(sc, "ENVIRONMENT-VARIABLES");
                for (String kv : pr.environment) {
                    int i = kv.indexOf('=');
                    Element tag = el(envs, "TAG-WITH-OPTIONAL-VALUE");
                    text(tag, "KEY", i < 0 ? kv : kv.substring(0, i));
                    text(tag, "VALUE", i < 0 ? "" : kv.substring(i + 1));
                }
            }
            if (!pr.arguments.isEmpty()) {
                Element args = el(sc, "PROCESS-ARGUMENTS");
                for (String a : pr.arguments) {
                    text(el(args, "PROCESS-ARGUMENT"), "ARGUMENT", a);
                }
            }
            text(sc, "SCHEDULING-POLICY", pr.schedulingPolicy.name());
            text(sc, "SCHEDULING-PRIORITY", pr.priority);
            text(sc, "TERMINATION-BEHAVIOR", "PROCESS-IS-SELF-TERMINATING");

            Element e = identifiable(procEls, "PROCESS", pr.name, pr.desc);
            written.put(pr, root + "/Processes/" + pr.name);
            admin(e, "Process", pr, "executableRef", "machineRef", "stateDependencies", "environment",
                    "arguments", "schedulingPolicy", "priority");
            ref(e, "EXECUTABLE-REF", "EXECUTABLE", root + "/Executables/" + pr.executableRef);
            if (!pr.stateDependencies.isEmpty()) {
                Element sdcs = el(e, "STATE-DEPENDENT-STARTUP-CONFIGS");
                Element sdc = el(sdcs, "STATE-DEPENDENT-STARTUP-CONFIG");
                Element irefs = el(sdc, "FUNCTION-GROUP-STATE-IREFS");
                for (StateDependency d : pr.stateDependencies) {
                    for (String s : d.states) {
                        Element ir = el(irefs, "FUNCTION-GROUP-STATE-IREF");
                        ref(ir, "CONTEXT-MODE-DECLARATION-GROUP-PROTOTYPE-REF", "MODE-DECLARATION-GROUP-PROTOTYPE",
                                root + "/Machines/" + pr.machineRef + "/" + d.functionGroup);
                        ref(ir, "TARGET-MODE-DECLARATION-REF", "MODE-DECLARATION", root + "/ModeDeclarationGroups/"
                                + pr.machineRef + "_" + d.functionGroup + "/" + s);
                    }
                }
                ref(sdc, "STARTUP-CONFIG-REF", "STARTUP-CONFIG", root + "/StartupConfigs/StartupConfigSet/" + scName);
            }
            if (mappingSet == null) {
                Element ms = identifiable(startupEls, "PROCESS-TO-MACHINE-MAPPING-SET", "ProcessToMachineMappings",
                        null);
                mappingSet = el(ms, "PROCESS-TO-MACHINE-MAPPINGS");
            }
            Element mp = identifiable(mappingSet, "PROCESS-TO-MACHINE-MAPPING", pr.name + "_Mapping", null);
            ref(mp, "MACHINE-REF", "MACHINE", root + "/Machines/" + pr.machineRef);
            ref(mp, "PROCESS-REF", "PROCESS", root + "/Processes/" + pr.name);
        }
    }

    private void deployments(Element els) {
        for (SomeipDeployment d : p.deployments) {
            String ifPath = root + "/ServiceInterfaces/" + d.interfaceRef;
            String dPath = root + "/Deployments/" + d.name;
            Element e = identifiable(els, "SOMEIP-SERVICE-INTERFACE-DEPLOYMENT", d.name, d.desc);
            written.put(d, dPath);
            if (!d.events.isEmpty()) {
                Element evs = el(e, "EVENT-DEPLOYMENTS");
                for (EventDeployment ed : d.events) {
                    Element x = identifiable(evs, "SOMEIP-EVENT-DEPLOYMENT", ed.event, null);
                    ref(x, "EVENT-REF", "VARIABLE-DATA-PROTOTYPE", ifPath + "/" + ed.event);
                    text(x, "EVENT-ID", ed.eventId);
                    text(x, "TRANSPORT-PROTOCOL", ed.transport.name());
                }
            }
            if (!d.fields.isEmpty()) {
                Element fds = el(e, "FIELD-DEPLOYMENTS");
                for (FieldDeployment fd : d.fields) {
                    Element x = identifiable(fds, "SOMEIP-FIELD-DEPLOYMENT", fd.field, null);
                    ref(x, "FIELD-REF", "FIELD", ifPath + "/" + fd.field);
                    if (fd.getterId != 0) {
                        Element g = identifiable(x, "GET", fd.field + "_Get", null);
                        text(g, "METHOD-ID", fd.getterId);
                        text(g, "TRANSPORT-PROTOCOL", fd.transport.name());
                    }
                    if (fd.notifierId != 0) {
                        Element n = identifiable(x, "NOTIFIER", fd.field + "_Notifier", null);
                        text(n, "EVENT-ID", fd.notifierId);
                        text(n, "TRANSPORT-PROTOCOL", fd.transport.name());
                    }
                    if (fd.setterId != 0) {
                        Element s = identifiable(x, "SET", fd.field + "_Set", null);
                        text(s, "METHOD-ID", fd.setterId);
                        text(s, "TRANSPORT-PROTOCOL", fd.transport.name());
                    }
                }
            }
            if (!d.methods.isEmpty()) {
                Element ms = el(e, "METHOD-DEPLOYMENTS");
                for (MethodDeployment md : d.methods) {
                    Element x = identifiable(ms, "SOMEIP-METHOD-DEPLOYMENT", md.method, null);
                    ref(x, "METHOD-REF", "CLIENT-SERVER-OPERATION", ifPath + "/" + md.method);
                    text(x, "METHOD-ID", md.methodId);
                    text(x, "TRANSPORT-PROTOCOL", md.transport.name());
                }
            }
            ref(e, "SERVICE-INTERFACE-REF", "SERVICE-INTERFACE", ifPath);
            if (!d.eventGroups.isEmpty()) {
                Element egs = el(e, "EVENT-GROUPS");
                for (EventGroup eg : d.eventGroups) {
                    Element x = identifiable(egs, "SOMEIP-EVENT-GROUP", eg.name, eg.desc);
                    text(x, "EVENT-GROUP-ID", eg.groupId);
                    Element refs = el(x, "EVENT-REFS");
                    for (String ev : eg.events) {
                        boolean isField = d.fields.stream().anyMatch(fd -> fd.field.equals(ev));
                        if (isField) {
                            ref(refs, "EVENT-REF", "SOMEIP-EVENT-DEPLOYMENT", dPath + "/" + ev + "/" + ev + "_Notifier");
                        } else {
                            ref(refs, "EVENT-REF", "SOMEIP-EVENT-DEPLOYMENT", dPath + "/" + ev);
                        }
                    }
                }
            }
            text(e, "SERVICE-INTERFACE-ID", d.serviceId);
            Project.find(p.serviceInterfaces, d.interfaceRef).ifPresent(si -> {
                Element v = el(e, "SERVICE-INTERFACE-VERSION");
                text(v, "MAJOR-VERSION", si.majorVersion);
                text(v, "MINOR-VERSION", si.minorVersion);
            });
        }
    }

    private void instances(Element els) {
        List<String> standard = List.of("kind", "deploymentRef", "instanceId", "processRef", "portRef");
        for (ServiceInstance si : p.instances) {
            boolean prov = si.kind == PortKind.PROVIDED;
            Element e = identifiable(els, prov ? "PROVIDED-SOMEIP-SERVICE-INSTANCE"
                    : "REQUIRED-SOMEIP-SERVICE-INSTANCE", si.name, si.desc);
            written.put(si, root + "/ServiceInstances/" + si.name);
            admin(e, "ServiceInstance", si, standard.toArray(new String[0]));
            ref(e, prov ? "SERVICE-INTERFACE-DEPLOYMENT-REF" : "SERVICE-INTERFACE-DEPLOYMENT-REF",
                    "SOMEIP-SERVICE-INTERFACE-DEPLOYMENT", root + "/Deployments/" + si.deploymentRef);
            text(e, prov ? "SERVICE-INSTANCE-ID" : "REQUIRED-SERVICE-INSTANCE-ID", si.instanceId);
        }
        for (ServiceInstance si : p.instances) {
            boolean prov = si.kind == PortKind.PROVIDED;
            Element m = identifiable(els, "SERVICE-INSTANCE-TO-PORT-PROTOTYPE-MAPPING", si.name + "_PortMapping", null);
            String comp = si.portRef.contains(".") ? si.portRef.substring(0, si.portRef.indexOf('.')) : si.portRef;
            String port = si.portRef.contains(".") ? si.portRef.substring(si.portRef.indexOf('.') + 1) : "";
            String exe = Project.find(p.processes, si.processRef).map(x -> x.executableRef).orElse("");
            Element ir = el(m, "PORT-PROTOTYPE-IREF");
            ref(ir, "CONTEXT-ROOT-SW-COMPONENT-PROTOTYPE-REF", "ROOT-SW-COMPONENT-PROTOTYPE",
                    root + "/Executables/" + exe + "/" + comp);
            ref(ir, "TARGET-PORT-PROTOTYPE-REF", prov ? "P-PORT-PROTOTYPE" : "R-PORT-PROTOTYPE",
                    root + "/Components/" + comp + "/" + port);
            ref(m, "PROCESS-REF", "PROCESS", root + "/Processes/" + si.processRef);
            ref(m, "SERVICE-INSTANCE-REF", prov ? "PROVIDED-SOMEIP-SERVICE-INSTANCE"
                    : "REQUIRED-SOMEIP-SERVICE-INSTANCE", root + "/ServiceInstances/" + si.name);
        }
    }

    /**
     * Platform module configuration (Log and Trace, Persistency, PHM, Crypto,
     * IAM) is stored as SDGs on the PlatformModules package.
     */
    private void platform(Element pkgs) {
        Element pk = identifiable(pkgs, "AR-PACKAGE", "PlatformModules", null);
        Element sdgs = el(el(pk, "ADMIN-DATA"), "SDGS");
        writeModule(sdgs, "LogConfig", p.logConfigs);
        writeModule(sdgs, "PersistencyStorage", p.storages);
        writeModule(sdgs, "PhmSupervision", p.supervisions);
        writeModule(sdgs, "CryptoKeySlot", p.keySlots);
        writeModule(sdgs, "IamGrant", p.grants);
        if (!sdgs.hasChildNodes()) {
            pk.removeChild(sdgs.getParentNode());
        }
    }

    private void writeModule(Element sdgs, String kind, List<? extends Model.Element> items) {
        for (Model.Element item : items) {
            Element sdg = el(sdgs, "SDG");
            sdg.setAttribute("GID", Sdg.GID_PREFIX + "." + kind);
            text(el(sdg, "SDG-CAPTION"), "SHORT-NAME", item.name);
            Sdg.write(doc, sdg, item, Set.of());
            if (!item.desc.isEmpty()) {
                Sdg.sd(doc, sdg, "desc", item.desc);
            }
        }
    }
}
