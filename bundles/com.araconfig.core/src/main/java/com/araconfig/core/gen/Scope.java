package com.araconfig.core.gen;

import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Project;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Model scopes select which part of the project is generated, like DaVinci's
 * model scopes: {@code All}, {@code Machine:<name>}, {@code Executable:<name>}
 * or {@code Process:<name>}. Each scope resolves to a set of processes.
 * Validation always covers the whole project.
 */
public final class Scope {

    public static final String ALL = "All";

    private Scope() {
    }

    /** Every scope available in the project, for {@code list-scopes}. */
    public static List<String> available(Project p) {
        List<String> out = new ArrayList<>();
        out.add(ALL);
        p.machines.forEach(m -> out.add("Machine:" + m.name));
        p.executables.forEach(e -> out.add("Executable:" + e.name));
        p.processes.forEach(x -> out.add("Process:" + x.name));
        return out;
    }

    /** Union of the processes selected by {@code scopes}; empty input means {@link #ALL}. */
    public static Set<String> resolve(Project p, Collection<String> scopes) {
        Set<String> out = new TreeSet<>();
        if (scopes.isEmpty()) {
            p.processes.forEach(x -> out.add(x.name));
            return out;
        }
        for (String s : scopes) {
            int i = s.indexOf(':');
            String kind = i < 0 ? s : s.substring(0, i);
            String name = i < 0 ? "" : s.substring(i + 1);
            int before = out.size();
            for (Process x : p.processes) {
                boolean match;
                switch (kind.toLowerCase(java.util.Locale.ROOT)) {
                    case "all":
                        match = true;
                        break;
                    case "machine":
                        match = x.machineRef.equals(name);
                        break;
                    case "executable":
                        match = x.executableRef.equals(name);
                        break;
                    case "process":
                        match = x.name.equals(name);
                        break;
                    default:
                        throw new IllegalArgumentException("Unknown scope kind '" + kind
                                + "' (use All, Machine:, Executable: or Process:)");
                }
                if (match) {
                    out.add(x.name);
                }
            }
            if (out.size() == before && !available(p).contains(s) && !"all".equalsIgnoreCase(kind)) {
                throw new IllegalArgumentException("Scope '" + s + "' matches nothing (see list-scopes)");
            }
        }
        return out;
    }
}
