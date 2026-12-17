package com.araconfig.core.gen;

import com.araconfig.core.Version;
import com.araconfig.core.model.Project;
import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Severity;
import com.araconfig.core.validation.Validator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Generation entry point (the "Generate" step of the workflow).
 *
 * <p>Generation is refused while validation reports errors, as in DaVinci.
 * Generators and model scopes are selectable ({@link Options}). Application
 * templates ({@code src/}) are written once and never overwritten unless
 * {@code app-templates:overwrite=true}. Each run writes
 * {@code generation_log.json} (tool version, scopes, generators, SHA-256 per
 * file) and {@code generation_report.html}: reproducible, traceable output for
 * ISO 26262-8 clause 11 tool evidence.
 */
public final class Generators {

    /** Thrown when the model has validation errors. */
    public static final class ValidationFailedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final transient List<Diagnostic> diagnostics;

        ValidationFailedException(List<Diagnostic> diagnostics) {
            super("Model has " + diagnostics.stream().filter(d -> d.severity() == Severity.ERROR).count()
                    + " validation error(s); generation refused");
            this.diagnostics = diagnostics;
        }

        public List<Diagnostic> diagnostics() {
            return diagnostics;
        }
    }

    /**
     * Generation options.
     *
     * @param generators generator ids to run (empty: all)
     * @param excluded   generator ids to skip
     * @param scopes     model scopes (empty: All)
     * @param args       generator id to its arguments
     */
    public record Options(List<String> generators, List<String> excluded, List<String> scopes,
            Map<String, Map<String, String>> args) {

        public static Options defaults() {
            return new Options(List.of(), List.of(), List.of(), Map.of());
        }
    }

    /** Outcome of one generator in a run. */
    public record GeneratorResult(String id, List<String> files, List<String> skipped) {
    }

    /** Outcome of a run. */
    public record Result(List<GeneratorResult> generators, Set<String> processes, List<Path> written,
            List<Diagnostic> diagnostics) {
    }

    private Generators() {
    }

    /** Resolves the generator selection, rejecting unknown ids and arguments. */
    public static List<Generator> select(Options o) {
        List<Generator> out = new ArrayList<>();
        for (String id : o.generators()) {
            GeneratorRegistry.get(id);
        }
        for (String id : o.excluded()) {
            GeneratorRegistry.get(id);
        }
        for (Generator g : GeneratorRegistry.all()) {
            boolean chosen = o.generators().isEmpty() || o.generators().contains(g.id());
            if (chosen && !o.excluded().contains(g.id())) {
                out.add(g);
            }
        }
        for (Map.Entry<String, Map<String, String>> e : o.args().entrySet()) {
            Generator g = GeneratorRegistry.get(e.getKey());
            for (String k : e.getValue().keySet()) {
                if (!g.arguments().containsKey(k)) {
                    throw new IllegalArgumentException("Generator " + g.id() + " has no argument '" + k + "'");
                }
            }
        }
        return out;
    }

    /** Renders every generator for the whole project in memory: relative path to content. */
    public static Map<String, String> render(Project p) {
        Map<String, String> out = new TreeMap<>();
        Set<String> processes = Scope.resolve(p, List.of());
        for (Generator g : GeneratorRegistry.all()) {
            g.generate(p, processes, Map.of(), out);
        }
        return out;
    }

    /** Validates, renders and writes everything into {@code dir}. */
    public static List<Path> generate(Project p, Path dir) throws IOException {
        return generate(p, dir, Options.defaults()).written();
    }

    /** Validates, renders the selected generators for the selected scopes and writes into {@code dir}. */
    public static Result generate(Project p, Path dir, Options o) throws IOException {
        List<Diagnostic> diags = Validator.validate(p);
        if (Validator.hasErrors(diags)) {
            throw new ValidationFailedException(diags);
        }
        List<Generator> selected = select(o);
        Set<String> processes = Scope.resolve(p, o.scopes());
        boolean overwriteTemplates = "true".equalsIgnoreCase(
                o.args().getOrDefault("app-templates", Map.of()).getOrDefault("overwrite", "false"));

        List<GeneratorResult> results = new ArrayList<>();
        List<Path> written = new ArrayList<>();
        Map<String, Object> hashes = Json.obj();
        Map<String, String> fileToGenerator = new LinkedHashMap<>();
        Path root = dir.toAbsolutePath().normalize();
        for (Generator g : selected) {
            Map<String, String> out = new TreeMap<>();
            Map<String, String> args = new LinkedHashMap<>(o.args().getOrDefault(g.id(), Map.of()));
            args.remove("overwrite");
            g.generate(p, processes, args, out);
            List<String> files = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            for (Map.Entry<String, String> e : out.entrySet()) {
                Path target = root.resolve(e.getKey()).normalize();
                if (!target.startsWith(root)) {
                    throw new IOException("Refusing to write outside output directory: " + e.getKey());
                }
                if (e.getKey().startsWith("src/") && Files.exists(target) && !overwriteTemplates) {
                    skipped.add(e.getKey());
                    continue;
                }
                Files.createDirectories(target.getParent());
                Files.writeString(target, e.getValue(), StandardCharsets.UTF_8);
                written.add(target);
                files.add(e.getKey());
                hashes.put(e.getKey(), sha256(e.getValue()));
                fileToGenerator.put(e.getKey(), g.id());
            }
            results.add(new GeneratorResult(g.id(), files, skipped));
        }

        Map<String, Object> log = Json.obj();
        log.put("tool", Version.NAME + " " + Version.VERSION);
        log.put("project", p.name);
        log.put("autosarRelease", p.autosarRelease);
        log.put("generatedAt", Instant.now().toString());
        log.put("scopes", o.scopes().isEmpty() ? List.of(Scope.ALL) : new ArrayList<Object>(o.scopes()));
        log.put("processes", new ArrayList<Object>(processes));
        List<Object> gens = new ArrayList<>();
        for (GeneratorResult r : results) {
            Map<String, Object> gm = Json.obj();
            gm.put("id", r.id());
            gm.put("files", r.files().size());
            gm.put("keptUserFiles", new ArrayList<Object>(r.skipped()));
            gens.add(gm);
        }
        log.put("generators", gens);
        log.put("warnings", diags.stream().filter(d -> d.severity() == Severity.WARNING).count());
        log.put("files", hashes);
        Files.createDirectories(root);
        Path logFile = root.resolve("generation_log.json");
        Files.writeString(logFile, Json.write(log), StandardCharsets.UTF_8);
        written.add(logFile);
        Result result = new Result(results, processes, written, diags);
        Path report = root.resolve("generation_report.html");
        Files.writeString(report, GenerationReport.render(p, o, result, fileToGenerator), StandardCharsets.UTF_8);
        written.add(report);
        return result;
    }

    static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
