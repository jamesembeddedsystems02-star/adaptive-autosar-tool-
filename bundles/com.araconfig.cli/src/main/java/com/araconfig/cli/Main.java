package com.araconfig.cli;

import com.araconfig.core.Version;
import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.arxml.Migration;
import com.araconfig.core.arxml.SchemaValidator;
import com.araconfig.core.gen.Generator;
import com.araconfig.core.gen.GeneratorRegistry;
import com.araconfig.core.gen.Generators;
import com.araconfig.core.gen.HtmlReport;
import com.araconfig.core.gen.Scope;
import com.araconfig.core.model.Model.Element;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Severity;
import com.araconfig.core.validation.Validator;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Headless command line interface for validation and generation in CI.
 * Shaped like DaVinci's DvCliAdaptive: a project (ARXML files or folders),
 * model scopes, a generator selection with per-generator arguments, and
 * abbreviated commands ({@code l-s} for {@code list-scopes}).
 *
 * <p>Exit codes: 0 success, 1 validation errors, 2 usage error, 3 I/O or ARXML error.
 */
public final class Main {

    public static final int OK = 0;
    public static final int VALIDATION_ERRORS = 1;
    public static final int USAGE = 2;
    public static final int IO_ERROR = 3;

    static final List<String> COMMANDS = List.of("new", "info", "list-model-files", "list-scopes",
            "list-generators", "validate", "generate", "export");

    private final PrintStream out;
    private final PrintStream err;

    public Main(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) {
        System.exit(new Main(System.out, System.err).run(args));
    }

    public int run(String[] args) {
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0]) || "help".equals(args[0])) {
            usage();
            return args.length == 0 ? USAGE : OK;
        }
        if ("--version".equals(args[0])) {
            out.println(Version.NAME + " " + Version.VERSION);
            return OK;
        }
        String command;
        try {
            command = resolveCommand(args[0]);
        } catch (IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
            return USAGE;
        }
        try {
            Opts o = Opts.parse(args);
            if (o == null) {
                err.println("error: invalid options (see --help)");
                return USAGE;
            }
            switch (command) {
                case "new":
                    return cmdNew(o);
                case "info":
                    return cmdInfo(o);
                case "list-model-files":
                    return cmdListFiles(o);
                case "list-scopes":
                    return cmdListScopes(o);
                case "list-generators":
                    return cmdListGenerators();
                case "validate":
                    return cmdValidate(o);
                case "generate":
                    return cmdGenerate(o);
                default:
                    return cmdExport(o);
            }
        } catch (ArxmlException | IOException | java.io.UncheckedIOException e) {
            err.println("error: " + e.getMessage());
            return IO_ERROR;
        } catch (java.nio.file.InvalidPathException e) {
            err.println("error: invalid path: " + e.getMessage());
            return USAGE;
        } catch (IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
            return USAGE;
        } catch (RuntimeException e) {
            err.println("error: internal error: " + e);
            return IO_ERROR;
        }
    }

    /** Refuses to let an output overwrite an input or another output (aliases and links included). */
    private static void guard(String what, Path output, List<Path> inputs) {
        if (output != null && com.araconfig.core.io.SafeFiles.collides(output, inputs)) {
            throw new IllegalArgumentException(what + " '" + output + "' is the same file as a project input or "
                    + "another output; choose a different path");
        }
    }

    /**
     * Case-insensitive command lookup with abbreviations: a full name, a unique
     * prefix ({@code val}), or per-segment prefixes ({@code l-s}, {@code list-M-F}).
     */
    static String resolveCommand(String input) {
        String in = input.toLowerCase(Locale.ROOT);
        if (COMMANDS.contains(in)) {
            return in;
        }
        List<String> matches = new ArrayList<>();
        String[] inSegs = in.split("-", -1);
        for (String c : COMMANDS) {
            String[] cSegs = c.split("-");
            boolean match;
            if (inSegs.length == 1) {
                match = c.startsWith(in);
            } else if (inSegs.length == cSegs.length) {
                match = true;
                for (int i = 0; i < cSegs.length; i++) {
                    match &= !inSegs[i].isEmpty() && cSegs[i].startsWith(inSegs[i]);
                }
            } else {
                match = false;
            }
            if (match) {
                matches.add(c);
            }
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("unknown command '" + input + "' (see --help)");
        }
        throw new IllegalArgumentException("ambiguous command '" + input + "': " + String.join(", ", matches));
    }

    private void usage() {
        out.println(Version.NAME + " " + Version.VERSION + " - Adaptive AUTOSAR configuration tool\n\n"
                + "usage: araconfig <command> [-p PROJECT]... [options]\n"
                + "  PROJECT is an .arxml file or a folder (all *.arxml below it); may also be given positionally.\n\n"
                + "commands (abbreviations allowed, e.g. val, l-s, list-M-F):\n"
                + "  new --sample radar-fusion OUT.arxml     create the example project\n"
                + "  info                                    element counts\n"
                + "  list-model-files                        ARXML files that make up the project\n"
                + "  list-scopes                             model scopes usable with --scope\n"
                + "  list-generators                         generators and their arguments\n"
                + "  validate [--report r.html] [--fix -o OUT.arxml] [--schema-dir DIR]\n"
                + "                                          run all rules (always the whole project); with a\n"
                + "                                          schema directory also AUTOSAR XSD validation\n"
                + "  generate -o DIR [-m G1,G2] [-x G] [--scope S]... [--generator-arg G:key=value]... [--remove-stale]\n"
                + "                                          validate, then generate (refused on errors); output is\n"
                + "                                          written as one transaction and rolled back on failure\n"
                + "  export -o OUT.arxml [--release R20-11|R21-11|R22-11|R23-11|R24-11] [--schema-dir DIR]\n"
                + "                                          merge into one file / migrate release; refused if the\n"
                + "                                          round trip loses data or the XSD check fails\n\n"
                + "AUTOSAR schemas are not shipped: --schema-dir or ARACONFIG_SCHEMA_DIR names the folder with\n"
                + "your licensed AUTOSAR_000xx.xsd files.\n\n"
                + "exit codes: 0 ok, 1 validation errors, 2 usage, 3 I/O or ARXML error");
    }

    private Project load(Opts o) {
        if (o.inputs.isEmpty()) {
            throw new IllegalArgumentException("no project given (-p FILE.arxml or -p FOLDER)");
        }
        ArxmlReader.Import imp = ArxmlReader.importFiles(o.inputs.toArray(new Path[0]));
        for (String w : imp.warnings()) {
            err.println("warning: " + w);
        }
        return imp.project();
    }

    private int cmdNew(Opts o) {
        if (!"radar-fusion".equals(o.sample) || o.inputs.size() != 1) {
            err.println("error: usage: araconfig new --sample radar-fusion OUT.arxml");
            return USAGE;
        }
        ArxmlWriter.write(Samples.radarFusion(), o.inputs.get(0));
        out.println("created " + o.inputs.get(0));
        return OK;
    }

    private int printDiagnostics(List<Diagnostic> diags) {
        long e = diags.stream().filter(d -> d.severity() == Severity.ERROR).count();
        long w = diags.stream().filter(d -> d.severity() == Severity.WARNING).count();
        for (Diagnostic d : diags) {
            out.println(d);
        }
        out.println(String.format("%d error(s), %d warning(s)", e, w));
        return e > 0 ? VALIDATION_ERRORS : OK;
    }

    private int cmdInfo(Opts o) {
        Project p = load(o);
        out.println("project " + p.name + " (" + p.autosarRelease + ", package /" + p.packageRoot + ")");
        for (Map.Entry<String, List<? extends Element>> c : p.categories().entrySet()) {
            out.println(String.format("  %-32s %d", c.getKey(), c.getValue().size()));
        }
        out.println(String.format("  %-32s %d", "Preserved (not modelled)", p.foreign.size()));
        return OK;
    }

    private int cmdListFiles(Opts o) {
        ArxmlReader.Import imp = ArxmlReader.importFiles(o.inputs.toArray(new Path[0]));
        imp.files().forEach(f -> out.println(f));
        return OK;
    }

    private int cmdListScopes(Opts o) {
        Scope.available(load(o)).forEach(out::println);
        return OK;
    }

    private int cmdListGenerators() {
        for (Generator g : GeneratorRegistry.all()) {
            out.println(String.format("%-18s %s", g.id(), g.description()));
            g.arguments().forEach((k, v) -> out.println(String.format("%-18s   %s:%s=...  %s", "", g.id(), k, v)));
        }
        return OK;
    }

    /** Schema directory from --schema-dir or ARACONFIG_SCHEMA_DIR; null when neither is set. */
    private static Path schemaDir(Opts o) {
        return o.schemaDir != null ? o.schemaDir : SchemaValidator.fromEnvironment();
    }

    /** Prints schema findings; returns true when there were errors. */
    private boolean printSchemaFindings(List<SchemaValidator.Finding> findings) {
        findings.forEach(f -> out.println(f));
        return SchemaValidator.hasErrors(findings);
    }

    private int cmdValidate(Opts o) throws IOException {
        List<Path> inputs = ArxmlReader.importFiles(o.inputs.toArray(new Path[0])).files();
        boolean schemaErrors = false;
        Path xsd = schemaDir(o);
        if (xsd != null) {
            int checked = 0;
            for (Path in : inputs) {
                schemaErrors |= printSchemaFindings(SchemaValidator.validate(in, xsd));
                checked++;
            }
            out.println("schema: " + checked + " file(s) checked against " + xsd
                    + (schemaErrors ? " - errors found" : " - valid"));
        } else {
            out.println("schema: not checked (use --schema-dir DIR or set " + SchemaValidator.ENV
                    + " for AUTOSAR XSD validation)");
        }
        guard("--report", o.report, inputs);
        if (o.report != null && o.fix && o.output != null) {
            guard("--report", o.report, List.of(o.output));
        }
        Project p = load(o);
        List<Diagnostic> diags = Validator.validate(p);
        if (o.fix) {
            if (o.output == null) {
                err.println("error: --fix needs -o OUT.arxml");
                return USAGE;
            }
            int applied = 0;
            for (int round = 0; round < 5; round++) {
                List<Diagnostic> fixable = diags.stream().filter(d -> d.fix() != null).toList();
                if (fixable.isEmpty()) {
                    break;
                }
                for (Diagnostic d : fixable) {
                    out.println("fix " + d.ruleId() + " " + d.element() + ": " + d.fix().description());
                    d.fix().apply();
                    applied++;
                }
                diags = Validator.validate(p);
            }
            ArxmlWriter.write(p, o.output);
            out.println("applied " + applied + " solving action(s), wrote " + o.output);
        }
        if (o.report != null) {
            com.araconfig.core.io.SafeFiles.atomicWrite(o.report,
                    HtmlReport.render(p, diags).getBytes(StandardCharsets.UTF_8));
            out.println("report " + o.report);
        }
        int model = printDiagnostics(diags);
        return schemaErrors ? VALIDATION_ERRORS : model;
    }

    private int cmdGenerate(Opts o) throws IOException {
        if (o.output == null) {
            err.println("error: generate needs -o OUTDIR");
            return USAGE;
        }
        Generators.Options options = new Generators.Options(o.generators, o.excluded, o.scopes, o.genArgs,
                o.removeStale);
        Generators.select(options);
        for (Path in : ArxmlReader.importFiles(o.inputs.toArray(new Path[0])).files()) {
            if (com.araconfig.core.io.SafeFiles.identity(in).startsWith(com.araconfig.core.io.SafeFiles.identity(o.output))) {
                throw new IllegalArgumentException("project file " + in + " is inside the output directory; "
                        + "generate into a separate directory");
            }
        }
        Project p = load(o);
        try {
            Generators.Result r = Generators.generate(p, o.output, options);
            for (Generators.GeneratorResult g : r.generators()) {
                out.println(String.format("  %-18s %3d file(s)%s", g.id(), g.files().size(),
                        g.skipped().isEmpty() ? "" : ", kept " + g.skipped().size() + " user file(s)"));
            }
            for (String st : r.stale()) {
                err.println((r.staleRemoved().contains(st) ? "removed stale file: " : "warning: stale file (no longer "
                        + "generated" + (o.removeStale ? ", modified - kept" : "; use --remove-stale") + "): ") + st);
            }
            out.println("generated " + r.written().size() + " file(s) into " + o.output + " for "
                    + r.processes().size() + " process(es); report " + o.output.resolve("generation_report.html"));
            return OK;
        } catch (Generators.ValidationFailedException e) {
            printDiagnostics(e.diagnostics());
            err.println("error: " + e.getMessage());
            return VALIDATION_ERRORS;
        }
    }

    private int cmdExport(Opts o) throws IOException {
        if (o.output == null) {
            err.println("error: export needs -o OUT.arxml");
            return USAGE;
        }
        guard("-o", o.output, ArxmlReader.importFiles(o.inputs.toArray(new Path[0])).files());
        Project p = load(o);
        String release = o.release != null ? o.release : p.autosarRelease;
        if (!Project.RELEASE_SCHEMAS.containsKey(release)) {
            err.println("error: unsupported release " + release + " (supported: "
                    + String.join(", ", Project.RELEASE_SCHEMAS.keySet()) + ")");
            return USAGE;
        }
        byte[] xml;
        try {
            xml = Migration.export(p, release);
        } catch (Migration.LossException e) {
            err.println("error: " + e.getMessage());
            return VALIDATION_ERRORS;
        }
        Path xsd = schemaDir(o);
        if (xsd != null) {
            List<SchemaValidator.Finding> f = SchemaValidator.validate(xml, release, xsd, o.output.toString());
            if (printSchemaFindings(f)) {
                err.println("error: the export does not conform to " + Project.RELEASE_SCHEMAS.get(release)
                        + "; nothing was written");
                return VALIDATION_ERRORS;
            }
        }
        com.araconfig.core.io.SafeFiles.atomicWrite(o.output, xml);
        out.println("exported " + o.output + " (" + release + ", round trip verified"
                + (xsd != null ? ", schema valid" : ", schema not checked") + ")");
        return OK;
    }

    /** Parsed command line. */
    static final class Opts {
        final List<Path> inputs = new ArrayList<>();
        final List<String> generators = new ArrayList<>();
        final List<String> excluded = new ArrayList<>();
        final List<String> scopes = new ArrayList<>();
        final Map<String, Map<String, String>> genArgs = new LinkedHashMap<>();
        Path output;
        Path report;
        String sample;
        String release;
        Path schemaDir;
        boolean fix;
        boolean removeStale;

        private static List<String> csv(String s) {
            List<String> l = new ArrayList<>();
            for (String x : s.split(",")) {
                if (!x.isBlank()) {
                    l.add(x.trim());
                }
            }
            return l;
        }

        static Opts parse(String[] args) {
            Opts o = new Opts();
            for (int i = 1; i < args.length; i++) {
                String a = args[i];
                String value = null;
                int eq = a.indexOf('=');
                if (a.startsWith("--") && eq > 0 && !a.startsWith("--generator-arg")) {
                    value = a.substring(eq + 1);
                    a = a.substring(0, eq);
                } else if (a.startsWith("-p=") || a.startsWith("-o=")) {
                    value = a.substring(3);
                    a = a.substring(0, 2);
                }
                boolean needsValue = List.of("-p", "--project", "-o", "--output", "--report", "--sample", "--release",
                        "-m", "--generators", "-x", "--exclude", "--scope", "--generator-arg", "--schema-dir").contains(a);
                if (needsValue && value == null) {
                    if (i + 1 >= args.length) {
                        return null;
                    }
                    value = args[++i];
                }
                switch (a) {
                    case "-p":
                    case "--project":
                        o.inputs.add(Path.of(value));
                        break;
                    case "-o":
                    case "--output":
                        o.output = Path.of(value);
                        break;
                    case "--report":
                        o.report = Path.of(value);
                        break;
                    case "--sample":
                        o.sample = value;
                        break;
                    case "--release":
                        o.release = value;
                        break;
                    case "--schema-dir":
                        o.schemaDir = Path.of(value);
                        break;
                    case "-m":
                    case "--generators":
                        o.generators.addAll(csv(value));
                        break;
                    case "-x":
                    case "--exclude":
                        o.excluded.addAll(csv(value));
                        break;
                    case "--scope":
                        o.scopes.addAll(csv(value));
                        break;
                    case "--generator-arg": {
                        int colon = value.indexOf(':');
                        int e2 = value.indexOf('=', colon + 1);
                        if (colon <= 0 || e2 <= colon + 1) {
                            return null;
                        }
                        o.genArgs.computeIfAbsent(value.substring(0, colon), k -> new LinkedHashMap<>())
                                .put(value.substring(colon + 1, e2), value.substring(e2 + 1));
                        break;
                    }
                    case "--fix":
                        o.fix = true;
                        break;
                    case "--remove-stale":
                        o.removeStale = true;
                        break;
                    default:
                        if (a.startsWith("-")) {
                            return null;
                        }
                        o.inputs.add(Path.of(a));
                }
            }
            return o;
        }
    }
}
