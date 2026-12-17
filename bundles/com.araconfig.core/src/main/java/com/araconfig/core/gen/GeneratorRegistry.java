package com.araconfig.core.gen;

import com.araconfig.core.Version;
import com.araconfig.core.model.Project;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Built-in generators, in execution order. */
public final class GeneratorRegistry {

    private static final List<Generator> BUILTIN = List.of(
            cpp("cpp-api", "C++14 data types, ara::com proxies/skeletons, instance-specifier mappings",
                    Map.of(), (g, s) -> g.api(s)),
            cpp("cpp-tests", "GoogleTest unit tests per service interface", Map.of(), (g, s) -> g.tests(s)),
            cpp("app-templates", "Application main.cpp per process (written once, kept on regeneration)",
                    Map.of("overwrite", "true: replace existing main.cpp files (default false)"),
                    (g, s) -> g.templates(s)),
            cpp("cmake", "CMakeLists.txt for the generated code, applications and tests", Map.of(),
                    (g, s) -> g.buildFiles(s)),
            manifest("exec-manifest", "Execution manifest per process (state dependencies, scheduling, resources)",
                    Map.of(), (g, s, a) -> g.execution(s)),
            manifest("com-config", "Communication config per process: com_design.json (generation time) and "
                    + "com_runtime.json (deployed)", Map.of(), (g, s, a) -> g.communication(s)),
            manifest("platform-manifest", "Log and Trace, Persistency, PHM, Crypto and IAM per process",
                    Map.of(), (g, s, a) -> g.platform(s)),
            manifest("machine-manifest", "Machine manifest (function groups, network endpoints)", Map.of(),
                    (g, s, a) -> g.machines(s)),
            manifest("vsomeip", "vsomeip 3 configuration per machine (for a vsomeip-based platform binding; "
                    + "AraConfig's loopback runtime does not use it)",
                    Map.of("log-level", "vsomeip log level: trace, debug, info, warning, error (default info)"),
                    (g, s, a) -> g.vsomeip(s, a.getOrDefault("log-level", "info"))));

    private GeneratorRegistry() {
    }

    public static List<Generator> all() {
        return BUILTIN;
    }

    public static Generator get(String id) {
        for (Generator g : BUILTIN) {
            if (g.id().equals(id)) {
                return g;
            }
        }
        throw new IllegalArgumentException("Unknown generator '" + id + "'");
    }

    private interface CppPart extends BiConsumer<CppGenerator, Set<String>> {
    }

    private interface ManifestPart {
        void run(ManifestGenerator g, Set<String> processes, Map<String, String> args);
    }

    private static Generator cpp(String id, String desc, Map<String, String> arguments, CppPart part) {
        Map<String, String> argsCopy = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        return new Generator() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String description() {
                return desc;
            }

            @Override
            public Map<String, String> arguments() {
                return argsCopy;
            }

            @Override
            public void generate(Project p, Set<String> processes, Map<String, String> args, Map<String, String> out) {
                part.accept(new CppGenerator(p, out, Version.VERSION), processes);
            }
        };
    }

    private static Generator manifest(String id, String desc, Map<String, String> arguments, ManifestPart part) {
        Map<String, String> argsCopy = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        return new Generator() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String description() {
                return desc;
            }

            @Override
            public Map<String, String> arguments() {
                return argsCopy;
            }

            @Override
            public void generate(Project p, Set<String> processes, Map<String, String> args, Map<String, String> out) {
                part.run(new ManifestGenerator(p, out), processes, args);
            }
        };
    }
}
