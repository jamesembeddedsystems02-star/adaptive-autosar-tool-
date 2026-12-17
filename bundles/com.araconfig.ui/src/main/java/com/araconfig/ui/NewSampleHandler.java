package com.araconfig.ui;

import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.model.Samples;

import java.nio.file.Path;
import java.nio.file.Paths;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.filesystem.EFS;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.ide.FileStoreEditorInput;

/** Creates the radar-fusion sample project at a chosen path and opens it. */
public class NewSampleHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) {
        Shell shell = HandlerUtil.getActiveShell(event);
        FileDialog fd = new FileDialog(shell, SWT.SAVE);
        fd.setText("New AraConfig sample project");
        fd.setFilterExtensions(new String[] {"*.arxml"});
        fd.setFileName("radar_fusion.arxml");
        fd.setOverwrite(true);
        String chosen = fd.open();
        if (chosen == null) {
            return null;
        }
        Path path = Paths.get(chosen);
        try {
            ArxmlWriter.write(Samples.radarFusion(), path);
            open(HandlerUtil.getActiveWorkbenchWindow(event).getActivePage(), path);
        } catch (ArxmlException | PartInitException e) {
            MessageDialog.openError(shell, "New sample project", e.getMessage());
        }
        return null;
    }

    /** Opens an ARXML file in the AraConfig model editor. */
    public static ArxmlEditor open(IWorkbenchPage page, Path path) throws PartInitException {
        return (ArxmlEditor) page.openEditor(
                new FileStoreEditorInput(EFS.getLocalFileSystem().getStore(path.toUri())), ArxmlEditor.ID);
    }
}
