package com.araconfig.core.tests;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.arxml.Migration;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Validator;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** Issue #4: ARXML elements AraConfig does not model survive import/export with valid references. */
public class PreserveTest {

    private static final String PERSISTENCY = "<PERSISTENCY-KEY-VALUE-DATABASE><SHORT-NAME>CalibDb</SHORT-NAME>\n"
            + "  <!-- vendor comment -->\n  <KEY-VALUE-PAIRS><PERSISTENCY-KEY-VALUE-PAIR><SHORT-NAME>gain</SHORT-NAME>"
            + "<INIT-VALUE><NUMERICAL-VALUE-SPECIFICATION><VALUE>1.5</VALUE></NUMERICAL-VALUE-SPECIFICATION>"
            + "</INIT-VALUE></PERSISTENCY-KEY-VALUE-PAIR></KEY-VALUE-PAIRS>\n"
            + "  <PROCESS-REF DEST=\"PROCESS\">%s</PROCESS-REF></PERSISTENCY-KEY-VALUE-DATABASE>";

    private static Project read(String xml) {
        return ArxmlReader.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void unsupportedElementsRoundTripByteIdentically() throws Exception {
        String sample = new String(ArxmlWriter.toBytes(Samples.radarFusion()), StandardCharsets.UTF_8);
        // a vendor element in one of AraConfig's own packages and one in a vendor package tree
        String withForeign = sample.replaceFirst("(<SHORT-NAME>Processes</SHORT-NAME>\\s*<ELEMENTS>)",
                "$1" + String.format(PERSISTENCY, "/RadarFusion/Processes/FusionProc"))
                .replace("</AR-PACKAGES>\n</AUTOSAR>", "<AR-PACKAGE><SHORT-NAME>Vendor</SHORT-NAME><AR-PACKAGES>"
                        + "<AR-PACKAGE><SHORT-NAME>Ext</SHORT-NAME><ELEMENTS><SDG-DEF><SHORT-NAME>Opaque</SHORT-NAME>"
                        + "<X-VALUE>keep me</X-VALUE></SDG-DEF></ELEMENTS></AR-PACKAGE></AR-PACKAGES></AR-PACKAGE>"
                        + "</AR-PACKAGES>\n</AUTOSAR>");
        Path f = Files.createTempFile("foreign", ".arxml");
        Files.writeString(f, withForeign);
        ArxmlReader.Import imp = ArxmlReader.importFiles(f);
        Project p = imp.project();
        assertEquals(2, p.foreign.size());
        assertTrue(imp.warnings().toString(), imp.warnings().stream()
                .anyMatch(w -> w.contains("PERSISTENCY-KEY-VALUE-DATABASE") && w.contains("preserved unchanged")));
        assertTrue(Validator.validate(p).isEmpty());

        byte[] first = ArxmlWriter.toBytes(p);
        String out = new String(first, StandardCharsets.UTF_8);
        assertTrue(out.contains("<VALUE>1.5</VALUE>"));
        assertTrue(out.contains("<X-VALUE>keep me</X-VALUE>"));
        assertTrue(out.contains("<SHORT-NAME>Vendor</SHORT-NAME>"));
        assertEquals("one Processes package only", out.indexOf("<SHORT-NAME>Processes</SHORT-NAME>"),
                out.lastIndexOf("<SHORT-NAME>Processes</SHORT-NAME>"));
        assertFalse(out.contains("vendor comment"));

        Project again = read(out);
        assertEquals(2, again.foreign.size());
        assertArrayEquals(first, ArxmlWriter.toBytes(again));
        Migration.export(p, "R24-11");
    }

    @Test
    public void referencesOfPreservedElementsFollowMovedTargets() {
        // A tool with a different package layout: the process lives in /Root/Exec/Processes.
        String xml = "<?xml version=\"1.0\"?><AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\""
                + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " xsi:schemaLocation=\"http://autosar.org/schema/r4.0 AUTOSAR_00051.xsd\"><AR-PACKAGES>"
                + "<AR-PACKAGE><SHORT-NAME>Root</SHORT-NAME><AR-PACKAGES>"
                + "<AR-PACKAGE><SHORT-NAME>Exec</SHORT-NAME><AR-PACKAGES><AR-PACKAGE><SHORT-NAME>Processes</SHORT-NAME>"
                + "<ELEMENTS><PROCESS><SHORT-NAME>P</SHORT-NAME></PROCESS></ELEMENTS></AR-PACKAGE></AR-PACKAGES>"
                + "</AR-PACKAGE><AR-PACKAGE><SHORT-NAME>Persist</SHORT-NAME><ELEMENTS>"
                + String.format(PERSISTENCY, "/Root/Exec/Processes/P")
                + "</ELEMENTS></AR-PACKAGE></AR-PACKAGES></AR-PACKAGE></AR-PACKAGES></AUTOSAR>";
        Project p = read(xml);
        assertEquals(1, p.foreign.size());
        assertEquals("/Root/Persist", p.foreign.get(0).packagePath);
        String out = new String(ArxmlWriter.toBytes(p), StandardCharsets.UTF_8);
        assertTrue(out, out.contains("<PROCESS-REF DEST=\"PROCESS\">/Root/Processes/P</PROCESS-REF>"));
        assertFalse(out.contains("/Root/Exec/Processes/P"));
        Project back = read(out);
        assertTrue(new String(ArxmlWriter.toBytes(back), StandardCharsets.UTF_8)
                .contains("<PROCESS-REF DEST=\"PROCESS\">/Root/Processes/P</PROCESS-REF>"));
    }
}
