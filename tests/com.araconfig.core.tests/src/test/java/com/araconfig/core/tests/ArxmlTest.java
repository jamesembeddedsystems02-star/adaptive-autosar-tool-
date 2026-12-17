package com.araconfig.core.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Validator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class ArxmlTest {

    private static String write(Project p) {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        ArxmlWriter.write(p, os);
        return os.toString(StandardCharsets.UTF_8);
    }

    private static Project read(String xml) {
        return ArxmlReader.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void roundTripIsLossless() {
        String first = write(Samples.radarFusion());
        String second = write(read(first));
        assertEquals(first, second);
    }

    @Test
    public void roundTripKeepsModelValid() {
        Project p = read(write(Samples.radarFusion()));
        assertTrue(Validator.validate(p).isEmpty());
        Process fusion = Project.find(p.processes, "FusionProc").orElseThrow();
        assertEquals("AdasEcu", fusion.machineRef);
        assertEquals(50, fusion.priority);
        assertEquals(1, fusion.dependsOn.size());
    }

    @Test
    public void outputUsesLfOnEveryPlatform() {
        assertTrue(!write(Samples.radarFusion()).contains("\r"));
    }

    @Test
    public void schemaLocationFollowsRelease() {
        Project p = Samples.radarFusion();
        p.autosarRelease = "R24-11";
        assertTrue(write(p).contains("AUTOSAR_00053.xsd"));
    }

    @Test
    public void readsForeignArxmlWithOtherPackageLayout() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\"><AR-PACKAGES><AR-PACKAGE>"
                + "<SHORT-NAME>Vendor</SHORT-NAME><AR-PACKAGES><AR-PACKAGE><SHORT-NAME>If</SHORT-NAME><ELEMENTS>"
                + "<SERVICE-INTERFACE><SHORT-NAME>DoorService</SHORT-NAME><MAJOR-VERSION>2</MAJOR-VERSION>"
                + "<NAMESPACES><SYMBOL-PROPS><SHORT-NAME>body</SHORT-NAME><SYMBOL>body</SYMBOL></SYMBOL-PROPS>"
                + "</NAMESPACES><EVENTS><VARIABLE-DATA-PROTOTYPE><SHORT-NAME>Open</SHORT-NAME>"
                + "<TYPE-TREF DEST=\"STD-CPP-IMPLEMENTATION-DATA-TYPE\">/AUTOSAR/StdTypes/uint8_t</TYPE-TREF>"
                + "</VARIABLE-DATA-PROTOTYPE></EVENTS></SERVICE-INTERFACE>"
                + "</ELEMENTS></AR-PACKAGE></AR-PACKAGES></AR-PACKAGE></AR-PACKAGES></AUTOSAR>";
        Project p = read(xml);
        ServiceInterface si = p.serviceInterfaces.get(0);
        assertEquals("DoorService", si.name);
        assertEquals(2, si.majorVersion);
        assertEquals("body", si.namespace);
        assertEquals("uint8", si.events.get(0).typeRef);
    }

    @Test
    public void rejectsExternalEntities() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<AUTOSAR xmlns=\"http://autosar.org/schema/r4.0\">&x;</AUTOSAR>";
        try {
            read(xxe);
            fail("DOCTYPE must be rejected");
        } catch (ArxmlException expected) {
            assertTrue(expected.getMessage().contains("Invalid ARXML"));
        }
    }

    @Test
    public void endpointsLiveInEthernetClusterAndMachineDesign() {
        String xml = write(Samples.radarFusion());
        assertTrue(xml.contains("<ETHERNET-PHYSICAL-CHANNEL>"));
        assertTrue(xml.contains("<STARTUP-CONFIG-SET>"));
        assertTrue(xml.contains("/RadarFusion/Network/EthernetCluster/EthernetChannel/AdasEcu_eth0"));
        assertTrue(xml.contains("<MACHINE-DESIGN-REF DEST=\"MACHINE-DESIGN\">"));
        Project p = read(xml);
        assertEquals("eth0", p.machines.get(0).endpoints.get(0).name);
        assertEquals("192.168.10.20", p.machines.get(1).endpoints.get(0).ipAddress);
    }

    @Test
    public void unsupportedElementsAreReportedNotSilentlyDropped() throws Exception {
        String xml = write(Samples.radarFusion()).replace("<ELEMENTS>",
                "<ELEMENTS><DDS-SERVICE-INTERFACE-DEPLOYMENT><SHORT-NAME>X</SHORT-NAME></DDS-SERVICE-INTERFACE-DEPLOYMENT>");
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("arxml");
        java.nio.file.Files.writeString(dir.resolve("a.arxml"), xml);
        ArxmlReader.Import imp = ArxmlReader.importFiles(dir);
        assertEquals(1, imp.files().size());
        assertTrue(imp.warnings().toString(), imp.warnings().stream()
                .anyMatch(w -> w.contains("DDS-SERVICE-INTERFACE-DEPLOYMENT") && w.contains("preserved unchanged")));
    }

    @Test(expected = ArxmlException.class)
    public void rejectsNonAutosarRoot() {
        read("<?xml version=\"1.0\"?><project/>");
    }
}
