package com.araconfig.core.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.araconfig.cli.Main;
import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.arxml.Migration;
import com.araconfig.core.arxml.SchemaValidator;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/**
 * Issue #3: validation against user-supplied AUTOSAR schemas. The official
 * schemas are licensed and not part of the repository, so these tests use a
 * small synthetic schema with the same namespace and file naming.
 */
public class SchemaTest {

    private static final String XSD = "<?xml version=\"1.0\"?>"
            + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\""
            + " targetNamespace=\"http://autosar.org/schema/r4.0\" xmlns=\"http://autosar.org/schema/r4.0\""
            + " elementFormDefault=\"qualified\">"
            + "<xs:element name=\"AUTOSAR\"><xs:complexType><xs:sequence>"
            + "<xs:element name=\"AR-PACKAGES\" type=\"PKGS\"/></xs:sequence></xs:complexType></xs:element>"
            + "<xs:complexType name=\"PKGS\"><xs:sequence>"
            + "<xs:element name=\"AR-PACKAGE\" type=\"PKG\" maxOccurs=\"unbounded\"/></xs:sequence></xs:complexType>"
            + "<xs:complexType name=\"PKG\"><xs:sequence><xs:element name=\"SHORT-NAME\" type=\"xs:string\"/>"
            + "<xs:any minOccurs=\"0\" maxOccurs=\"unbounded\" processContents=\"skip\"/></xs:sequence>"
            + "</xs:complexType></xs:schema>";

    private static Path schemaDir(String... files) throws Exception {
        Path d = Files.createTempDirectory("xsd");
        for (String f : files) {
            Files.writeString(d.resolve(f), XSD);
        }
        return d;
    }

    private static final String HEAD = "<?xml version=\"1.0\"?>\n<AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\""
            + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
            + " xsi:schemaLocation=\"http://autosar.org/schema/r4.0 AUTOSAR_00051.xsd\">\n";

    @Test
    public void validExportPasses() throws Exception {
        Path dir = schemaDir("AUTOSAR_00051.xsd");
        byte[] xml = ArxmlWriter.toBytes(Samples.radarFusion());
        List<SchemaValidator.Finding> f = SchemaValidator.validate(xml, "R22-11", dir, "sample.arxml");
        assertTrue(f.toString(), f.isEmpty());
    }

    @Test
    public void cardinalityViolationsAreReportedWithLine() throws Exception {
        Path dir = schemaDir("AUTOSAR_00051.xsd");
        String missingName = HEAD + "<AR-PACKAGES>\n<AR-PACKAGE>\n<ELEMENTS/>\n</AR-PACKAGE>\n</AR-PACKAGES>\n</AUTOSAR>";
        List<SchemaValidator.Finding> f = SchemaValidator.validate(
                missingName.getBytes(StandardCharsets.UTF_8), null, dir, "a.arxml");
        assertTrue(SchemaValidator.hasErrors(f));
        assertEquals("a.arxml", f.get(0).file());
        assertEquals(f.toString(), 5, f.get(0).line());
        assertTrue(f.get(0).toString().startsWith("a.arxml:"));

        String twice = HEAD + "<AR-PACKAGES><AR-PACKAGE><SHORT-NAME>A</SHORT-NAME></AR-PACKAGE></AR-PACKAGES>\n"
                + "<AR-PACKAGES/>\n</AUTOSAR>";
        List<SchemaValidator.Finding> g = SchemaValidator.validate(twice.getBytes(StandardCharsets.UTF_8), null,
                dir, "b.arxml");
        assertTrue(g.toString(), SchemaValidator.hasErrors(g));
        assertEquals(g.toString(), 4, g.get(0).line());
    }

    @Test
    public void unsupportedAndMismatchedReleasesAreRejected() throws Exception {
        Path dir = schemaDir("AUTOSAR_00051.xsd");
        String other = HEAD.replace("AUTOSAR_00051.xsd", "AUTOSAR_00099.xsd")
                + "<AR-PACKAGES><AR-PACKAGE><SHORT-NAME>A</SHORT-NAME></AR-PACKAGE></AR-PACKAGES></AUTOSAR>";
        List<SchemaValidator.Finding> f = SchemaValidator.validate(other.getBytes(StandardCharsets.UTF_8), null,
                dir, "c.arxml");
        assertTrue(f.get(0).message().contains("Unsupported AUTOSAR schema AUTOSAR_00099.xsd"));
        try {
            ArxmlReader.read(new ByteArrayInputStream(other.getBytes(StandardCharsets.UTF_8)));
            fail("reader must reject unsupported release");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("Unsupported AUTOSAR schema"));
        }
        byte[] r22 = ArxmlWriter.toBytes(Samples.radarFusion());
        List<SchemaValidator.Finding> m = SchemaValidator.validate(r22, "R23-11", dir, "d.arxml");
        assertTrue(m.get(0).message().contains("declares R22-11"));
    }

    @Test
    public void missingSchemaNamesTheFix() throws Exception {
        Path dir = schemaDir();
        try {
            SchemaValidator.validate(ArxmlWriter.toBytes(Samples.radarFusion()), null, dir, "x.arxml");
            fail("missing schema");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("AUTOSAR_00051.xsd"));
            assertTrue(expected.getMessage().contains("does not ship"));
        }
    }

    @Test
    public void migrationRoundTripsForEveryRelease() {
        for (String release : Project.RELEASE_SCHEMAS.keySet()) {
            Project p = Samples.radarFusion();
            byte[] xml = Migration.export(p, release);
            assertEquals("R22-11", p.autosarRelease);
            Project back = ArxmlReader.read(new ByteArrayInputStream(xml));
            assertEquals(release, back.autosarRelease);
            assertEquals(p.instances.size(), back.instances.size());
            assertTrue(new String(xml, StandardCharsets.UTF_8).contains(Project.RELEASE_SCHEMAS.get(release)));
        }
    }

    @Test
    public void readerReportsMissingAndMixedReleases() throws Exception {
        Path dir = Files.createTempDirectory("mixed");
        Project a = Samples.radarFusion();
        Files.write(dir.resolve("a.arxml"), ArxmlWriter.toBytes(a));
        Project b = new Project();
        b.packageRoot = "Other";
        b.autosarRelease = "R23-11";
        Files.write(dir.resolve("b.arxml"), ArxmlWriter.toBytes(b));
        ArxmlReader.Import imp = ArxmlReader.importFiles(dir);
        assertEquals("R22-11", imp.project().autosarRelease);
        assertTrue(imp.warnings().toString(), imp.warnings().stream().anyMatch(w -> w.contains("different AUTOSAR releases")));
        String none = "<AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\"><AR-PACKAGES/></AUTOSAR>";
        Path n = Files.createTempFile("none", ".arxml");
        Files.writeString(n, none);
        assertTrue(ArxmlReader.importFiles(n).warnings().stream().anyMatch(w -> w.contains("No xsi:schemaLocation")));
    }

    private int cli(ByteArrayOutputStream buf, String... args) {
        PrintStream ps = new PrintStream(buf, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @Test
    public void cliValidateAndExportWithSchemas() throws Exception {
        Path dir = Files.createTempDirectory("cli");
        Path xsd = schemaDir("AUTOSAR_00051.xsd");
        Path arxml = dir.resolve("p.arxml");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cli(out, "new", "--sample", "radar-fusion", arxml.toString());
        assertEquals(Main.OK, cli(out, "validate", arxml.toString(), "--schema-dir", xsd.toString()));
        assertTrue(out.toString().contains("schema: 1 file(s) checked"));

        Path broken = dir.resolve("broken.arxml");
        Files.writeString(broken, HEAD + "<AR-PACKAGES>\n<AR-PACKAGE><ELEMENTS/></AR-PACKAGE>\n</AR-PACKAGES>\n</AUTOSAR>");
        out.reset();
        assertEquals(Main.VALIDATION_ERRORS, cli(out, "validate", broken.toString(), "--schema-dir", xsd.toString()));
        assertTrue(out.toString(), out.toString().contains("broken.arxml:4:"));

        Path r23 = dir.resolve("r23.arxml");
        out.reset();
        assertEquals(Main.IO_ERROR, cli(out, "export", arxml.toString(), "-o", r23.toString(), "--release", "R23-11",
                "--schema-dir", xsd.toString()));
        assertTrue(out.toString().contains("AUTOSAR_00052.xsd"));
        assertFalse(Files.exists(r23));
        Files.writeString(xsd.resolve("AUTOSAR_00052.xsd"), XSD);
        out.reset();
        assertEquals(Main.OK, cli(out, "export", arxml.toString(), "-o", r23.toString(), "--release", "R23-11",
                "--schema-dir", xsd.toString()));
        assertTrue(out.toString(), out.toString().contains("round trip verified, schema valid"));
        assertEquals("R23-11", ArxmlReader.read(r23).autosarRelease);
        assertEquals(Main.USAGE, cli(out, "export", arxml.toString(), "-o", arxml.toString()));
    }
}
