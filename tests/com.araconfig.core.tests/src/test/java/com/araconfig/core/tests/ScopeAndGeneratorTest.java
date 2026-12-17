package com.araconfig.core.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.araconfig.core.gen.Generators;
import com.araconfig.core.gen.Scope;
import com.araconfig.core.model.Samples;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class ScopeAndGeneratorTest {

    @Test
    public void scopesResolveToProcesses() {
        var p = Samples.radarFusion();
        assertTrue(Scope.available(p).contains("Machine:AdasEcu"));
        assertEquals(Set.of("RadarProc", "FusionProc"), Scope.resolve(p, List.of("Machine:AdasEcu")));
        assertEquals(Set.of("HmiProc"), Scope.resolve(p, List.of("Executable:HmiExe")));
        assertEquals(3, Scope.resolve(p, List.of()).size());
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownScopeIsRejected() {
        Scope.resolve(Samples.radarFusion(), List.of("Machine:Nope"));
    }

    @Test
    public void generatesOnlySelectedGeneratorsAndScope() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        var o = new Generators.Options(List.of("exec-manifest", "vsomeip"), List.of(),
                List.of("Process:HmiProc"), Map.of("vsomeip", Map.of("log-level", "debug")));
        var r = Generators.generate(Samples.radarFusion(), dir, o);
        assertEquals(2, r.generators().size());
        assertTrue(Files.exists(dir.resolve("manifests/InfotainmentEcu/HmiProc/execution_manifest.json")));
        assertFalse(Files.exists(dir.resolve("manifests/AdasEcu/RadarProc/execution_manifest.json")));
        assertFalse(Files.exists(dir.resolve("include")));
        assertTrue(Files.readString(dir.resolve("vsomeip/InfotainmentEcu.json")).contains("\"debug\""));
        assertFalse(Files.exists(dir.resolve("vsomeip/AdasEcu.json")));
        assertTrue(Files.readString(dir.resolve("generation_report.html")).contains("Process:HmiProc"));
    }

    @Test
    public void scopeLimitsInterfacesToThoseUsed() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        var o = new Generators.Options(List.of("cpp-api"), List.of(), List.of("Process:RadarProc"), Map.of());
        Generators.generate(Samples.radarFusion(), dir, o);
        assertTrue(Files.exists(dir.resolve("include/radar/services/RadarService_skeleton.h")));
        assertFalse(Files.exists(dir.resolve("include/radar/services/FusionService_skeleton.h")));
    }

    @Test
    public void comConfigIsSplitIntoDesignAndRuntime() {
        Map<String, String> f = Generators.render(Samples.radarFusion());
        String design = f.get("manifests/AdasEcu/FusionProc/com_design.json");
        String runtime = f.get("manifests/AdasEcu/FusionProc/com_runtime.json");
        assertTrue(design.contains("\"role\": \"SKELETON\"") && design.contains("\"role\": \"PROXY\""));
        assertFalse(design.contains("udpPort"));
        assertTrue(runtime.contains("\"udpPort\": 30511") && runtime.contains("\"secureChannel\": \"TLS\""));
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownGeneratorArgumentIsRejected() {
        Generators.select(new Generators.Options(List.of(), List.of(), List.of(),
                Map.of("vsomeip", Map.of("colour", "red"))));
    }

    @Test
    public void appTemplatesOverwriteOnlyWhenAsked() throws Exception {
        Path dir = Files.createTempDirectory("gen");
        Generators.generate(Samples.radarFusion(), dir);
        Path main = dir.resolve("src/RadarProc/main.cpp");
        Files.writeString(main, "// mine\n");
        var keep = Generators.generate(Samples.radarFusion(), dir, Generators.Options.defaults());
        assertEquals("// mine\n", Files.readString(main));
        assertTrue(keep.generators().stream().anyMatch(g -> g.skipped().contains("src/RadarProc/main.cpp")));
        Generators.generate(Samples.radarFusion(), dir, new Generators.Options(List.of("app-templates"), List.of(),
                List.of(), Map.of("app-templates", Map.of("overwrite", "true"))));
        assertTrue(Files.readString(main).contains("int main()"));
    }
}
