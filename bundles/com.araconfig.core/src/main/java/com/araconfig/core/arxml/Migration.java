package com.araconfig.core.arxml;

import com.araconfig.core.model.Project;

import java.io.ByteArrayInputStream;
import java.util.Arrays;

/**
 * Release migration (export with another AUTOSAR release) with a loss check:
 * the exported document is read back and written again; if that second
 * serialisation differs, something did not survive and the export is refused.
 */
public final class Migration {

    private Migration() {
    }

    /** Thrown when a round trip through the target release would lose data. */
    public static final class LossException extends ArxmlException {
        private static final long serialVersionUID = 1L;

        LossException(String message) {
            super(message);
        }
    }

    /**
     * Serialises {@code project} for {@code release} and verifies the round trip.
     * The project's own release is left unchanged.
     */
    public static byte[] export(Project project, String release) {
        if (!Project.RELEASE_SCHEMAS.containsKey(release)) {
            throw new ArxmlException("Unsupported AUTOSAR release " + release + " (supported: "
                    + String.join(", ", Project.RELEASE_SCHEMAS.keySet()) + ")");
        }
        String original = project.autosarRelease;
        byte[] first;
        try {
            project.autosarRelease = release;
            first = ArxmlWriter.toBytes(project);
        } finally {
            project.autosarRelease = original;
        }
        Project back = ArxmlReader.read(new ByteArrayInputStream(first));
        byte[] second = ArxmlWriter.toBytes(back);
        if (!Arrays.equals(first, second)) {
            int i = 0;
            while (i < Math.min(first.length, second.length) && first[i] == second[i]) {
                i++;
            }
            int line = 1;
            for (int k = 0; k < i && k < first.length; k++) {
                if (first[k] == '\n') {
                    line++;
                }
            }
            throw new LossException("Export to " + release + " is not lossless: re-reading the result changes it "
                    + "from line " + line + " on; nothing was written");
        }
        return first;
    }
}
