package com.araconfig.cli.tests;

import com.araconfig.cli.Main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** Exit codes are the CI contract of the CLI. */
public class CliTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private int run(String... args) {
        PrintStream ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @Test
    public void newValidateGenerate() throws Exception {
        Path dir = Files.createTempDirectory("cli");
        String arxml = dir.resolve("p.arxml").toString();
        assertEquals(Main.OK, run("new", "--sample", "radar-fusion", arxml));
        assertEquals(Main.OK, run("validate", arxml, "--report", dir.resolve("r.html").toString()));
        assertTrue(Files.readString(dir.resolve("r.html")).contains("Validation report"));
        assertEquals(Main.OK, run("generate", arxml, "-o", dir.resolve("gen").toString()));
        assertEquals(Main.OK, run("export", arxml, "-o", dir.resolve("e.arxml").toString(), "--release", "R23-11"));
        assertTrue(Files.readString(dir.resolve("e.arxml")).contains("AUTOSAR_00052.xsd"));
    }

    @Test
    public void validationErrorsGiveExitCode1AndFixResolves() throws Exception {
        Path dir = Files.createTempDirectory("cli");
        Path arxml = dir.resolve("p.arxml");
        run("new", "--sample", "radar-fusion", arxml.toString());
        String broken = Files.readString(arxml).replace("<SD GID=\"e2eProfile\">PROFILE_04</SD>",
                "<SD GID=\"e2eProfile\">NONE</SD>");
        Files.writeString(arxml, broken);
        assertEquals(Main.VALIDATION_ERRORS, run("validate", arxml.toString()));
        assertEquals(Main.VALIDATION_ERRORS, run("generate", arxml.toString(), "-o", dir.resolve("g").toString()));
        Path fixed = dir.resolve("fixed.arxml");
        run("validate", arxml.toString(), "--fix", "-o", fixed.toString());
        assertEquals(Main.OK, run("validate", fixed.toString()));
    }

    @Test
    public void vectorStyleProjectScopesAndGenerators() throws Exception {
        Path dir = Files.createTempDirectory("cli");
        Path proj = dir.resolve("project");
        Files.createDirectories(proj);
        run("new", "--sample", "radar-fusion", proj.resolve("p.arxml").toString());
        out.reset();
        assertEquals(Main.OK, run("l-s", "-p", proj.toString()));
        assertTrue(out.toString().contains("Machine:AdasEcu"));
        assertEquals(Main.OK, run("list-M-F", "-p", proj.toString()));
        assertTrue(out.toString().contains("p.arxml"));
        assertEquals(Main.OK, run("list-generators"));
        assertEquals(Main.OK, run("gen", "-p", proj.toString(), "--output", dir.resolve("g").toString(),
                "-m", "cpp-api,com-config", "--scope", "Machine:InfotainmentEcu"));
        assertTrue(Files.exists(dir.resolve("g/manifests/InfotainmentEcu/HmiProc/com_runtime.json")));
        assertTrue(Files.exists(dir.resolve("g/generation_report.html")));
        assertEquals(Main.USAGE, run("generate", "-p", proj.toString(), "-o", dir.resolve("h").toString(),
                "-m", "no-such-generator"));
        assertEquals(Main.USAGE, run("generate", "-p", proj.toString(), "-o", dir.resolve("h").toString(),
                "--scope", "Machine:Nope"));
        assertEquals(Main.USAGE, run("l"));
    }

    @Test
    public void usageAndIoErrors() {
        assertEquals(Main.USAGE, run());
        assertEquals(Main.USAGE, run("frobnicate"));
        assertEquals(Main.USAGE, run("validate", "--bogus"));
        assertEquals(Main.IO_ERROR, run("validate", "/nonexistent/file.arxml"));
    }
}
