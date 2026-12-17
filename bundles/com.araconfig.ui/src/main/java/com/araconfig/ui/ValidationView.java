package com.araconfig.ui;

import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Severity;
import com.araconfig.core.validation.Validator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.part.ViewPart;

/**
 * Validation results of the active project, grouped by standard. Double-click
 * a finding with a solving action to apply it (DaVinci-style quick fix).
 */
public class ValidationView extends ViewPart {

    public static final String ID = "com.araconfig.ui.validationView";

    private TableViewer viewer;
    private Label summary;
    private ArxmlEditor source;
    private List<Diagnostic> diagnostics = new ArrayList<>();

    /** Validates the editor's model and shows the result; returns the view (null if it cannot open). */
    public static ValidationView validateAndShow(ArxmlEditor editor) {
        List<Diagnostic> d = new ArrayList<>(Validator.validate(editor.getProject()));
        d.addAll(schemaFindings(editor));
        IWorkbenchPage page = editor.getSite() != null ? editor.getSite().getPage()
                : PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        try {
            ValidationView v = (ValidationView) page.showView(ID, null, IWorkbenchPage.VIEW_VISIBLE);
            v.show(editor, d);
            return v;
        } catch (PartInitException e) {
            return null;
        }
    }

    /**
     * AUTOSAR XSD findings for the file as saved on disk, when ARACONFIG_SCHEMA_DIR
     * names a folder with the licensed schemas; otherwise none.
     */
    static List<Diagnostic> schemaFindings(ArxmlEditor editor) {
        List<Diagnostic> out = new ArrayList<>();
        java.nio.file.Path dir = com.araconfig.core.arxml.SchemaValidator.fromEnvironment();
        if (dir == null) {
            return out;
        }
        try {
            for (com.araconfig.core.arxml.SchemaValidator.Finding f
                    : com.araconfig.core.arxml.SchemaValidator.validate(editor.getFile(), dir)) {
                out.add(new Diagnostic("XSD", "error".equals(f.severity()) ? Severity.ERROR : Severity.WARNING,
                        Diagnostic.Domain.CONSISTENCY, editor.getFile().getFileName() + ":" + f.line() + ":"
                                + f.column(), f.message() + (editor.isDirty() ? " (saved file; save to recheck)" : ""),
                        null));
            }
        } catch (com.araconfig.core.arxml.ArxmlException e) {
            out.add(new Diagnostic("XSD", Severity.WARNING, Diagnostic.Domain.CONSISTENCY,
                    editor.getFile().getFileName().toString(), e.getMessage(), null));
        }
        return out;
    }

    public List<Diagnostic> getDiagnostics() {
        return diagnostics;
    }

    public void show(ArxmlEditor editor, List<Diagnostic> d) {
        source = editor;
        diagnostics = d;
        if (viewer == null || viewer.getControl().isDisposed()) {
            return;
        }
        viewer.setInput(d.toArray());
        long e = d.stream().filter(x -> x.severity() == Severity.ERROR).count();
        long w = d.stream().filter(x -> x.severity() == Severity.WARNING).count();
        long fixes = d.stream().filter(x -> x.fix() != null).count();
        summary.setText(editor.getFile().getFileName() + ": " + e + " error(s), " + w + " warning(s)"
                + (fixes > 0 ? " - " + fixes + " with solving action (double-click to apply)" : ""));
        summary.getParent().layout();
    }

    /** Applies every available solving action until none is left (max 5 rounds). Returns how many. */
    public int applyAllFixes() {
        if (source == null) {
            return 0;
        }
        int applied = 0;
        for (int round = 0; round < 5; round++) {
            List<Diagnostic> fixable = Validator.validate(source.getProject()).stream()
                    .filter(x -> x.fix() != null).toList();
            if (fixable.isEmpty()) {
                break;
            }
            for (Diagnostic d : fixable) {
                d.fix().apply();
                applied++;
            }
        }
        if (applied > 0) {
            source.markDirty();
            source.refreshTree();
        }
        show(source, Validator.validate(source.getProject()));
        return applied;
    }

    @Override
    public void createPartControl(Composite parent) {
        parent.setLayout(new GridLayout(1, false));
        summary = new Label(parent, SWT.NONE);
        summary.setText("Press F8 in an AraConfig model editor to validate.");
        summary.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        viewer = new TableViewer(parent, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
        viewer.getTable().setHeaderVisible(true);
        viewer.getTable().setLinesVisible(true);
        viewer.getControl().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        viewer.setContentProvider(ArrayContentProvider.getInstance());
        column("Severity", 80, d -> d.severity().name());
        column("Rule", 80, Diagnostic::ruleId);
        column("Standard", 200, d -> d.domain().label);
        column("Element", 260, Diagnostic::element);
        column("Finding", 520, Diagnostic::message);
        column("Solving action", 240, d -> d.fix() == null ? "" : d.fix().description());
        viewer.addDoubleClickListener(e -> {
            Object o = viewer.getStructuredSelection().getFirstElement();
            if (!(o instanceof Diagnostic) || source == null) {
                return;
            }
            Diagnostic d = (Diagnostic) o;
            if (d.fix() == null) {
                MessageDialog.openInformation(getSite().getShell(), d.ruleId(),
                        d.message() + "\n\nNo automatic solving action: this needs an engineering decision.");
                return;
            }
            if (MessageDialog.openQuestion(getSite().getShell(), "Apply solving action",
                    d.ruleId() + ": " + d.fix().description() + "?")) {
                d.fix().apply();
                source.markDirty();
                source.refreshTree();
                show(source, Validator.validate(source.getProject()));
            }
        });
        viewer.setInput(diagnostics.toArray());
    }

    private void column(String title, int width, Function<Diagnostic, String> text) {
        TableViewerColumn c = new TableViewerColumn(viewer, SWT.NONE);
        c.getColumn().setText(title);
        c.getColumn().setWidth(width);
        c.setLabelProvider(new ColumnLabelProvider() {
            @Override
            public String getText(Object element) {
                return text.apply((Diagnostic) element);
            }

            @Override
            public Color getForeground(Object element) {
                Diagnostic d = (Diagnostic) element;
                if ("Severity".equals(title) && d.severity() == Severity.ERROR) {
                    return viewer.getControl().getDisplay().getSystemColor(SWT.COLOR_RED);
                }
                return null;
            }
        });
    }

    @Override
    public void setFocus() {
        viewer.getControl().setFocus();
    }
}
