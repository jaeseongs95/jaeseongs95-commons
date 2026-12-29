// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.stereotype.Component;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.SealedValue;
import io.github.jaeseongs95.commons.crypto.SecretName;
import io.github.jaeseongs95.commons.crypto.SecretSealer;

/**
 * The one place a row record's {@link Encrypted} components are sealed and opened: the store layer's counterpart of a JPA {@code AttributeConverter}. A store calls it from its
 * common row path (reading: {@link #open}; writing: {@link #columns}), so a repository declares the column once, on the record, and a service never touches the sealer.
 *
 * <p>Which components of a class are encrypted, with the accessors and the constructor it needs, is worked out once per class ({@link ClassValue}) and kept; a row costs no reflection lookup. The same work is
 * the check of the declarations ({@link #check}), which a store runs for its row records when it starts, so a misdeclared record stops the start.
 *
 * <p>The sealer's data for a value is what the annotation names and nothing else: the constant {@code scope} and the values of the bound components under their component names; the sealer's
 * name is the value of the {@link Encrypted#name()} component. That is the data a call written by hand with the same scope, name and bound values would give, so a value stored before the
 * annotation existed opens through it.
 *
 * <p>It also holds the application's {@link ContentColumnCodec} ({@link #content()}), which every store applies to its content columns: a store already has this class, so no store needs a
 * second collaborator for it.
 *
 * <p>The plain value is a {@code String} (UTF-8 bytes when sealed). The sealer is looked up when a value is sealed or opened: an application without one fails there, with the clear
 * value never written in its place. An encrypted column cannot be searched by equality or ordered by its value ({@link Encrypted}).
 */
@Component
public final class EncryptedRecords {
    /** The entry of the sealer's data that the annotation's {@code scope} takes; a bound component cannot have this name. */
    private static final String SCOPE_ENTRY = "scope";
    private static final ClassValue<Shape> SHAPES = new ClassValue<>() {
        @Override
        protected Shape computeValue(Class<?> type) {
            return Shape.of(type);
        }
    };

    private final ObjectProvider<SecretSealer> sealers;

    private final ContentColumnCodec content;

    /**
     * Creates a row-record sealing and content-codec helper.
     *
     * @param sealers the application's {@link SecretSealer}; looked up at the first value, so a context that never stores an encrypted value needs none
     * @param content the application's form of the content columns
     */
    public EncryptedRecords(ObjectProvider<SecretSealer> sealers, ContentColumnCodec content) {
        this.sealers = sealers;
        this.content = content;
    }

    /**
     * The form of the content columns: a store encodes right before it writes one and decodes right after it reads one.
     *
     * @return the application's {@link ContentColumnCodec}
     */
    public ContentColumnCodec content() {
        return content;
    }

    /**
     * Works out and keeps the declarations of this class, and refuses a wrong one with an {@link IllegalStateException}. A class that is no record or has no encrypted component is accepted.
     *
     * @param type the row record class to validate and cache
     */
    public void check(Class<?> type) {
        SHAPES.get(type);
    }

    /** The kept declarations of the class (the same object on every call). */
    Shape shape(Class<?> type) {
        return SHAPES.get(type);
    }

    /**
     * The row as read from the database: its encrypted components opened. A row with none (or no row) is returned as it is.
     *
     * @param <T> the row type
     * @param row the row read from the database, or {@code null}
     * @param type the expected class of the row
     * @return the row with encrypted components opened, or {@code null} when {@code row} is {@code null}
     */
    public <T> @Nullable T open(@Nullable T row, Class<T> type) {
        if (row == null) {
            return null;
        }
        Shape shape = shape(row.getClass());
        if (!shape.encrypted()) {
            return row;
        }
        @Nullable Object[] values = shape.read(row);
        transform(shape, values, false);
        return type.cast(shape.create(values));
    }

    /**
     * The row with its encrypted components sealed, a {@code null} left {@code null}. A row with no encrypted component is returned as it is.
     *
     * @param <T> the row type
     * @param row the row to seal
     * @param type the expected class of the row
     * @return the sealed row, or {@code row} unchanged when it has no encrypted components
     */
    public <T> T seal(T row, Class<T> type) {
        Shape shape = shape(row.getClass());
        if (!shape.encrypted()) {
            return row;
        }
        @Nullable Object[] values = shape.read(row);
        transform(shape, values, true);
        return type.cast(shape.create(values));
    }

    /**
     * The row's columns by name, in the record's order, as they are written: the encrypted components sealed, a {@code null} left {@code null}.
     *
     * @param row the record instance to convert into column values
     * @return ordered map of column names to stored values
     */
    public Map<String, @Nullable Object> columns(Object row) {
        Shape shape = shape(row.getClass());
        if (!row.getClass().isRecord()) {
            throw new IllegalArgumentException(row.getClass().getName() + " is not a record: a row is written from a record.");
        }
        @Nullable Object[] values = shape.read(row);
        transform(shape, values, true);
        Map<String, @Nullable Object> columns = new LinkedHashMap<>();
        for (Part part : shape.parts()) {
            columns.put(part.column(), values[part.index()]);
        }
        return columns;
    }

    private void transform(Shape shape, @Nullable Object[] values, boolean sealing) {
        for (Part part : shape.parts()) {
            Encrypted encrypted = part.encrypted();
            Object raw = values[part.index()];
            if (encrypted == null || raw == null) {
                continue;
            }
            SecretName name = new SecretName(boundText(shape, part.nameIndex(), values));
            Map<String, String> data = data(shape, part, encrypted, values);
            String text = (String) raw;
            values[part.index()] = sealing ? seal(text, name, data) : open(text, name, data);
        }
    }

    private String seal(String plain, SecretName name, Map<String, String> data) {
        byte[] plaintext = plain.getBytes(StandardCharsets.UTF_8);
        try {
            return sealer().seal(name, plaintext, data).text();
        } finally {
            SecretValue.clear(plaintext);
        }
    }

    private String open(String stored, SecretName name, Map<String, String> data) {
        byte[] opened = sealer().open(new SealedValue(stored), name, data);
        try {
            return new String(opened, StandardCharsets.UTF_8);
        } finally {
            SecretValue.clear(opened);
        }
    }

    private SecretSealer sealer() {
        SecretSealer sealer = sealers.getIfAvailable();
        if (sealer == null) {
            throw new IllegalStateException("A record with an @Encrypted component is read or written and the application has no SecretSealer; the value is not stored in the clear instead.");
        }
        return sealer;
    }

    private static Map<String, String> data(Shape shape, Part part, Encrypted encrypted, @Nullable Object[] values) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put(SCOPE_ENTRY, encrypted.scope());
        for (int index : part.bindIndexes()) {
            data.put(shape.parts().get(index).name(), boundText(shape, index, values));
        }
        return data;
    }

    private static String boundText(Shape shape, int index, @Nullable Object[] values) {
        Object value = values[index];
        if (value == null) {
            throw new IllegalArgumentException("The component " + shape.parts().get(index).name() + " of " + shape.type().getName() + " is null, and an encrypted value is bound to it.");
        }
        return value.toString();
    }

    /** One component of a record: its column and accessor and, when encrypted, the declaration with the indexes of the components it is bound to. */
    record Part(int index, String name, String column, Method accessor, @Nullable Encrypted encrypted, int nameIndex, List<Integer> bindIndexes) {
    }

    /** What is known of a class: its components in order and the canonical constructor (none for a class that is no record). */
    record Shape(Class<?> type, List<Part> parts, @Nullable Constructor<?> constructor, boolean encrypted) {
        static Shape of(Class<?> type) {
            if (!type.isRecord()) {
                return new Shape(type, List.of(), null, false);
            }
            RecordComponent[] components = type.getRecordComponents();
            Map<String, Integer> indexes = new HashMap<>();
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                indexes.put(components[i].getName(), i);
                types[i] = components[i].getType();
            }
            List<Part> parts = new ArrayList<>();
            boolean encrypted = false;
            for (int i = 0; i < components.length; i++) {
                RecordComponent component = components[i];
                Method accessor = component.getAccessor();
                Encrypted declared = component.getAnnotation(Encrypted.class);
                if (declared == null) {
                    parts.add(new Part(i, component.getName(), JdbcUtils.convertPropertyNameToUnderscoreName(component.getName()), accessor, null, -1, List.of()));
                    continue;
                }
                encrypted = true;
                if (component.getType() != String.class) {
                    throw refused(type, component, "its type is " + component.getType().getName() + ", and only String can be encrypted");
                }
                if (declared.scope().isBlank()) {
                    throw refused(type, component, "its scope is blank");
                }
                int nameIndex = boundIndex(type, component, components, indexes, declared.name());
                List<Integer> bindIndexes = new ArrayList<>();
                Set<String> entries = new HashSet<>(List.of(SCOPE_ENTRY));
                for (String bound : declared.bind()) {
                    if (!entries.add(bound)) {
                        throw refused(type, component, "the data already has an entry " + bound + " (the scope's own, or a component bound twice)");
                    }
                    bindIndexes.add(boundIndex(type, component, components, indexes, bound));
                }
                String column = declared.column().isBlank() ? JdbcUtils.convertPropertyNameToUnderscoreName(component.getName()) : declared.column();
                parts.add(new Part(i, component.getName(), column, accessor, declared, nameIndex, List.copyOf(bindIndexes)));
            }
            Constructor<?> constructor;
            try {
                constructor = type.getDeclaredConstructor(types);
            } catch (NoSuchMethodException cause) {
                throw new IllegalStateException("The record " + type.getName() + " has no canonical constructor.", cause);
            }
            // A record that is not public (as a repository's entity often is) is read and built through reflection; that is allowed here, once, or refused here with
            // its reason, not at the first row.
            for (Part part : parts) {
                reachable(type, part.accessor());
            }
            reachable(type, constructor);
            return new Shape(type, List.copyOf(parts), constructor, encrypted);
        }

        private static void reachable(Class<?> type, AccessibleObject member) {
            if (!member.trySetAccessible()) {
                throw new IllegalStateException("The record " + type.getName() + " cannot be read and built from here: make it public, or open its package to "
                        + EncryptedRecords.class.getModule() + ".");
            }
        }

        private static int boundIndex(Class<?> type, RecordComponent component, RecordComponent[] components, Map<String, Integer> indexes, String bound) {
            Integer index = indexes.get(bound);
            if (index == null) {
                throw refused(type, component, "it names the component " + bound + ", which the record does not have");
            }
            if (components[index].isAnnotationPresent(Encrypted.class)) {
                throw refused(type, component, "it is bound to the component " + bound + ", which is itself encrypted");
            }
            return index;
        }

        private static IllegalStateException refused(Class<?> type, RecordComponent component, String reason) {
            return new IllegalStateException("@Encrypted on " + type.getName() + "." + component.getName() + " is refused: " + reason + ".");
        }

        /** The component values of the row, in order. */
        @Nullable Object[] read(Object row) {
            @Nullable Object[] values = new @Nullable Object[parts.size()];
            for (Part part : parts) {
                try {
                    values[part.index()] = part.accessor().invoke(row);
                } catch (IllegalAccessException | InvocationTargetException cause) {
                    throw new IllegalStateException("The component " + part.name() + " of " + type.getName() + " cannot be read.", cause);
                }
            }
            return values;
        }

        Object create(@Nullable Object[] values) {
            try {
                return Objects.requireNonNull(constructor, "constructor").newInstance(values);
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException cause) {
                throw new IllegalStateException("The record " + type.getName() + " cannot be built.", cause);
            }
        }
    }
}
