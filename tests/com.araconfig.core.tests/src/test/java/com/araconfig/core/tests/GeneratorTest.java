package com.araconfig.core.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.araconfig.core.gen.Generators;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.Test;

public class GeneratorTest {

    @Test
    public void rendersExpectedArtefacts() {
        Map<String, String> files = Generators.render(Samples.radarFusion());
        for (String f : new String[] {"include/radar/services/RadarService_proxy.h",
                "include/radar/services/RadarService_skeleton.h", "include/radar/types/RadarObject.h",
                "test/RadarService_test.cpp", "src/FusionProc/main.cpp", "CMakeLists.txt",
                "manifests/AdasEcu/FusionProc/execution_manifest.json", "vsomeip/AdasEcu.json"}) {
            assertTrue("missing " + f, files.containsKey(f));
        }
        String common = files.get("include/radar/services/RadarService_common.h");
        assertTrue(common.contains("kServiceId{0x1101U}"));
        assertTrue(common.contains("kObjectsEventId{0x8001U}"));
        assertTrue(common.contains("struct CalibrateOutput final"));
    }

    @Test
    public void generatedCodeAvoidsBannedConstructs() {
        for (Map.Entry<String, String> e : Generators.render(Samples.radarFusion()).entrySet()) {
            if (!e.getKey().startsWith("include/")) {
                continue;
            }
            String c = e.getValue();
            assertFalse(e.getKey() + " uses throw", c.contains("throw "));
            assertFalse(e.getKey() + " uses #define", c.replaceAll("#define [A-Z0-9_]+_H_\\n", "").contains("#define"));
            assertFalse(e.getKey() + " uses plain int", c.matches("(?s).*\\bint\\s+\\w+.*"));
            assertFalse(e.getKey() + " uses goto", c.contains("goto "));
        }
    }

    @Test
    public void outputIsDeterministic() {
        assertEquals(Generators.render(Samples.radarFusion()), Generators.render(Samples.radarFusion()));
    }

    @Test
    public void refusesInvalidModel() throws Exception {
        Project p = Samples.radarFusion();
        p.supervisions.clear();
        Path dir = Files.createTempDirectory("gen");
        try {
            Generators.generate(p, dir);
            fail("generation must be refused");
        } catch (Generators.ValidationFailedException expected) {
            assertTrue(expected.diagnostics().stream().anyMatch(d -> d.ruleId().equals("FS-001")));
        }
    }

    @Test
    public void keepsUserEditedApplicationCode() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        Generators.generate(Samples.radarFusion(), dir);
        Path main = dir.resolve("src/FusionProc/main.cpp");
        Files.writeString(main, "// my code\n");
        Generators.generate(Samples.radarFusion(), dir);
        assertEquals("// my code\n", Files.readString(main));
        assertTrue(Files.readString(dir.resolve("generation_log.json")).contains("\"files\""));
    }
}
