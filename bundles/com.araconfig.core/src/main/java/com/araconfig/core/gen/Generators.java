package com.araconfig.core.gen;

import com.araconfig.core.Version;
import com.araconfig.core.io.SafeFiles;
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
            Map<String, Map<String, String>> args, boolean removeStale) {

        public Options(List<String> generators, List<String> excluded, List<String> scopes,
                Map<String, Map<String, String>> args) {
            this(generators, excluded, scopes, args, false);
        }

        public static Options defaults() {
            return new Options(List.of(), List.of(), List.of(), Map.of(), false);
        }
    }

    /** Outcome of one generator in a run. */
    public record GeneratorResult(String id, List<String> files, List<String> skipped) {
    }

    /**
     * Outcome of a run.
     *
     * @param stale        files of an earlier run that the selected generators no longer produce
     * @param staleRemoved the stale files that were deleted (unmodified and {@code removeStale} set)
     */
    public record Result(List<GeneratorResult> generators, Set<String> processes, List<Path> written,
            List<Diagnostic> diagnostics, List<String> stale, List<String> staleRemoved) {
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

    /**
     * Validates, renders the selected generators for the selected scopes and
     * writes into {@code dir} as one transaction: everything is rendered in
     * memory, path-checked (no escape through symbolic links), staged in a
     * temporary directory and then moved into place. If any step fails, files
     * already moved are rolled back and the previous log stays in place.
     */
    public static Result generate(Project p, Path dir, Options o) throws IOException {
        List<Diagnostic> diags = Validator.validate(p);
        if (Validator.hasErrors(diags)) {
            throw new ValidationFailedException(diags);
        }
        List<Generator> selected = select(o);
        Set<String> processes = Scope.resolve(p, o.scopes());
        boolean overwriteTemplates = "true".equalsIgnoreCase(
                o.args().getOrDefault("app-templates", Map.of()).getOrDefault("overwrite", "false"));
        Files.createDirectories(dir);
        Path root = dir.toAbsolutePath().normalize().toRealPath();

        // 1. Render everything in memory.
        Map<String, String> files = new TreeMap<>();
        Map<String, String> fileToGenerator = new LinkedHashMap<>();
        List<GeneratorResult> results = new ArrayList<>();
        for (Generator g : selected) {
            Map<String, String> out = new TreeMap<>();
            Map<String, String> args = new LinkedHashMap<>(o.args().getOrDefault(g.id(), Map.of()));
            args.remove("overwrite");
            g.generate(p, processes, args, out);
            List<String> mine = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            for (Map.Entry<String, String> e : out.entrySet()) {
                if (e.getKey().startsWith("src/") && Files.exists(root.resolve(e.getKey())) && !overwriteTemplates) {
                    skipped.add(e.getKey());
                    continue;
                }
                files.put(e.getKey(), e.getValue());
                fileToGenerator.put(e.getKey(), g.id());
                mine.add(e.getKey());
            }
            results.add(new GeneratorResult(g.id(), mine, skipped));
        }

        // 2. Check every target before touching anything.
        Map<String, Path> targets = new LinkedHashMap<>();
        for (String rel : files.keySet()) {
            targets.put(rel, SafeTargets.check(root, rel));
        }
        Path logFile = SafeTargets.check(root, "generation_log.json");
        Path reportFile = SafeTargets.check(root, "generation_report.html");
        Map<String, String[]> previous = PreviousLog.read(logFile);

        // 3. Stage, then commit with rollback.
        Path staging = Files.createTempDirectory(root, ".araconfig-staging-");
        Path backup = Files.createTempDirectory(root, ".araconfig-backup-");
        List<String> committed = new ArrayList<>();
        try {
            for (Map.Entry<String, String> e : files.entrySet()) {
                Path s = staging.resolve(e.getKey());
                Files.createDirectories(s.getParent());
                Files.writeString(s, e.getValue(), StandardCharsets.UTF_8);
            }
            for (Map.Entry<String, Path> e : targets.entrySet()) {
                Path t = e.getValue();
                Files.createDirectories(t.getParent());
                if (Files.isDirectory(t, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("A directory is in the way of generated file " + e.getKey());
                }
                if (Files.exists(t, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    Path b = backup.resolve(e.getKey());
                    Files.createDirectories(b.getParent());
                    Files.move(t, b);
                }
                committed.add(e.getKey());
                Files.move(staging.resolve(e.getKey()), t, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (IOException | RuntimeException ex) {
            rollback(committed, targets, backup);
            throw new IOException("Generation aborted, output restored: " + ex.getMessage(), ex);
        } finally {
            deleteTree(staging);
            deleteTree(backup);
        }

        // 4. Stale files: produced earlier by a generator that ran now, not produced now (scope All only).
        List<String> stale = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        Set<String> ran = new java.util.HashSet<>();
        selected.forEach(g -> ran.add(g.id()));
        if (o.scopes().isEmpty()) {
            for (Map.Entry<String, String[]> e : previous.entrySet()) {
                String rel = e.getKey();
                String gen = e.getValue()[1];
                boolean keptUser = results.stream().anyMatch(r -> r.skipped().contains(rel));
                if (gen == null || !ran.contains(gen) || files.containsKey(rel) || keptUser) {
                    continue;
                }
                Path t;
                try {
                    t = SafeTargets.check(root, rel);
                } catch (IOException ex) {
                    continue;
                }
                if (!Files.isRegularFile(t, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                stale.add(rel);
                boolean unmodified = sha256(Files.readString(t, StandardCharsets.UTF_8)).equals(e.getValue()[0]);
                if (o.removeStale() && unmodified) {
                    Files.delete(t);
                    removed.add(rel);
                }
            }
        }

        // 5. Log and report, each written atomically.
        List<Path> written = new ArrayList<>(targets.values());
        Map<String, Object> log = Json.obj();
        log.put("tool", Version.NAME + " " + Version.VERSION);
        log.put("project", p.name);
        log.put("autosarRelease", p.autosarRelease);
        log.put("generatedAt", Instant.now().toString());
        log.put("scopes", o.scopes().isEmpty() ? List.of(Scope.ALL) : new ArrayList<Object>(o.scopes()));
        log.put("processes", new ArrayList<Object>(processes));
        log.put("runtimeBinding", "loopback (in-process; not SOME/IP; E2E and secure channels not applied)");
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
        log.put("staleFiles", new ArrayList<Object>(stale));
        log.put("removedStaleFiles", new ArrayList<Object>(removed));
        Map<String, Object> hashes = Json.obj();
        Map<String, Object> owners = Json.obj();
        // Unchanged earlier files of generators that did not run stay tracked.
        for (Map.Entry<String, String[]> e : previous.entrySet()) {
            if (!files.containsKey(e.getKey()) && !removed.contains(e.getKey())) {
                hashes.put(e.getKey(), e.getValue()[0]);
                if (e.getValue()[1] != null) {
                    owners.put(e.getKey(), e.getValue()[1]);
                }
            }
        }
        for (Map.Entry<String, String> e : files.entrySet()) {
            hashes.put(e.getKey(), sha256(e.getValue()));
            owners.put(e.getKey(), fileToGenerator.get(e.getKey()));
        }
        log.put("files", new TreeMap<>(hashes));
        log.put("fileGenerators", new TreeMap<>(owners));
        Result result = new Result(results, processes, written, diags, stale, removed);
        SafeFiles.atomicWrite(logFile, Json.write(log).getBytes(StandardCharsets.UTF_8));
        written.add(logFile);
        SafeFiles.atomicWrite(reportFile, GenerationReport.render(p, o, result, fileToGenerator)
                .getBytes(StandardCharsets.UTF_8));
        written.add(reportFile);
        return result;
    }

    private static void rollback(List<String> committed, Map<String, Path> targets, Path backup) {
        for (int i = committed.size() - 1; i >= 0; i--) {
            String rel = committed.get(i);
            Path t = targets.get(rel);
            try {
                Path b = backup.resolve(rel);
                if (Files.exists(b, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    Files.move(b, t, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else if (Files.isRegularFile(t, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(t);
                }
            } catch (IOException ignored) {
                // best effort; the caller reports the original failure
            }
        }
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (java.util.stream.Stream<Path> s = Files.walk(dir)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> {
                try {
                    Files.deleteIfExists(x);
                } catch (IOException ignored) {
                    // temporary directory; leftovers are harmless
                }
            });
        } catch (IOException ignored) {
            // temporary directory; leftovers are harmless
        }
    }

    /** Target checks: inside the root, no symbolic links on the way, not a directory. */
    private static final class SafeTargets {
        static Path check(Path root, String rel) throws IOException {
            Path t = SafeFiles.containedTarget(root, rel);
            if (Files.isSymbolicLink(t)) {
                throw new IOException("Refusing to overwrite symbolic link " + t);
            }
            return t;
        }
    }

    /** Reads {@code files} (sha256) and {@code fileGenerators} of an earlier generation_log.json. */
    private static final class PreviousLog {
        private static final java.util.regex.Pattern ENTRY =
                java.util.regex.Pattern.compile("^\\s*\"([^\"]+)\": \"([^\"]*)\",?$");

        static Map<String, String[]> read(Path log) {
            Map<String, String[]> out = new TreeMap<>();
            if (!Files.isRegularFile(log, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                return out;
            }
            List<String> lines;
            try {
                lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return out;
            }
            String section = "";
            for (String line : lines) {
                if (line.startsWith("  \"") && line.endsWith("{")) {
                    section = line.trim().substring(1, line.trim().indexOf('"', 1));
                    continue;
                }
                java.util.regex.Matcher m = ENTRY.matcher(line);
                if (!m.matches() || !line.startsWith("    ")) {
                    continue;
                }
                if ("files".equals(section)) {
                    out.computeIfAbsent(m.group(1), k -> new String[2])[0] = m.group(2);
                } else if ("fileGenerators".equals(section)) {
                    out.computeIfAbsent(m.group(1), k -> new String[2])[1] = m.group(2);
                }
            }
            out.values().removeIf(v -> v[0] == null);
            return out;
        }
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
