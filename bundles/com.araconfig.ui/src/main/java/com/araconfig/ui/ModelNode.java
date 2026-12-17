package com.araconfig.ui;

import com.araconfig.core.model.Model;
import com.araconfig.core.model.Project;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A node of the model tree: a category (top-level list), a group (nested
 * list field such as {@code events}) or a model object.
 */
public final class ModelNode {

    public enum Kind { CATEGORY, GROUP, OBJECT }

    private final Kind kind;
    private final String label;
    private final Object value;
    private final List<Object> list;
    private final Class<?> itemType;
    private final ModelNode parent;

    private ModelNode(Kind kind, String label, Object value, List<Object> list, Class<?> itemType, ModelNode parent) {
        this.kind = kind;
        this.label = label;
        this.value = value;
        this.list = list;
        this.itemType = itemType;
        this.parent = parent;
    }

    public Kind kind() {
        return kind;
    }

    public Object value() {
        return value;
    }

    public ModelNode parent() {
        return parent;
    }

    /** The list that holds this object (OBJECT) or the list itself (CATEGORY, GROUP). */
    public List<Object> list() {
        return list;
    }

    public Class<?> itemType() {
        return itemType;
    }

    @SuppressWarnings("unchecked")
    public static List<ModelNode> roots(Project p) {
        List<ModelNode> out = new ArrayList<>();
        for (Field f : Project.class.getFields()) {
            if (!List.class.isAssignableFrom(f.getType()) || Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            try {
                List<Object> l = (List<Object>) f.get(p);
                out.add(new ModelNode(Kind.CATEGORY, categoryLabel(p, l), l, l, itemType(f), null));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    private static String categoryLabel(Project p, List<?> l) {
        if (l == p.foreign) {
            return "Preserved elements (read-only)";
        }
        for (Map.Entry<String, List<? extends Model.Element>> e : p.categories().entrySet()) {
            if (e.getValue() == l) {
                return e.getKey();
            }
        }
        return "?";
    }

    @SuppressWarnings("unchecked")
    public List<ModelNode> children() {
        List<ModelNode> out = new ArrayList<>();
        if (kind != Kind.OBJECT) {
            for (Object o : list) {
                out.add(new ModelNode(Kind.OBJECT, null, o, list, itemType, this));
            }
            return out;
        }
        for (Field f : value.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) {
                continue;
            }
            Class<?> t = itemType(f);
            if (isScalar(t)) {
                continue;
            }
            try {
                List<Object> l = (List<Object>) f.get(value);
                out.add(new ModelNode(Kind.GROUP, f.getName(), l, l, t, this));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    public boolean hasChildren() {
        return kind != Kind.OBJECT ? !list.isEmpty() : !children().isEmpty();
    }

    public String label() {
        if (kind == Kind.CATEGORY) {
            return label + " (" + list.size() + ")";
        }
        if (kind == Kind.GROUP) {
            return label + " (" + list.size() + ")";
        }
        return objectLabel(value);
    }

    /** Short-name of an element, or its first string field for other model objects. */
    public static String objectLabel(Object o) {
        if (o instanceof Model.Element) {
            return ((Model.Element) o).name;
        }
        for (Field f : o.getClass().getFields()) {
            if (f.getType() == String.class) {
                try {
                    return String.valueOf(f.get(o));
                } catch (IllegalAccessException e) {
                    return o.getClass().getSimpleName();
                }
            }
        }
        return o.getClass().getSimpleName();
    }

    public static boolean isScalar(Class<?> c) {
        return c == String.class || c == int.class || c == Integer.class || c == long.class || c == Long.class
                || c == boolean.class || c == Boolean.class || c.isEnum();
    }

    public static Class<?> itemType(Field f) {
        Type t = f.getGenericType();
        if (t instanceof ParameterizedType) {
            Type a = ((ParameterizedType) t).getActualTypeArguments()[0];
            if (a instanceof Class) {
                return (Class<?>) a;
            }
        }
        return Object.class;
    }

    /**
     * Creates a new item for a list: the first String constructor argument is a
     * unique name, other arguments get neutral defaults; a {@code typeRef} is
     * set to {@code uint32}.
     */
    public static Object newItem(Class<?> type, List<?> existing) throws ReflectiveOperationException {
        Constructor<?> best = null;
        for (Constructor<?> c : type.getConstructors()) {
            if (best == null || c.getParameterCount() < best.getParameterCount()) {
                best = c;
            }
        }
        if (best == null) {
            throw new NoSuchMethodException("No public constructor for " + type.getSimpleName());
        }
        Class<?>[] ps = best.getParameterTypes();
        Object[] args = new Object[ps.length];
        boolean nameDone = false;
        for (int i = 0; i < ps.length; i++) {
            Class<?> pt = ps[i];
            if (pt == String.class) {
                if (!nameDone) {
                    args[i] = uniqueName("New" + type.getSimpleName(), existing);
                    nameDone = true;
                } else {
                    args[i] = "";
                }
            } else if (pt == int.class) {
                args[i] = 0;
            } else if (pt == long.class) {
                args[i] = 0L;
            } else if (pt == boolean.class) {
                args[i] = false;
            } else if (pt.isEnum()) {
                args[i] = pt.getEnumConstants()[0];
            } else if (pt.isArray()) {
                args[i] = java.lang.reflect.Array.newInstance(pt.getComponentType(), 0);
            }
        }
        Object o = best.newInstance(args);
        try {
            Field typeRef = type.getField("typeRef");
            if (typeRef.get(o) == null || "".equals(typeRef.get(o))) {
                typeRef.set(o, "uint32");
            }
        } catch (NoSuchFieldException ignored) {
            // not a typed element
        }
        return o;
    }

    private static String uniqueName(String base, List<?> existing) {
        for (int i = 1;; i++) {
            String n = base + i;
            boolean used = false;
            for (Object o : existing) {
                if (n.equals(objectLabel(o))) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return n;
            }
        }
    }
}
