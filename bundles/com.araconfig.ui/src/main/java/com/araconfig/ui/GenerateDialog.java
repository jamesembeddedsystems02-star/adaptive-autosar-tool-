package com.araconfig.ui;

import com.araconfig.core.gen.Generator;
import com.araconfig.core.gen.GeneratorRegistry;
import com.araconfig.core.gen.Generators;
import com.araconfig.core.gen.Scope;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.DirectoryDialog;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Generator configuration: generators, model scopes, output directory, stale-file handling. */
final class GenerateDialog extends Dialog {

    private final ArxmlEditor editor;
    private final Map<String, Button> generators = new LinkedHashMap<>();
    private final Map<String, Button> scopes = new LinkedHashMap<>();
    private Text output;
    private Text vsomeipLevel;
    private Button removeStale;
    private Path outputDir;
    private Generators.Options options;

    GenerateDialog(Shell parent, ArxmlEditor editor) {
        super(parent);
        this.editor = editor;
    }

    Path outputDir() {
        return outputDir;
    }

    Generators.Options options() {
        return options;
    }

    @Override
    protected void configureShell(Shell shell) {
        super.configureShell(shell);
        shell.setText("Generate - " + editor.getProject().name);
    }

    @Override
    protected boolean isResizable() {
        return true;
    }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite area = (Composite) super.createDialogArea(parent);
        area.setLayout(new GridLayout(2, true));

        Group gens = new Group(area, SWT.NONE);
        gens.setText("Generators");
        gens.setLayout(new GridLayout(1, false));
        gens.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        for (Generator g : GeneratorRegistry.all()) {
            Button b = new Button(gens, SWT.CHECK);
            b.setText(g.id());
            b.setToolTipText(g.description());
            b.setSelection(true);
            generators.put(g.id(), b);
        }
        Composite lvl = new Composite(gens, SWT.NONE);
        lvl.setLayout(new GridLayout(2, false));
        new Label(lvl, SWT.NONE).setText("vsomeip log-level");
        vsomeipLevel = new Text(lvl, SWT.BORDER);
        vsomeipLevel.setText("info");

        Group sc = new Group(area, SWT.NONE);
        sc.setText("Model scope (none selected = All)");
        sc.setLayout(new GridLayout(1, false));
        sc.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        for (String s : Scope.available(editor.getProject())) {
            if (Scope.ALL.equals(s)) {
                continue;
            }
            Button b = new Button(sc, SWT.CHECK);
            b.setText(s);
            scopes.put(s, b);
        }

        Composite out = new Composite(area, SWT.NONE);
        out.setLayout(new GridLayout(3, false));
        out.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
        new Label(out, SWT.NONE).setText("Output directory");
        output = new Text(out, SWT.BORDER);
        output.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        Path parentDir = editor.getFile().toAbsolutePath().getParent();
        output.setText(parentDir == null ? "gen" : parentDir.resolve("gen").toString());
        Button browse = new Button(out, SWT.PUSH);
        browse.setText("Browse...");
        browse.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            DirectoryDialog d = new DirectoryDialog(getShell());
            d.setFilterPath(output.getText());
            String s = d.open();
            if (s != null) {
                output.setText(s);
            }
        }));
        removeStale = new Button(area, SWT.CHECK);
        removeStale.setText("Remove stale files (only unmodified ones)");
        removeStale.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
        return area;
    }

    @Override
    protected void okPressed() {
        List<String> gens = new ArrayList<>();
        generators.forEach((id, b) -> {
            if (b.getSelection()) {
                gens.add(id);
            }
        });
        if (gens.isEmpty()) {
            MessageDialog.openWarning(getShell(), "Generate", "Select at least one generator.");
            return;
        }
        List<String> sel = new ArrayList<>();
        scopes.forEach((s, b) -> {
            if (b.getSelection()) {
                sel.add(s);
            }
        });
        if (output.getText().isBlank()) {
            MessageDialog.openWarning(getShell(), "Generate", "Choose an output directory.");
            return;
        }
        try {
            outputDir = Paths.get(output.getText().trim());
        } catch (java.nio.file.InvalidPathException e) {
            MessageDialog.openWarning(getShell(), "Generate", "Invalid output directory: " + e.getMessage());
            return;
        }
        Map<String, Map<String, String>> args = new LinkedHashMap<>();
        if (gens.contains("vsomeip") && !vsomeipLevel.getText().isBlank()) {
            args.put("vsomeip", Map.of("log-level", vsomeipLevel.getText().trim()));
        }
        options = new Generators.Options(gens, List.of(), sel, args, removeStale.getSelection());
        super.okPressed();
    }
}
