package com.araconfig.core.gen;

import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Project;

import java.util.Locale;

/** C++ spelling of model elements: types, namespaces, include paths. */
final class CppNames {

    private final Project p;

    CppNames(Project project) {
        this.p = project;
    }

    static String nsPath(String ns) {
        return ns == null || ns.isEmpty() ? "" : ns.replace("::", "/") + "/";
    }

    static String guard(String path) {
        return path.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_") + "_";
    }

    static String openNs(String ns) {
        if (ns == null || ns.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : ns.split("::")) {
            sb.append("namespace ").append(part).append(" {\n");
        }
        return sb.toString();
    }

    static String closeNs(String ns) {
        if (ns == null || ns.isEmpty()) {
            return "";
        }
        String[] parts = ns.split("::");
        StringBuilder sb = new StringBuilder();
        for (int i = parts.length - 1; i >= 0; i--) {
            sb.append("}  // namespace ").append(parts[i]).append('\n');
        }
        return sb.toString();
    }

    /** Fully qualified C++ type for a model type reference. */
    String type(String ref) {
        String builtin = Project.BUILTIN_TYPES.get(ref);
        if (builtin != null) {
            return builtin;
        }
        DataType t = Project.find(p.dataTypes, ref).orElseThrow(
                () -> new IllegalStateException("Unresolved type " + ref + " (run validation first)"));
        return "::" + (t.namespace.isEmpty() ? "" : t.namespace + "::") + t.name;
    }

    /** Include path of a user type header, or null for built-ins. */
    String typeInclude(String ref) {
        if (Project.BUILTIN_TYPES.containsKey(ref)) {
            return null;
        }
        DataType t = Project.find(p.dataTypes, ref).orElseThrow();
        return nsPath(t.namespace) + t.name + ".h";
    }

    static String ifaceBase(ServiceInterface si) {
        return nsPath(si.namespace) + si.name;
    }

    /** True when the builtin is numeric (used for test sample values). */
    static boolean isNumeric(String ref) {
        return Project.BUILTIN_TYPES.containsKey(ref) && !"bool".equals(ref) && !"string".equals(ref);
    }

    static String lowerFirst(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}
