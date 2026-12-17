package com.araconfig.cli;

import com.araconfig.core.Version;
import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.gen.Generators;
import com.araconfig.core.gen.HtmlReport;
import com.araconfig.core.model.Model.Element;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Severity;
import com.araconfig.core.validation.Validator;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Headless command line interface (validation and generation in CI).
 *
 * <pre>
 * araconfig new --sample radar-fusion OUT.arxml
 * araconfig validate FILE.arxml... [--report report.html] [--fix -o OUT.arxml]
 * araconfig generate FILE.arxml... -o OUTDIR
 * araconfig export FILE.arxml... -o OUT.arxml [--release R23-11]
 * araconfig info FILE.arxml...
 * </pre>
 *
 * Exit codes: 0 success, 1 validation errors, 2 usage error, 3 I/O or ARXML error.
 */
public final class Main {

    public static final int OK = 0;
    public static final int VALIDATION_ERRORS = 1;
    public static final int USAGE = 2;
    public static final int IO_ERROR = 3;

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
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            usage();
            return args.length == 0 ? USAGE : OK;
        }
        if ("--version".equals(args[0])) {
            out.println(Version.NAME + " " + Version.VERSION);
            return OK;
        }
        Opts o = Opts.parse(args);
        if (o == null) {
            err.println("error: invalid options (see --help)");
            return USAGE;
        }
        try {
            switch (o.command) {
                case "new":
                    return cmdNew(o);
                case "validate":
                    return cmdValidate(o);
                case "generate":
                    return cmdGenerate(o);
                case "export":
                    return cmdExport(o);
                case "info":
                    return cmdInfo(o);
                default:
                    err.println("error: unknown command '" + o.command + "'");
                    return USAGE;
            }
        } catch (ArxmlException | IOException e) {
            err.println("error: " + e.getMessage());
            return IO_ERROR;
        }
    }

    private void usage() {
        out.println(Version.NAME + " " + Version.VERSION + " - Adaptive AUTOSAR configuration tool\n\n"
                + "usage:\n"
                + "  araconfig new --sample radar-fusion OUT.arxml\n"
                + "  araconfig validate FILE.arxml... [--report report.html] [--fix -o OUT.arxml]\n"
                + "  araconfig generate FILE.arxml... -o OUTDIR\n"
                + "  araconfig export FILE.arxml... -o OUT.arxml [--release R20-11|R21-11|R22-11|R23-11|R24-11]\n"
                + "  araconfig info FILE.arxml...\n\n"
                + "exit codes: 0 ok, 1 validation errors, 2 usage, 3 I/O or ARXML error");
    }

    private Project load(Opts o) {
        if (o.inputs.isEmpty()) {
            throw new ArxmlException("no input ARXML given");
        }
        return ArxmlReader.read(o.inputs.toArray(new Path[0]));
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

    private int cmdValidate(Opts o) throws IOException {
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
            Files.writeString(o.report, HtmlReport.render(p, diags), StandardCharsets.UTF_8);
            out.println("report " + o.report);
        }
        return printDiagnostics(diags);
    }

    private int cmdGenerate(Opts o) throws IOException {
        if (o.output == null) {
            err.println("error: generate needs -o OUTDIR");
            return USAGE;
        }
        Project p = load(o);
        try {
            List<Path> files = Generators.generate(p, o.output);
            out.println("generated " + files.size() + " file(s) into " + o.output);
            return OK;
        } catch (Generators.ValidationFailedException e) {
            printDiagnostics(e.diagnostics());
            err.println("error: " + e.getMessage());
            return VALIDATION_ERRORS;
        }
    }

    private int cmdExport(Opts o) {
        if (o.output == null) {
            err.println("error: export needs -o OUT.arxml");
            return USAGE;
        }
        Project p = load(o);
        if (o.release != null) {
            if (!Project.RELEASE_SCHEMAS.containsKey(o.release)) {
                err.println("error: unsupported release " + o.release);
                return USAGE;
            }
            p.autosarRelease = o.release;
        }
        ArxmlWriter.write(p, o.output);
        out.println("exported " + o.output + " (" + p.autosarRelease + ")");
        return OK;
    }

    private int cmdInfo(Opts o) {
        Project p = load(o);
        out.println("project " + p.name + " (" + p.autosarRelease + ", package /" + p.packageRoot + ")");
        for (Map.Entry<String, List<? extends Element>> c : p.categories().entrySet()) {
            out.println(String.format("  %-32s %d", c.getKey(), c.getValue().size()));
        }
        return OK;
    }

    /** Parsed command line. */
    static final class Opts {
        String command;
        final List<Path> inputs = new ArrayList<>();
        Path output;
        Path report;
        String sample;
        String release;
        boolean fix;

        static Opts parse(String[] args) {
            Opts o = new Opts();
            o.command = args[0];
            for (int i = 1; i < args.length; i++) {
                String a = args[i];
                boolean hasNext = i + 1 < args.length;
                switch (a) {
                    case "-o":
                    case "--output":
                        if (!hasNext) {
                            return null;
                        }
                        o.output = Path.of(args[++i]);
                        break;
                    case "--report":
                        if (!hasNext) {
                            return null;
                        }
                        o.report = Path.of(args[++i]);
                        break;
                    case "--sample":
                        if (!hasNext) {
                            return null;
                        }
                        o.sample = args[++i];
                        break;
                    case "--release":
                        if (!hasNext) {
                            return null;
                        }
                        o.release = args[++i];
                        break;
                    case "--fix":
                        o.fix = true;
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
