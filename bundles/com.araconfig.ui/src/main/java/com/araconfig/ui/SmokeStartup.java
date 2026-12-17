package com.araconfig.ui;

import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Validator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IStartup;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

/**
 * Packaged-application smoke test, active only with
 * {@code -Daraconfig.smoke=<result file>}: after the workbench is up it creates
 * the sample project, opens it in the model editor, edits and saves it,
 * reopens and validates it, writes {@code OK ...} or {@code FAIL ...} to the
 * result file and closes the workbench. Without the property it does nothing.
 */
public class SmokeStartup implements IStartup {

    @Override
    public void earlyStartup() {
        String result = System.getProperty("araconfig.smoke");
        if (result == null || result.isBlank()) {
            return;
        }
        Path out = Paths.get(result);
        Display.getDefault().asyncExec(() -> {
            IWorkbench wb = PlatformUI.getWorkbench();
            String verdict;
            try {
                IWorkbenchPage page = wb.getActiveWorkbenchWindow().getActivePage();
                Path file = Files.createTempDirectory("araconfig-smoke").resolve("radar_fusion.arxml");
                ArxmlWriter.write(Samples.radarFusion(), file);
                ArxmlEditor editor = NewSampleHandler.open(page, file);
                editor.getProject().processes.get(0).priority = 61;
                editor.markDirty();
                editor.doSave(new NullProgressMonitor());
                page.closeEditor(editor, false);
                ArxmlEditor again = NewSampleHandler.open(page, file);
                int priority = again.getProject().processes.get(0).priority;
                int findings = Validator.validate(again.getProject()).size();
                ValidationView view = ValidationView.validateAndShow(again);
                verdict = (priority == 61 && findings == 0 && view != null ? "OK" : "FAIL")
                        + " perspective=" + page.getPerspective().getId() + " priority=" + priority
                        + " findings=" + findings + " validationView=" + (view != null);
            } catch (Exception | AssertionError e) {
                verdict = "FAIL " + e;
            }
            try {
                Files.writeString(out, verdict + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                System.err.println("araconfig.smoke: cannot write " + out + ": " + e);
            }
            wb.close();
        });
    }
}
