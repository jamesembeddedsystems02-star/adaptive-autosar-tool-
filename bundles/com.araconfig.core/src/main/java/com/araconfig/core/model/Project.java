package com.araconfig.core.model;

import com.araconfig.core.model.Model.Asil;
import com.araconfig.core.model.Model.CryptoKeySlot;
import com.araconfig.core.model.Model.DataType;
import com.araconfig.core.model.Model.Element;
import com.araconfig.core.model.Model.Executable;
import com.araconfig.core.model.Model.IamGrant;
import com.araconfig.core.model.Model.LogConfig;
import com.araconfig.core.model.Model.Machine;
import com.araconfig.core.model.Model.PersistencyStorage;
import com.araconfig.core.model.Model.PhmSupervision;
import com.araconfig.core.model.Model.Port;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Model.ServiceInstance;
import com.araconfig.core.model.Model.ServiceInterface;
import com.araconfig.core.model.Model.SomeipDeployment;
import com.araconfig.core.model.Model.SwComponent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Root of an Adaptive AUTOSAR project: owns every model element. */
public final class Project {

    /** AUTOSAR releases the ARXML writer can target, with their schema file. */
    public static final Map<String, String> RELEASE_SCHEMAS = new LinkedHashMap<>();

    static {
        RELEASE_SCHEMAS.put("R20-11", "AUTOSAR_00049.xsd");
        RELEASE_SCHEMAS.put("R21-11", "AUTOSAR_00050.xsd");
        RELEASE_SCHEMAS.put("R22-11", "AUTOSAR_00051.xsd");
        RELEASE_SCHEMAS.put("R23-11", "AUTOSAR_00052.xsd");
        RELEASE_SCHEMAS.put("R24-11", "AUTOSAR_00053.xsd");
    }

    /** Built-in primitive types and their C++ spelling. */
    public static final Map<String, String> BUILTIN_TYPES = new LinkedHashMap<>();

    static {
        BUILTIN_TYPES.put("bool", "bool");
        BUILTIN_TYPES.put("uint8", "std::uint8_t");
        BUILTIN_TYPES.put("uint16", "std::uint16_t");
        BUILTIN_TYPES.put("uint32", "std::uint32_t");
        BUILTIN_TYPES.put("uint64", "std::uint64_t");
        BUILTIN_TYPES.put("int8", "std::int8_t");
        BUILTIN_TYPES.put("int16", "std::int16_t");
        BUILTIN_TYPES.put("int32", "std::int32_t");
        BUILTIN_TYPES.put("int64", "std::int64_t");
        BUILTIN_TYPES.put("float32", "float");
        BUILTIN_TYPES.put("float64", "double");
        BUILTIN_TYPES.put("string", "ara::core::String");
    }

    public String name = "NewProject";
    public String autosarRelease = "R22-11";
    /** Top-level ARXML package. */
    public String packageRoot = "AraConfig";

    public final List<DataType> dataTypes = new ArrayList<>();
    public final List<ServiceInterface> serviceInterfaces = new ArrayList<>();
    public final List<SwComponent> components = new ArrayList<>();
    public final List<Executable> executables = new ArrayList<>();
    public final List<Machine> machines = new ArrayList<>();
    public final List<Process> processes = new ArrayList<>();
    public final List<SomeipDeployment> deployments = new ArrayList<>();
    public final List<ServiceInstance> instances = new ArrayList<>();
    public final List<LogConfig> logConfigs = new ArrayList<>();
    public final List<PersistencyStorage> storages = new ArrayList<>();
    public final List<PhmSupervision> supervisions = new ArrayList<>();
    public final List<CryptoKeySlot> keySlots = new ArrayList<>();
    public final List<IamGrant> grants = new ArrayList<>();
    /** Elements read from ARXML that AraConfig does not model; preserved verbatim. */
    public final List<Model.ForeignElement> foreign = new ArrayList<>();

    /**
     * Original ARXML path of every element read from a file. The writer uses it
     * to rewrite references inside {@link #foreign} elements when AraConfig's
     * package layout moves the referenced element.
     */
    public final java.util.Map<Object, String> importedPaths = new java.util.IdentityHashMap<>();

    /** Category name to list, in tree order; used by the UI and validation. */
    public Map<String, List<? extends Element>> categories() {
        Map<String, List<? extends Element>> m = new LinkedHashMap<>();
        m.put("Data Types", dataTypes);
        m.put("Service Interfaces", serviceInterfaces);
        m.put("SW Components", components);
        m.put("Executables", executables);
        m.put("Machines", machines);
        m.put("Processes", processes);
        m.put("SOME/IP Deployments", deployments);
        m.put("Service Instances", instances);
        m.put("Log and Trace", logConfigs);
        m.put("Persistency", storages);
        m.put("Platform Health Management", supervisions);
        m.put("Crypto Key Slots", keySlots);
        m.put("Identity and Access Management", grants);
        return m;
    }

    public static <T extends Element> Optional<T> find(List<T> list, String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (T e : list) {
            if (name.equals(e.name)) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    public boolean isTypeKnown(String typeRef) {
        return BUILTIN_TYPES.containsKey(typeRef) || find(dataTypes, typeRef).isPresent();
    }

    /** Resolves {@code Component.Port}. */
    public Optional<Port> findPort(String portRef) {
        if (portRef == null || !portRef.contains(".")) {
            return Optional.empty();
        }
        String comp = portRef.substring(0, portRef.indexOf('.'));
        String port = portRef.substring(portRef.indexOf('.') + 1);
        return find(components, comp).flatMap(c -> find(c.ports, port));
    }

    public Optional<SwComponent> rootComponent(Process p) {
        return find(executables, p.executableRef).flatMap(e -> find(components, e.rootComponentRef));
    }

    /** ASIL of a process = ASIL of the root component of its executable. */
    public Asil processAsil(Process p) {
        return rootComponent(p).map(c -> c.asil).orElse(Asil.QM);
    }

    public Optional<ServiceInterface> instanceInterface(ServiceInstance si) {
        return find(deployments, si.deploymentRef).flatMap(d -> find(serviceInterfaces, d.interfaceRef));
    }

    public Optional<Machine> instanceMachine(ServiceInstance si) {
        return find(processes, si.processRef).flatMap(p -> find(machines, p.machineRef));
    }
}
