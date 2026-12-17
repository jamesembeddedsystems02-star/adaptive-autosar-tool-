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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generation entry point (the "Generate" step of the workflow).
 *
 * <p>Generation is refused while validation reports errors, as in DaVinci.
 * Application templates ({@code src/}) are written once and never
 * overwritten; everything else is regenerated. A {@code generation_log.json}
 * records the tool version, the model hash and a SHA-256 per file, giving
 * reproducible, traceable output for ISO 26262-8 clause 11 tool evidence.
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

    private Generators() {
    }

    /** Produces all artefacts in memory: relative path to content. */
    public static Map<String, String> render(Project p) {
        Map<String, String> out = new TreeMap<>();
        new CppGenerator(p, out, Version.VERSION).generate();
        new ManifestGenerator(p, out).generate();
        return out;
    }

    /** Validates, renders and writes into {@code dir}. Returns written paths. */
    public static List<Path> generate(Project p, Path dir) throws IOException {
        List<Diagnostic> diags = Validator.validate(p);
        if (Validator.hasErrors(diags)) {
            throw new ValidationFailedException(diags);
        }
        Map<String, String> files = render(p);
        List<Path> written = new ArrayList<>();
        Map<String, Object> log = Json.obj();
        log.put("tool", "AraConfig " + Version.VERSION);
        log.put("project", p.name);
        log.put("autosarRelease", p.autosarRelease);
        log.put("generatedAt", Instant.now().toString());
        log.put("warnings", diags.stream().filter(d -> d.severity() == Severity.WARNING).count());
        Map<String, Object> hashes = Json.obj();
        for (Map.Entry<String, String> e : files.entrySet()) {
            Path target = dir.resolve(e.getKey()).normalize();
            if (!target.startsWith(dir.normalize())) {
                throw new IOException("Refusing to write outside output directory: " + e.getKey());
            }
            boolean userOwned = e.getKey().startsWith("src/");
            if (userOwned && Files.exists(target)) {
                continue;
            }
            Files.createDirectories(target.getParent());
            Files.writeString(target, e.getValue(), StandardCharsets.UTF_8);
            written.add(target);
            hashes.put(e.getKey(), sha256(e.getValue()));
        }
        log.put("files", hashes);
        Path logFile = dir.resolve("generation_log.json");
        Files.writeString(logFile, Json.write(log), StandardCharsets.UTF_8);
        written.add(logFile);
        return written;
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
