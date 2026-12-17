package com.araconfig.core.arxml;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Stores tool-specific properties as AUTOSAR special data groups.
 *
 * <p>{@code ADMIN-DATA/SDGS/SDG[@GID]/SD[@GID]} is the schema-conformant
 * place for data the meta-model has no element for. AUTOSAR tools,
 * DaVinci included, keep SDGs they do not understand, so these values
 * survive a round trip through other tools.
 *
 * <p>Only scalar public fields (String, int, long, boolean, enum) and lists
 * of scalars are written. Fields named in {@code skip} are expressed by
 * standard ARXML elements and are never duplicated here, so a value edited in
 * another tool cannot be overridden by a stale SD.
 */
final class Sdg {

    static final String GID_PREFIX = "AraConfig";

    private Sdg() {
    }

    static void write(Document doc, Element sdg, Object obj, Set<String> skip) {
        for (Field f : obj.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || skip.contains(f.getName())
                    || "name".equals(f.getName()) || "desc".equals(f.getName())) {
                continue;
            }
            Object v = get(f, obj);
            if (v instanceof List) {
                if (!isScalar(listElementType(f))) {
                    continue;
                }
                for (Object item : (List<?>) v) {
                    sd(doc, sdg, f.getName(), str(item));
                }
            } else if (v != null && isScalar(f.getType())) {
                sd(doc, sdg, f.getName(), str(v));
            }
        }
    }

    static void sd(Document doc, Element sdg, String gid, String value) {
        Element sd = doc.createElementNS(ArxmlWriter.NS, "SD");
        sd.setAttribute("GID", gid);
        sd.setTextContent(value);
        sdg.appendChild(sd);
    }

    /** Applies SD values of {@code sdg} to the matching fields of {@code obj}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void read(Element sdg, Object obj) {
        List<Element> sds = children(sdg, "SD");
        for (Field f : obj.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            List<String> values = new ArrayList<>();
            for (Element sd : sds) {
                if (f.getName().equals(sd.getAttribute("GID"))) {
                    values.add(sd.getTextContent().trim());
                }
            }
            if (values.isEmpty()) {
                continue;
            }
            try {
                if (List.class.isAssignableFrom(f.getType())) {
                    Class<?> et = listElementType(f);
                    List list = (List) f.get(obj);
                    list.clear();
                    for (String s : values) {
                        list.add(parse(et, s));
                    }
                } else if (!Modifier.isFinal(f.getModifiers())) {
                    f.set(obj, parse(f.getType(), values.get(0)));
                }
            } catch (IllegalAccessException | IllegalArgumentException e) {
                throw new ArxmlException("Cannot apply SD '" + f.getName() + "': " + e.getMessage(), e);
            }
        }
    }

    static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && tag.equals(local(n))) {
                out.add((Element) n);
            }
        }
        return out;
    }

    static String local(Node n) {
        return n.getLocalName() != null ? n.getLocalName() : n.getNodeName();
    }

    private static boolean isScalar(Class<?> c) {
        return c == String.class || c == int.class || c == Integer.class || c == long.class || c == Long.class
                || c == boolean.class || c == Boolean.class || c.isEnum();
    }

    private static Class<?> listElementType(Field f) {
        Type t = f.getGenericType();
        if (t instanceof ParameterizedType) {
            Type a = ((ParameterizedType) t).getActualTypeArguments()[0];
            if (a instanceof Class) {
                return (Class<?>) a;
            }
        }
        return Object.class;
    }

    private static Object get(Field f, Object o) {
        try {
            return f.get(o);
        } catch (IllegalAccessException e) {
            throw new ArxmlException(e.getMessage(), e);
        }
    }

    private static String str(Object v) {
        return v instanceof Enum ? ((Enum<?>) v).name() : String.valueOf(v);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object parse(Class<?> t, String s) {
        if (t == String.class) {
            return s;
        }
        if (t == int.class || t == Integer.class) {
            return Integer.decode(s);
        }
        if (t == long.class || t == Long.class) {
            return Long.decode(s);
        }
        if (t == boolean.class || t == Boolean.class) {
            return Boolean.parseBoolean(s);
        }
        if (t.isEnum()) {
            return Enum.valueOf((Class<Enum>) t, s);
        }
        throw new IllegalArgumentException("Unsupported SD type " + t);
    }
}
