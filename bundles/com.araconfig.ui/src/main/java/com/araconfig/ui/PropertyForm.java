package com.araconfig.ui;

import com.araconfig.core.model.Project;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;

/**
 * Generic form for one model object, built from its public fields:
 * text for strings and numbers (hex for ids), check boxes, combos for enums,
 * comma-separated text for scalar lists and editable combos with candidates
 * for references ({@code ...Ref} fields), like DaVinci's reference pickers.
 */
final class PropertyForm {

    /** Called after every accepted change; {@code nameChanged} when the label may differ. */
    interface Listener {
        void changed(boolean nameChanged);
    }

    private PropertyForm() {
    }

    static void build(Composite parent, Object obj, Project project, Listener listener) {
        GridLayout layout = new GridLayout(2, false);
        layout.marginWidth = 12;
        layout.marginHeight = 12;
        layout.horizontalSpacing = 12;
        parent.setLayout(layout);
        Label title = new Label(parent, SWT.NONE);
        title.setText(obj.getClass().getSimpleName() + ": " + ModelNode.objectLabel(obj));
        title.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
        if (obj instanceof com.araconfig.core.model.Model.ForeignElement) {
            com.araconfig.core.model.Model.ForeignElement fe = (com.araconfig.core.model.Model.ForeignElement) obj;
            readOnly(parent, "tag", fe.tag, false);
            readOnly(parent, "package", fe.packagePath, false);
            readOnly(parent, "xml", fe.xml, true);
            Label note = new Label(parent, SWT.WRAP);
            note.setText("Not modelled by AraConfig: kept unchanged and written back on save. "
                    + "References to elements AraConfig moves are updated automatically.");
            note.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
            return;
        }
        for (Field f : obj.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            if (Modifier.isFinal(f.getModifiers()) && !List.class.isAssignableFrom(f.getType())) {
                continue;
            }
            Class<?> t = f.getType();
            boolean list = List.class.isAssignableFrom(t);
            if (list && !ModelNode.isScalar(ModelNode.itemType(f))) {
                continue;
            }
            if (!list && !ModelNode.isScalar(t)) {
                continue;
            }
            Label l = new Label(parent, SWT.NONE);
            l.setText(f.getName());
            l.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
            try {
                if (t == boolean.class) {
                    checkbox(parent, obj, f, listener);
                } else if (t.isEnum()) {
                    enumCombo(parent, obj, f, listener);
                } else if (list) {
                    listText(parent, obj, f, listener);
                } else if (t == String.class && f.getName().endsWith("Ref")) {
                    refCombo(parent, obj, f, project, listener);
                } else {
                    text(parent, obj, f, listener);
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static void readOnly(Composite parent, String label, String value, boolean multi) {
        Label l = new Label(parent, SWT.NONE);
        l.setText(label);
        l.setLayoutData(new GridData(SWT.BEGINNING, multi ? SWT.BEGINNING : SWT.CENTER, false, false));
        Text t = new Text(parent, SWT.BORDER | SWT.READ_ONLY | (multi ? SWT.MULTI | SWT.WRAP | SWT.V_SCROLL : 0));
        t.setText(value);
        GridData gd = new GridData(SWT.FILL, multi ? SWT.FILL : SWT.CENTER, true, multi);
        if (multi) {
            gd.heightHint = 240;
            gd.widthHint = 500;
        }
        t.setLayoutData(gd);
    }

    private static GridData fill() {
        return new GridData(SWT.FILL, SWT.CENTER, true, false);
    }

    private static boolean hex(Field f) {
        return f.getName().endsWith("Id") && !"vlanId".equals(f.getName());
    }

    private static String show(Field f, Object v) {
        if (v instanceof Integer && hex(f)) {
            return String.format("0x%04X", (Integer) v);
        }
        return String.valueOf(v);
    }

    private static void mark(Text t, boolean ok) {
        t.setBackground(ok ? null : t.getDisplay().getSystemColor(SWT.COLOR_YELLOW));
        t.setToolTipText(ok ? null : "Invalid value; not applied");
    }

    private static void text(Composite parent, Object obj, Field f, Listener listener) throws IllegalAccessException {
        Text t = new Text(parent, SWT.BORDER);
        t.setLayoutData(fill());
        t.setText(show(f, f.get(obj)));
        t.addModifyListener(e -> {
            String s = t.getText().trim();
            try {
                Class<?> type = f.getType();
                if (type == String.class) {
                    f.set(obj, t.getText());
                } else if (type == int.class) {
                    f.setInt(obj, Integer.decode(s));
                } else if (type == long.class) {
                    f.setLong(obj, Long.decode(s));
                }
                mark(t, true);
                listener.changed("name".equals(f.getName()));
            } catch (NumberFormatException | IllegalAccessException ex) {
                mark(t, false);
            }
        });
    }

    private static void checkbox(Composite parent, Object obj, Field f, Listener listener)
            throws IllegalAccessException {
        Button b = new Button(parent, SWT.CHECK);
        b.setSelection(f.getBoolean(obj));
        b.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            try {
                f.setBoolean(obj, b.getSelection());
                listener.changed(false);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException(ex);
            }
        }));
    }

    private static void enumCombo(Composite parent, Object obj, Field f, Listener listener)
            throws IllegalAccessException {
        Combo c = new Combo(parent, SWT.READ_ONLY | SWT.DROP_DOWN);
        c.setLayoutData(fill());
        Object[] constants = f.getType().getEnumConstants();
        for (Object k : constants) {
            c.add(((Enum<?>) k).name());
        }
        c.setText(((Enum<?>) f.get(obj)).name());
        c.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            try {
                f.set(obj, constants[c.getSelectionIndex()]);
                listener.changed(false);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException(ex);
            }
        }));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void listText(Composite parent, Object obj, Field f, Listener listener)
            throws IllegalAccessException {
        Text t = new Text(parent, SWT.BORDER);
        t.setLayoutData(fill());
        List<Object> values = (List<Object>) f.get(obj);
        List<String> shown = new ArrayList<>();
        values.forEach(v -> shown.add(v instanceof Enum ? ((Enum<?>) v).name() : String.valueOf(v)));
        t.setText(String.join(", ", shown));
        t.setToolTipText("Comma-separated");
        Class<?> item = ModelNode.itemType(f);
        t.addModifyListener(e -> {
            List<Object> parsed = new ArrayList<>();
            try {
                for (String s : t.getText().split(",")) {
                    String v = s.trim();
                    if (v.isEmpty()) {
                        continue;
                    }
                    if (item == Integer.class) {
                        parsed.add(Integer.decode(v));
                    } else if (item.isEnum()) {
                        parsed.add(Enum.valueOf((Class<Enum>) item, v.toUpperCase(Locale.ROOT)));
                    } else {
                        parsed.add(v);
                    }
                }
            } catch (IllegalArgumentException ex) {
                mark(t, false);
                return;
            }
            values.clear();
            values.addAll(parsed);
            mark(t, true);
            listener.changed(false);
        });
    }

    private static void refCombo(Composite parent, Object obj, Field f, Project p, Listener listener)
            throws IllegalAccessException {
        Combo c = new Combo(parent, SWT.DROP_DOWN);
        c.setLayoutData(fill());
        for (String s : candidates(f.getName(), p)) {
            c.add(s);
        }
        c.setText(String.valueOf(f.get(obj)));
        c.addModifyListener(e -> {
            try {
                f.set(obj, c.getText().trim());
                listener.changed(false);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    /** Reference candidates by field name. */
    static List<String> candidates(String field, Project p) {
        List<String> out = new ArrayList<>();
        switch (field) {
            case "typeRef":
            case "baseRef":
                out.addAll(Project.BUILTIN_TYPES.keySet());
                p.dataTypes.forEach(x -> out.add(x.name));
                break;
            case "interfaceRef":
                p.serviceInterfaces.forEach(x -> out.add(x.name));
                break;
            case "rootComponentRef":
                p.components.forEach(x -> out.add(x.name));
                break;
            case "executableRef":
                p.executables.forEach(x -> out.add(x.name));
                break;
            case "machineRef":
                p.machines.forEach(x -> out.add(x.name));
                break;
            case "processRef":
                p.processes.forEach(x -> out.add(x.name));
                break;
            case "deploymentRef":
                p.deployments.forEach(x -> out.add(x.name));
                break;
            case "portRef":
                p.components.forEach(c -> c.ports.forEach(pt -> out.add(c.name + "." + pt.name)));
                break;
            case "endpointRef":
                p.machines.forEach(m -> m.endpoints.forEach(ep -> {
                    if (!out.contains(ep.name)) {
                        out.add(ep.name);
                    }
                }));
                break;
            case "targetRef":
                p.instances.forEach(x -> out.add(x.name));
                p.keySlots.forEach(x -> out.add(x.name));
                p.storages.forEach(x -> out.add(x.name));
                break;
            default:
                break;
        }
        return out;
    }
}
