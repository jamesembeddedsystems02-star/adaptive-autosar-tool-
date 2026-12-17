package com.araconfig.core.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.araconfig.core.model.Model;
import com.araconfig.core.model.Model.Asil;
import com.araconfig.core.model.Model.E2EProfile;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.SecureChannel;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Project;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Severity;
import com.araconfig.core.validation.Validator;

import java.util.List;
import org.junit.Before;
import org.junit.Test;

/** Each rule is shown to fire on a minimal mutation of the clean sample. */
public class ValidatorTest {

    private Project p;

    @Before
    public void setUp() {
        p = Samples.radarFusion();
    }

    private List<Diagnostic> run() {
        return Validator.validate(p);
    }

    private boolean fires(String rule) {
        return run().stream().anyMatch(d -> d.ruleId().equals(rule));
    }

    private ServiceInstance instance(String name) {
        return Project.find(p.instances, name).orElseThrow();
    }

    private Process process(String name) {
        return Project.find(p.processes, name).orElseThrow();
    }

    @Test
    public void sampleIsClean() {
        List<Diagnostic> d = run();
        assertTrue(d.toString(), d.isEmpty());
    }

    @Test
    public void duplicateNames() {
        p.dataTypes.add(new Model.DataType("ObjectList"));
        assertTrue(fires("CON-001"));
    }

    @Test
    public void unresolvedTypeReference() {
        p.serviceInterfaces.get(0).events.get(0).typeRef = "Missing";
        assertTrue(fires("CON-002"));
    }

    @Test
    public void invalidCppIdentifier() {
        p.serviceInterfaces.get(0).events.get(0).name = "class";
        assertTrue(fires("CON-013"));
    }

    @Test
    public void recursiveType() {
        p.dataTypes.get(1).members.get(0).typeRef = "RadarObject";
        assertTrue(fires("CON-024"));
    }

    @Test
    public void startupDependencyCycle() {
        process("RadarProc").dependsOn.add("FusionProc");
        assertTrue(fires("CON-066"));
    }

    @Test
    public void unknownFunctionGroupState() {
        process("RadarProc").stateDependencies.get(0).states.add("Flying");
        assertTrue(fires("CON-061"));
    }

    @Test
    public void someipIdRangesAndDuplicates() {
        p.deployments.get(0).events.get(0).eventId = 0x0005;
        assertTrue(fires("CON-074"));
        p.deployments.get(1).serviceId = p.deployments.get(0).serviceId;
        assertTrue(fires("CON-071"));
    }

    @Test
    public void undeployedEventHasSolvingAction() {
        p.deployments.get(0).events.clear();
        Diagnostic d = run().stream().filter(x -> x.ruleId().equals("CON-072")).findFirst().orElseThrow();
        d.fix().apply();
        assertFalse(fires("CON-072"));
    }

    @Test
    public void portKindAndInterfaceMismatch() {
        instance("RadarFrontRequired").kind = Model.PortKind.PROVIDED;
        assertTrue(fires("CON-080"));
    }

    @Test
    public void duplicateProvidedInstance() {
        ServiceInstance copy = new ServiceInstance("Dup");
        ServiceInstance src = instance("RadarFrontProvided");
        copy.deploymentRef = src.deploymentRef;
        copy.instanceId = src.instanceId;
        copy.processRef = src.processRef;
        copy.portRef = src.portRef;
        copy.endpointRef = src.endpointRef;
        p.instances.add(copy);
        assertTrue(fires("CON-086"));
    }

    @Test
    public void safetyRequiresSupervision() {
        p.supervisions.removeIf(s -> s.processRef.equals("RadarProc"));
        assertTrue(fires("FS-001"));
    }

    @Test
    public void safetyRequiresE2e() {
        instance("RadarFrontProvided").e2eProfile = E2EProfile.NONE;
        Diagnostic d = run().stream().filter(x -> x.ruleId().equals("FS-010")).findFirst().orElseThrow();
        assertEquals(Severity.ERROR, d.severity());
        d.fix().apply();
        assertFalse(fires("FS-010"));
    }

    @Test
    public void qmProviderForAsilConsumer() {
        p.components.get(0).asil = Asil.QM;
        assertTrue(fires("FS-011"));
    }

    @Test
    public void safetyDataNeedsRedundancy() {
        p.storages.get(0).redundancy = Model.Redundancy.NONE;
        assertTrue(fires("FS-020"));
    }

    @Test
    public void trustBoundaryNeedsSecureChannel() {
        instance("FusionProvided").secureChannel = SecureChannel.NONE;
        assertTrue(fires("CS-001"));
    }

    @Test
    public void missingIamGrantIsFixable() {
        p.grants.removeIf(g -> g.targetRef.equals("RadarFrontProvided"));
        Diagnostic d = run().stream().filter(x -> x.ruleId().equals("CS-002")).findFirst().orElseThrow();
        d.fix().apply();
        assertFalse(fires("CS-002"));
    }

    @Test
    public void rootProcessAndWeakKeys() {
        process("HmiProc").uid = 0;
        assertTrue(fires("CS-003"));
        p.keySlots.get(0).algorithm = "RSA";
        p.keySlots.get(0).keyLengthBits = 1024;
        assertTrue(fires("CS-012"));
        p.keySlots.get(0).exportable = true;
        assertTrue(fires("CS-010"));
    }

    @Test
    public void confidentialStorageMustBeEncrypted() {
        p.storages.get(0).holdsConfidentialData = true;
        assertTrue(fires("CS-020"));
    }
}
