package com.araconfig.ui;

import com.araconfig.core.gen.Generators;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.handlers.HandlerUtil;

/** Shift+F8: choose generators, scope and output, then generate (refused on validation errors). */
public class GenerateHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) {
        ArxmlEditor editor = Editors.active(event);
        if (editor == null) {
            return null;
        }
        Shell shell = HandlerUtil.getActiveShell(event);
        GenerateDialog dialog = new GenerateDialog(shell, editor);
        if (dialog.open() != Window.OK) {
            return null;
        }
        Generators.Result[] result = new Generators.Result[1];
        try {
            new ProgressMonitorDialog(shell).run(true, false, monitor -> {
                monitor.beginTask("Generating " + editor.getProject().name, -1);
                try {
                    result[0] = Generators.generate(editor.getProject(), dialog.outputDir(), dialog.options());
                } catch (IOException e) {
                    throw new InvocationTargetException(e);
                } finally {
                    monitor.done();
                }
            });
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Generators.ValidationFailedException) {
                ValidationView.validateAndShow(editor);
                MessageDialog.openError(shell, "Generation refused", cause.getMessage()
                        + "\n\nFix the errors in the AraConfig Validation view and generate again.");
            } else {
                MessageDialog.openError(shell, "Generation failed", String.valueOf(cause.getMessage())
                        + "\n\nThe output directory was restored to its previous state.");
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        Generators.Result r = result[0];
        StringBuilder sb = new StringBuilder();
        r.generators().forEach(g -> sb.append(g.id()).append(": ").append(g.files().size()).append(" file(s)")
                .append(g.skipped().isEmpty() ? "" : ", kept " + g.skipped().size() + " user file(s)").append('\n'));
        sb.append('\n').append(r.written().size()).append(" file(s) written for ").append(r.processes().size())
                .append(" process(es) into\n").append(dialog.outputDir());
        if (!r.stale().isEmpty()) {
            sb.append("\n\nStale files (no longer generated): ").append(r.stale().size())
                    .append(r.staleRemoved().isEmpty() ? "" : ", removed " + r.staleRemoved().size());
        }
        sb.append("\n\nReport: generation_report.html");
        MessageDialog.openInformation(shell, "Generation finished", sb.toString());
        return null;
    }
}
