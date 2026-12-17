package com.araconfig.ui.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.model.Model.PhmSupervision;
import com.araconfig.core.model.Model.Process;
import com.araconfig.core.model.Samples;
import com.araconfig.core.validation.Validator;
import com.araconfig.ui.AraConfigPerspective;
import com.araconfig.ui.ArxmlEditor;
import com.araconfig.ui.NewSampleHandler;
import com.araconfig.ui.ValidationView;

import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.handlers.IHandlerService;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * GUI smoke test in a running Eclipse workbench (issue #1): create, open, edit,
 * save, reopen, validate via the F8 command, apply solving actions.
 */
public class UiSmokeTest {

    private IWorkbenchPage page;
    private Path file;

    @Before
    public void setUp() throws Exception {
        IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        assertNotNull("workbench window", window);
        page = window.getActivePage();
        PlatformUI.getWorkbench().showPerspective(AraConfigPerspective.ID, window);
        file = Files.createTempDirectory("araconfig-ui").resolve("radar_fusion.arxml");
        ArxmlWriter.write(Samples.radarFusion(), file);
    }

    @After
    public void tearDown() {
        page.closeAllEditors(false);
    }

    @Test
    public void openEditSaveReopen() throws Exception {
        ArxmlEditor editor = NewSampleHandler.open(page, file);
        assertEquals(6, editor.getProject().dataTypes.size());
        assertTrue(editor.getImportWarnings().isEmpty());

        Process radar = editor.getProject().processes.get(0);
        assertTrue("tree must contain the process", editor.select(radar));
        assertTrue("property form must have controls", editor.formControlCount() > 10);

        radar.priority = 61;
        editor.markDirty();
        assertTrue(editor.isDirty());
        editor.doSave(new NullProgressMonitor());
        assertFalse(editor.isDirty());
        page.closeEditor(editor, false);

        ArxmlEditor again = NewSampleHandler.open(page, file);
        assertEquals(61, again.getProject().processes.get(0).priority);
    }

    @Test
    public void validateCommandAndSolvingActions() throws Exception {
        ArxmlEditor editor = NewSampleHandler.open(page, file);
        editor.getProject().supervisions.clear();
        editor.markDirty();

        IHandlerService handlers = PlatformUI.getWorkbench().getService(IHandlerService.class);
        page.activate(editor);
        handlers.executeCommand("com.araconfig.ui.validate", null);

        ValidationView view = (ValidationView) page.findView(ValidationView.ID);
        assertNotNull("validation view opened by F8 command", view);
        assertTrue(view.getDiagnostics().stream().anyMatch(d -> d.ruleId().equals("FS-001")));

        assertTrue(view.applyAllFixes() >= 2);
        assertFalse(Validator.hasErrors(Validator.validate(editor.getProject())));
        assertTrue(editor.getProject().supervisions.stream().map(s -> s.processRef)
                .anyMatch("RadarProc"::equals));
        assertTrue(editor.isDirty());
        editor.doSave(new NullProgressMonitor());

        ArxmlEditor again;
        page.closeEditor(editor, false);
        again = NewSampleHandler.open(page, file);
        PhmSupervision s = again.getProject().supervisions.get(0);
        assertNotNull(s);
        assertFalse(Validator.hasErrors(Validator.validate(again.getProject())));
    }
}
