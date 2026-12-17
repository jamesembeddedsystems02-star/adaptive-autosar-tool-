package com.araconfig.ui;

import com.araconfig.core.arxml.ArxmlException;
import com.araconfig.core.arxml.ArxmlReader;
import com.araconfig.core.arxml.ArxmlWriter;
import com.araconfig.core.model.Model;
import com.araconfig.core.model.Project;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IURIEditorInput;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.part.EditorPart;

/**
 * Model editor for an AraConfig project stored as ARXML: the model tree on the
 * left (categories, elements and their nested lists), a property form on the
 * right. Save writes ARXML atomically and re-runs validation.
 */
public class ArxmlEditor extends EditorPart {

    public static final String ID = "com.araconfig.ui.arxmlEditor";

    private Project project;
    private Path file;
    private List<String> importWarnings = List.of();
    private boolean dirty;
    private TreeViewer tree;
    private ScrolledComposite scroller;
    private Composite form;

    // ------------------------------------------------------------------ API (also used by tests)
    public Project getProject() {
        return project;
    }

    public Path getFile() {
        return file;
    }

    public List<String> getImportWarnings() {
        return importWarnings;
    }

    public void markDirty() {
        if (!dirty) {
            dirty = true;
            firePropertyChange(PROP_DIRTY);
        }
    }

    public void refreshTree() {
        if (tree != null && !tree.getControl().isDisposed()) {
            tree.refresh(true);
        }
    }

    /** Selects the tree node of {@code element} and shows its form; false if not found. */
    public boolean select(Object element) {
        for (ModelNode root : ModelNode.roots(project)) {
            ModelNode n = find(root, element);
            if (n != null) {
                tree.setSelection(new StructuredSelection(n), true);
                showForm(n.value());
                return true;
            }
        }
        return false;
    }

    /** Number of controls in the current property form (test support). */
    public int formControlCount() {
        return form == null || form.isDisposed() ? 0 : form.getChildren().length;
    }

    private static ModelNode find(ModelNode n, Object element) {
        if (n.kind() == ModelNode.Kind.OBJECT && n.value() == element) {
            return n;
        }
        for (ModelNode c : n.children()) {
            ModelNode f = find(c, element);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ EditorPart
    @Override
    public void init(IEditorSite site, IEditorInput input) throws PartInitException {
        setSite(site);
        setInput(input);
        file = resolve(input);
        try {
            ArxmlReader.Import imp = ArxmlReader.importFiles(file);
            project = imp.project();
            importWarnings = imp.warnings();
        } catch (ArxmlException e) {
            throw new PartInitException("Cannot open " + file + ": " + e.getMessage(), e);
        }
        setPartName(file.getFileName().toString());
        setTitleToolTip(file.toString());
    }

    private static Path resolve(IEditorInput input) throws PartInitException {
        if (input instanceof IFileEditorInput) {
            IFile f = ((IFileEditorInput) input).getFile();
            if (f.getLocation() != null) {
                return f.getLocation().toFile().toPath();
            }
        }
        if (input instanceof IURIEditorInput) {
            return Paths.get(((IURIEditorInput) input).getURI());
        }
        throw new PartInitException("Unsupported editor input: " + input.getName());
    }

    @Override
    public void createPartControl(Composite parent) {
        SashForm sash = new SashForm(parent, SWT.HORIZONTAL);
        tree = new TreeViewer(sash, SWT.BORDER | SWT.SINGLE | SWT.V_SCROLL | SWT.H_SCROLL);
        tree.setContentProvider(new ITreeContentProvider() {
            @Override
            public Object[] getElements(Object input) {
                return ModelNode.roots((Project) input).toArray();
            }

            @Override
            public Object[] getChildren(Object parentElement) {
                return ((ModelNode) parentElement).children().toArray();
            }

            @Override
            public Object getParent(Object element) {
                return ((ModelNode) element).parent();
            }

            @Override
            public boolean hasChildren(Object element) {
                return ((ModelNode) element).hasChildren();
            }
        });
        tree.setLabelProvider(new LabelProvider() {
            @Override
            public String getText(Object element) {
                return ((ModelNode) element).label();
            }
        });
        tree.setUseHashlookup(false);
        tree.setInput(project);
        tree.addSelectionChangedListener(e -> {
            Object sel = ((IStructuredSelection) e.getSelection()).getFirstElement();
            if (sel instanceof ModelNode && ((ModelNode) sel).kind() == ModelNode.Kind.OBJECT) {
                showForm(((ModelNode) sel).value());
            } else {
                showForm(null);
            }
        });
        contextMenu();

        scroller = new ScrolledComposite(sash, SWT.V_SCROLL | SWT.H_SCROLL | SWT.BORDER);
        scroller.setExpandHorizontal(true);
        scroller.setExpandVertical(true);
        sash.setWeights(new int[] {35, 65});
        showForm(null);
        if (!importWarnings.isEmpty()) {
            getSite().getShell().getDisplay().asyncExec(() -> MessageDialog.openWarning(getSite().getShell(),
                    "Import warnings", String.join("\n", importWarnings.subList(0, Math.min(15,
                            importWarnings.size())))));
        }
    }

    private void showForm(Object obj) {
        if (form != null && !form.isDisposed()) {
            form.dispose();
        }
        form = new Composite(scroller, SWT.NONE);
        if (obj == null) {
            form.setLayout(new org.eclipse.swt.layout.GridLayout());
            org.eclipse.swt.widgets.Label hint = new org.eclipse.swt.widgets.Label(form, SWT.WRAP);
            hint.setText("Select an element to edit it. Right-click a category or list to add elements.\n"
                    + "F8 validates, Shift+F8 generates.");
        } else {
            PropertyForm.build(form, obj, project, nameChanged -> {
                markDirty();
                if (nameChanged) {
                    refreshTree();
                }
            });
        }
        scroller.setContent(form);
        scroller.setMinSize(form.computeSize(SWT.DEFAULT, SWT.DEFAULT));
        form.layout(true, true);
    }

    private void contextMenu() {
        MenuManager menu = new MenuManager();
        menu.setRemoveAllWhenShown(true);
        menu.addMenuListener(m -> {
            Object sel = tree.getStructuredSelection().getFirstElement();
            if (!(sel instanceof ModelNode)) {
                return;
            }
            ModelNode n = (ModelNode) sel;
            boolean preserved = n.itemType() == com.araconfig.core.model.Model.ForeignElement.class;
            if (n.kind() != ModelNode.Kind.OBJECT && !preserved) {
                m.add(new Action("Add " + n.itemType().getSimpleName()) {
                    @Override
                    public void run() {
                        add(n);
                    }
                });
            } else if (n.kind() == ModelNode.Kind.OBJECT) {
                m.add(new Action("Delete " + ModelNode.objectLabel(n.value())) {
                    @Override
                    public void run() {
                        n.list().remove(n.value());
                        markDirty();
                        refreshTree();
                        showForm(null);
                    }
                });
            }
        });
        Control c = tree.getControl();
        c.setMenu(menu.createContextMenu(c));
    }

    private void add(ModelNode listNode) {
        try {
            Object item = ModelNode.newItem(listNode.itemType(), listNode.list());
            listNode.list().add(item);
            markDirty();
            refreshTree();
            tree.setExpandedState(listNode, true);
            select(item);
        } catch (ReflectiveOperationException e) {
            MessageDialog.openError(getSite().getShell(), "Add element", "Cannot create element: " + e);
        }
    }

    @Override
    public void doSave(IProgressMonitor monitor) {
        try {
            ArxmlWriter.write(project, file);
        } catch (ArxmlException e) {
            MessageDialog.openError(getSite().getShell(), "Save failed",
                    e.getMessage() + "\n\nThe file on disk was not changed.");
            if (monitor != null) {
                monitor.setCanceled(true);
            }
            return;
        }
        dirty = false;
        firePropertyChange(PROP_DIRTY);
        IEditorInput in = getEditorInput();
        if (in instanceof IFileEditorInput) {
            try {
                ((IFileEditorInput) in).getFile().refreshLocal(IResource.DEPTH_ZERO, monitor);
            } catch (CoreException e) {
                // the file was written; the workspace view refreshes on its own later
            }
        }
        ValidationView.validateAndShow(this);
    }

    @Override
    public void doSaveAs() {
        // Save As is not offered; projects are saved in place.
    }

    @Override
    public boolean isDirty() {
        return dirty;
    }

    @Override
    public boolean isSaveAsAllowed() {
        return false;
    }

    @Override
    public void setFocus() {
        tree.getControl().setFocus();
    }

    /** Element count for the status of the validation view. */
    int elementCount() {
        int n = 0;
        for (List<? extends Model.Element> l : project.categories().values()) {
            n += l.size();
        }
        return n;
    }
}
