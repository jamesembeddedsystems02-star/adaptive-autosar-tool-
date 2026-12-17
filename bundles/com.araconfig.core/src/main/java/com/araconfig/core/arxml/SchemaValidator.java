package com.araconfig.core.arxml;

import com.araconfig.core.model.Project;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.sax.SAXSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;

/**
 * Validates ARXML against the official AUTOSAR XML schema of its release.
 *
 * <p>The schemas are not distributed with AraConfig: point it at a directory
 * holding your licensed copies ({@code AUTOSAR_00051.xsd} for R22-11 and so
 * on, see {@link Project#RELEASE_SCHEMAS}), with {@code --schema-dir} or the
 * environment variable {@code ARACONFIG_SCHEMA_DIR}. The release of a file is
 * taken from its {@code xsi:schemaLocation}; files for an unsupported release
 * are rejected. Every finding carries file, line and column.
 *
 * <p>Schema loading only reads local files below the schema directory; the
 * instance documents are parsed without DTDs or external entities.
 */
public final class SchemaValidator {

    /** Environment variable naming the schema directory. */
    public static final String ENV = "ARACONFIG_SCHEMA_DIR";

    /** One schema finding. */
    public record Finding(String file, int line, int column, String severity, String message) {
        @Override
        public String toString() {
            return file + ":" + line + ":" + column + ": " + severity + ": " + message;
        }
    }

    private static final Map<Path, Schema> CACHE = new ConcurrentHashMap<>();

    private SchemaValidator() {
    }

    /** Schema directory from the environment, or null. */
    public static Path fromEnvironment() {
        String s = System.getenv(ENV);
        return s == null || s.isBlank() ? null : Path.of(s);
    }

    /** AUTOSAR release named by a schema file name ({@code AUTOSAR_00051.xsd} to R22-11), or null. */
    public static String releaseOfSchema(String xsdName) {
        for (Map.Entry<String, String> e : Project.RELEASE_SCHEMAS.entrySet()) {
            if (e.getValue().equals(xsdName)) {
                return e.getKey();
            }
        }
        return null;
    }

    /**
     * Schema file name from the root element's {@code xsi:schemaLocation}
     * (last token, without directories), or null when the attribute is absent.
     */
    public static String declaredSchema(byte[] xml) {
        XMLInputFactory f = XMLInputFactory.newFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XMLStreamReader r = null;
        try {
            r = f.createXMLStreamReader(new ByteArrayInputStream(xml));
            while (r.hasNext()) {
                if (r.next() == XMLStreamConstants.START_ELEMENT) {
                    String loc = r.getAttributeValue(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "schemaLocation");
                    if (loc == null || loc.isBlank()) {
                        return null;
                    }
                    String[] tokens = loc.trim().split("\\s+");
                    String last = tokens[tokens.length - 1];
                    return last.substring(Math.max(last.lastIndexOf('/'), last.lastIndexOf('\\')) + 1);
                }
            }
            return null;
        } catch (XMLStreamException e) {
            throw new ArxmlException("Invalid ARXML: " + e.getMessage(), e);
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (XMLStreamException ignored) {
                    // in-memory stream
                }
            }
        }
    }

    /** Validates a file on disk against the schema of the release it declares. */
    public static List<Finding> validate(Path file, Path schemaDir) {
        try {
            return validate(Files.readAllBytes(file), null, schemaDir, file.toString());
        } catch (IOException e) {
            throw new ArxmlException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * Validates ARXML bytes.
     *
     * @param release  the release the document must conform to; null to use the declared one
     * @param name     file name used in findings
     */
    public static List<Finding> validate(byte[] xml, String release, Path schemaDir, String name) {
        List<Finding> out = new ArrayList<>();
        String declared = declaredSchema(xml);
        String declaredRelease = declared == null ? null : releaseOfSchema(declared);
        if (declared == null) {
            out.add(new Finding(name, 1, 1, "error", "No xsi:schemaLocation on the AUTOSAR element; the AUTOSAR "
                    + "release cannot be determined"));
            return out;
        }
        if (declaredRelease == null) {
            out.add(new Finding(name, 1, 1, "error", "Unsupported AUTOSAR schema " + declared + "; supported: "
                    + Project.RELEASE_SCHEMAS));
            return out;
        }
        if (release != null && !release.equals(declaredRelease)) {
            out.add(new Finding(name, 1, 1, "error", "Document declares " + declaredRelease + " (" + declared
                    + ") but " + release + " is required"));
            return out;
        }
        Schema schema = schema(schemaDir, declaredRelease);
        Validator v = schema.newValidator();
        try {
            v.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            v.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (SAXException e) {
            throw new IllegalStateException("XML validator lacks JAXP 1.5 access properties", e);
        }
        v.setErrorHandler(new ErrorHandler() {
            @Override
            public void warning(SAXParseException e) {
                out.add(finding(name, "warning", e));
            }

            @Override
            public void error(SAXParseException e) {
                out.add(finding(name, "error", e));
            }

            @Override
            public void fatalError(SAXParseException e) {
                out.add(finding(name, "error", e));
            }
        });
        try {
            v.validate(new SAXSource(secureReader(), new InputSource(new ByteArrayInputStream(xml))));
        } catch (SAXParseException e) {
            // already reported through the error handler
            if (out.isEmpty()) {
                out.add(finding(name, "error", e));
            }
        } catch (SAXException | IOException e) {
            out.add(new Finding(name, 0, 0, "error", e.getMessage()));
        }
        return out;
    }

    public static boolean hasErrors(List<Finding> findings) {
        return findings.stream().anyMatch(f -> "error".equals(f.severity()));
    }

    private static Finding finding(String name, String severity, SAXParseException e) {
        return new Finding(name, e.getLineNumber(), e.getColumnNumber(), severity, e.getMessage());
    }

    private static XMLReader secureReader() {
        try {
            SAXParserFactory f = SAXParserFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            return f.newSAXParser().getXMLReader();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot create a secure XML parser", e);
        }
    }

    /** Loads (and caches) the schema of a release from the schema directory. */
    static Schema schema(Path schemaDir, String release) {
        if (schemaDir == null) {
            throw new ArxmlException("No schema directory: pass --schema-dir DIR or set " + ENV
                    + " to the folder with your licensed AUTOSAR schemas");
        }
        String xsd = Project.RELEASE_SCHEMAS.get(release);
        if (xsd == null) {
            throw new ArxmlException("Unsupported AUTOSAR release " + release);
        }
        Path file = schemaDir.resolve(xsd).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new ArxmlException("Schema " + xsd + " for " + release + " not found in " + schemaDir
                    + " (AraConfig does not ship AUTOSAR schemas; copy your licensed file there)");
        }
        return CACHE.computeIfAbsent(file, f -> {
            try {
                SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
                sf.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                sf.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "file");
                sf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                try {
                    // AUTOSAR schemas use large maxOccurs values that the secure-processing default rejects
                    sf.setProperty("http://www.oracle.com/xml/jaxp/properties/maxOccurLimit", 0);
                } catch (SAXException notSupported) {
                    // other JAXP implementations have no such limit
                }
                try (InputStream in = Files.newInputStream(f)) {
                    return sf.newSchema(new javax.xml.transform.stream.StreamSource(in, f.toUri().toString()));
                }
            } catch (SAXException | IOException e) {
                throw new ArxmlException("Cannot load schema " + f + ": " + e.getMessage(), e);
            }
        });
    }
}
