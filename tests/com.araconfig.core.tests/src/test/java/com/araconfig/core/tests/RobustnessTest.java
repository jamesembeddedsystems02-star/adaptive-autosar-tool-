package com.araconfig.core.tests;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.gen.Generators;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.Test;

/** Regression tests for the stability and data-integrity issues #2, #11, #12, #13, #14. */
public class RobustnessTest {

    private static long tempFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(f -> f.getFileName().toString().endsWith(".tmp")).count();
        }
    }

    // ---------------------------------------------------------------- #11 atomic save
    @Test
    public void failedSerialisationLeavesOriginalByteIdentical() throws Exception {
        Path dir = Files.createTempDirectory("save");
        Path file = dir.resolve("p.arxml");
        ArxmlWriter.write(Samples.radarFusion(), file);
        byte[] before = Files.readAllBytes(file);
        Project broken = Samples.radarFusion();
        broken.dataTypes.add(null);
        try {
            ArxmlWriter.write(broken, file);
            fail("serialisation must fail");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("Cannot serialise"));
        }
        assertArrayEquals(before, Files.readAllBytes(file));
        assertEquals(0, tempFiles(dir));
    }

    @Test
    public void failedWriteLeavesNoTemporaryFiles() throws Exception {
        Path dir = Files.createTempDirectory("save");
        Files.createDirectory(dir.resolve("p.arxml"));
        try {
            ArxmlWriter.write(Samples.radarFusion(), dir.resolve("p.arxml"));
            fail("writing over a directory must fail");
        } catch (ArxmlException expected) {
            assertTrue(Files.isDirectory(dir.resolve("p.arxml")));
        }
        assertEquals(0, tempFiles(dir));
    }

    // ---------------------------------------------------------------- #12 transactional generation
    @Test
    public void failedCommitRollsBackAllFilesAndKeepsOldLog() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        Generators.generate(Samples.radarFusion(), dir);
        Path common = dir.resolve("include/radar/services/RadarService_common.h");
        String commonBefore = Files.readString(common);
        String logBefore = Files.readString(dir.resolve("generation_log.json"));
        // Make a late target impossible to replace: a non-empty directory where a file must go.
        Path blocker = dir.resolve("vsomeip/AdasEcu.json");
        Files.delete(blocker);
        Files.createDirectories(blocker.resolve("x"));
        Project changed = Samples.radarFusion();
        changed.deployments.get(0).serviceId = 0x2101;
        try {
            Generators.generate(changed, dir);
            fail("commit must fail");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("output restored"));
        }
        assertEquals(commonBefore, Files.readString(common));
        assertEquals(logBefore, Files.readString(dir.resolve("generation_log.json")));
        try (Stream<Path> s = Files.list(dir)) {
            assertTrue(s.noneMatch(f -> f.getFileName().toString().startsWith(".araconfig-")));
        }
    }

    @Test
    public void staleFilesAreDetectedAndRemovedOnlyWhenUnmodified() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        Project first = Samples.radarFusion();
        DataType extra = new DataType("Extra");
        extra.namespace = "radar::types";
        first.dataTypes.add(extra);
        DataType extra2 = new DataType("Extra2");
        extra2.namespace = "radar::types";
        first.dataTypes.add(extra2);
        Generators.generate(first, dir);
        Path stale = dir.resolve("include/radar/types/Extra.h");
        Path edited = dir.resolve("include/radar/types/Extra2.h");
        assertTrue(Files.exists(stale));
        Files.writeString(edited, "// edited by hand\n");

        Generators.Result kept = Generators.generate(Samples.radarFusion(), dir, Generators.Options.defaults());
        assertTrue(kept.stale().containsAll(List.of("include/radar/types/Extra.h", "include/radar/types/Extra2.h")));
        assertTrue(kept.staleRemoved().isEmpty());
        assertTrue(Files.exists(stale));

        Generators.Result removed = Generators.generate(Samples.radarFusion(), dir,
                new Generators.Options(List.of(), List.of(), List.of(), Map.of(), true));
        assertEquals(List.of("include/radar/types/Extra.h"), removed.staleRemoved());
        assertFalse(Files.exists(stale));
        assertTrue("hand-edited stale file must be kept", Files.exists(edited));
    }

    // ---------------------------------------------------------------- #14 symlink escape
    @Test
    public void generationRefusesToWriteThroughSymlinks() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        Path outside = Files.createTempDirectory("outside");
        Path sentinel = outside.resolve("sentinel.txt");
        Files.writeString(sentinel, "keep");
        try {
            Files.createSymbolicLink(dir.resolve("include"), outside);
        } catch (UnsupportedOperationException | IOException e) {
            assumeTrue("symbolic links not available: " + e, false);
        }
        try {
            Generators.generate(Samples.radarFusion(), dir);
            fail("writing through a symlink must be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("symbolic link"));
        }
        assertEquals("keep", Files.readString(sentinel));
        try (Stream<Path> s = Files.list(outside)) {
            assertEquals(1, s.count());
        }
    }

    // ---------------------------------------------------------------- #13 import budgets
    private static Path xml(String content) throws IOException {
        Path f = Files.createTempFile("in", ".arxml");
        Files.writeString(f, content, StandardCharsets.UTF_8);
        return f;
    }

    @Test
    public void deepNestingIsRejected() throws Exception {
        StringBuilder sb = new StringBuilder("<AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\">");
        for (int i = 0; i < 400; i++) {
            sb.append("<A>");
        }
        for (int i = 0; i < 400; i++) {
            sb.append("</A>");
        }
        sb.append("</AUTOSAR>");
        try {
            ArxmlReader.importFiles(xml(sb.toString()));
            fail("deep nesting must be rejected");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("nests deeper"));
        }
    }

    @Test
    public void elementBudgetFileBudgetAndCancellation() throws Exception {
        Path f = Files.createTempFile("p", ".arxml");
        ArxmlWriter.write(Samples.radarFusion(), f);
        try {
            ArxmlReader.importFiles(new ArxmlReader.Limits(1L << 30, 10, 256, 100, () -> false), f);
            fail("element budget");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("more than 100 elements"));
        }
        try {
            ArxmlReader.importFiles(new ArxmlReader.Limits(1000, 10, 256, 1_000_000, () -> false), f);
            fail("file size budget");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("bytes"));
        }
        try {
            ArxmlReader.importFiles(new ArxmlReader.Limits(1L << 30, 10, 256, 1_000_000, () -> true), f);
            fail("cancellation");
        } catch (ArxmlException expected) {
            assertEquals("Import cancelled", expected.getMessage());
        }
    }

    @Test
    public void malformedInputGivesControlledError() throws Exception {
        for (String bad : new String[] {"", "<AUTOSAR>", "<AUTOSAR></WRONG>", "not xml at all"}) {
            try {
                ArxmlReader.importFiles(xml(bad));
                fail("must reject: " + bad);
            } catch (ArxmlException expected) {
                assertTrue(expected.getMessage().contains("Invalid ARXML"));
            }
        }
    }

    @Test
    public void repeatedImportIsStable() throws Exception {
        Path f = Files.createTempFile("p", ".arxml");
        ArxmlWriter.write(Samples.radarFusion(), f);
        for (int i = 0; i < 25; i++) {
            assertEquals(4, ArxmlReader.importFiles(f).project().instances.size());
        }
    }

    // ---------------------------------------------------------------- #2 qualified references
    private static final String HEAD = "<?xml version=\"1.0\"?><AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\">"
            + "<AR-PACKAGES><AR-PACKAGE><SHORT-NAME>P</SHORT-NAME><AR-PACKAGES>";
    private static final String TAIL = "</AR-PACKAGES></AR-PACKAGE></AR-PACKAGES></AUTOSAR>";

    private static String iface(String pkg, String name, String typeRef, String dest) {
        return "<AR-PACKAGE><SHORT-NAME>" + pkg + "</SHORT-NAME><ELEMENTS><SERVICE-INTERFACE><SHORT-NAME>" + name
                + "</SHORT-NAME><EVENTS><VARIABLE-DATA-PROTOTYPE><SHORT-NAME>E</SHORT-NAME><TYPE-TREF DEST=\"" + dest
                + "\">" + typeRef + "</TYPE-TREF></VARIABLE-DATA-PROTOTYPE></EVENTS></SERVICE-INTERFACE></ELEMENTS>"
                + "</AR-PACKAGE>";
    }

    private static final String TYPES = "<AR-PACKAGE><SHORT-NAME>Types</SHORT-NAME><ELEMENTS>"
            + "<STD-CPP-IMPLEMENTATION-DATA-TYPE><SHORT-NAME>Speed</SHORT-NAME><CATEGORY>TYPE_REFERENCE</CATEGORY>"
            + "</STD-CPP-IMPLEMENTATION-DATA-TYPE></ELEMENTS></AR-PACKAGE>";

    @Test
    public void ambiguousShortNamesAreRejected() throws Exception {
        String x = HEAD + iface("A", "Door", "/P/Types/Speed", "STD-CPP-IMPLEMENTATION-DATA-TYPE")
                + iface("B", "Door", "/P/Types/Speed", "STD-CPP-IMPLEMENTATION-DATA-TYPE") + TYPES + TAIL;
        try {
            ArxmlReader.importFiles(xml(x));
            fail("ambiguity must be rejected");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("/P/A/Door and /P/B/Door"));
        }
    }

    @Test
    public void twoAraConfigFilesMergeDespiteOwnStdTypeCopies() throws Exception {
        Path dir = Files.createTempDirectory("merge");
        ArxmlWriter.write(Samples.radarFusion(), dir.resolve("a.arxml"));
        Project other = new Project();
        other.packageRoot = "Other";
        DataType t = new DataType("OtherType");
        other.dataTypes.add(t);
        ArxmlWriter.write(other, dir.resolve("b.arxml"));
        ArxmlReader.Import imp = ArxmlReader.importFiles(dir);
        assertEquals(7, imp.project().dataTypes.size());
    }

    @Test
    public void wrongDestIsRejected() throws Exception {
        String x = HEAD + iface("A", "Door", "/P/Types/Speed", "SERVICE-INTERFACE") + TYPES + TAIL;
        try {
            ArxmlReader.importFiles(xml(x));
            fail("wrong DEST must be rejected");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("DEST=SERVICE-INTERFACE"));
        }
    }

    @Test
    public void crossFileReferencesResolveByQualifiedPath() throws Exception {
        Path dir = Files.createTempDirectory("proj");
        Files.writeString(dir.resolve("a_types.arxml"), HEAD + TYPES + TAIL);
        Files.writeString(dir.resolve("b_iface.arxml"),
                HEAD + iface("A", "Door", "/P/Types/Speed", "STD-CPP-IMPLEMENTATION-DATA-TYPE") + TAIL);
        ArxmlReader.Import imp = ArxmlReader.importFiles(dir);
        assertEquals("Speed", imp.project().serviceInterfaces.get(0).events.get(0).typeRef);
        assertTrue(imp.warnings().toString(), imp.warnings().stream().noneMatch(w -> w.contains("Unresolved")));
        Files.delete(dir.resolve("a_types.arxml"));
        ArxmlReader.Import missing = ArxmlReader.importFiles(dir);
        assertTrue(missing.warnings().stream().anyMatch(w -> w.contains("Unresolved reference /P/Types/Speed")));
    }
}
