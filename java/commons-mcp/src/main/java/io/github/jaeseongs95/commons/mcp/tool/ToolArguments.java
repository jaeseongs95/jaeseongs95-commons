// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.github.jaeseongs95.commons.base.Token;
import io.github.jaeseongs95.commons.json.StrictJson;
import io.github.jaeseongs95.commons.mcp.schema.ChoiceSlot;
import io.github.jaeseongs95.commons.mcp.schema.SlotPath;
import org.jspecify.annotations.Nullable;
import org.springframework.util.ReflectionUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.PropertyBindingException;
import tools.jackson.databind.json.JsonMapper;

/**
 * One tool as a method of a bean: it binds the arguments of a call to the parameters of the method and calls it. It is the one place that reads the arguments of a
 * call: everything wrong with them (an unknown key, a missing one, a wrong type, a value outside a closed set of {@link Choice}) is collected into one list of
 * {@link Issue}s, from which the application makes its refusal.
 *
 * <p>An argument that is an object or an array must arrive as that JSON value: a text there is refused as a value of the wrong type (it is not read as a JSON
 * document), and the text {@code null} is a text, not a missing argument. The mapper is stricter than Jackson's default: an unknown key, a text where a number is
 * expected and a fraction where a whole number is expected are refused instead of being coerced.
 */
public final class ToolArguments {

    /** What is wrong with one argument. */
    public enum Kind {
        /** A key that the tool does not declare. */
        UNKNOWN_ARGUMENT,
        /** A key that the call must carry and does not, or a {@code null} element of a list. */
        REQUIRED,
        /** A value of another type than the argument takes. */
        WRONG_TYPE,
        /** A value that cannot be read. */
        INVALID_JSON,
        /** A value outside a closed set, or an unknown variant name. */
        UNKNOWN_VALUE
    }

    /**
     * One thing wrong with the arguments.
     *
     * @param path the wire path of the argument, such as {@code ops[1].kind}
     * @param kind what is wrong
     * @param typeName the name of the expected type for {@link Kind#WRONG_TYPE}, otherwise {@code null}
     * @param value the text that is not allowed for {@link Kind#UNKNOWN_VALUE}, otherwise {@code null}
     * @param allowed the allowed values for {@link Kind#UNKNOWN_VALUE}, otherwise empty
     */
    public record Issue(String path, Kind kind, @Nullable String typeName, @Nullable String value, List<String> allowed) {

        /** Keeps its own copy of the allowed values. */
        public Issue {
            allowed = List.copyOf(allowed);
        }

        private static Issue of(String path, Kind kind) {
            return new Issue(path, kind, null, null, List.of());
        }
    }

    /**
     * The bound arguments, or what is wrong with them.
     *
     * @param values the values of the parameters, in order; meaningful only without issues
     * @param issues what is wrong, empty for a good call
     * @param cause the first failure of the JSON library, for the log: its text names internal classes
     */
    public record Bound(@Nullable Object[] values, List<Issue> issues, @Nullable JacksonException cause) {
    }

    private static final Object MISSING_PROPERTY = new Object();

    private final String tool;
    private final Object bean;
    private final Method method;
    private final List<ToolParameter> parameters;
    private final Set<String> declaredParameters;
    private final JavaType[] parameterTypes;
    private final List<ChoiceSlot> choiceSlots;
    private final JsonMapper mapper;

    /**
     * Reads the declarations of the method.
     *
     * @param tool the name of the tool
     * @param bean the bean to call
     * @param method the method of the tool
     * @param parameters the parameters of the method, in order
     * @param base the mapper that the strict mapper of the arguments is made from
     * @throws IllegalStateException when a {@link Choice} allows nothing or a variant of a union has no name
     */
    public ToolArguments(String tool, Object bean, Method method, List<ToolParameter> parameters, JsonMapper base) {
        this.tool = Objects.requireNonNull(tool, "tool");
        this.bean = Objects.requireNonNull(bean, "bean");
        this.method = Objects.requireNonNull(method, "method");
        this.parameters = List.copyOf(parameters);
        this.mapper = StrictJson.of(base, new StrictJson.Strictness(true, false, true, false));
        this.declaredParameters = Set.copyOf(this.parameters.stream().map(ToolParameter::name).toList());
        this.parameterTypes = new JavaType[this.parameters.size()];
        for (int i = 0; i < this.parameters.size(); i++) {
            this.parameterTypes[i] = mapper.constructType(this.parameters.get(i).type());
        }
        List<ChoiceSlot> choices = new ArrayList<>();
        SlotWalk.walk(method, (parameter, path, element) -> collectChoice(parameter, path, element, choices));
        this.choiceSlots = List.copyOf(choices);
    }

    private static void collectChoice(String parameter, String path, AnnotatedElement element, List<ChoiceSlot> choices) {
        Choice choice = element.getAnnotation(Choice.class);
        if (choice != null) {
            choices.add(new ChoiceSlot(parameter, path, values(choice), choice.readByTheTool()));
        }
    }

    /** The allowed values of a closed set: fixed literals followed by the wire token (or name) of each enum constant. */
    private static List<String> values(Choice choice) {
        Set<String> values = new LinkedHashSet<>(Arrays.asList(choice.fixed()));
        Set<String> only = Set.of(choice.only());
        Set<String> exclude = Set.of(choice.exclude());
        for (Class<? extends Enum<?>> type : choice.from()) {
            for (Enum<?> constant : type.getEnumConstants()) {
                if ((only.isEmpty() || only.contains(constant.name())) && !exclude.contains(constant.name())) {
                    values.add(constant instanceof Token token ? token.token() : constant.name());
                }
            }
        }
        if (values.isEmpty()) {
            throw new IllegalStateException("a @Choice that allows nothing: " + Arrays.toString(choice.from()));
        }
        return List.copyOf(values);
    }

    /**
     * The name of the tool.
     *
     * @return the name
     */
    public String tool() {
        return tool;
    }

    /**
     * The places of the input schema that hold a value of a closed set.
     *
     * @return the places
     */
    public List<ChoiceSlot> choiceSlots() {
        return choiceSlots;
    }

    /**
     * Whether this tool declares a parameter with the given wire name.
     *
     * @param parameterName a name
     * @return whether it does
     */
    public boolean declaresParameter(String parameterName) {
        return declaredParameters.contains(parameterName);
    }

    /**
     * Binds the arguments of a call.
     *
     * @param arguments the arguments, or {@code null} for none
     * @param responseOptions the keys that the caller of the tool reads itself, which are not unknown
     * @return the values or the issues
     */
    public Bound bind(@Nullable Map<String, Object> arguments, Set<String> responseOptions) {
        Map<String, Object> given = arguments == null ? Map.of() : arguments;
        List<Issue> issues = new ArrayList<>();
        List<JacksonException> causes = new ArrayList<>();
        given.keySet().stream().filter(key -> !declaredParameters.contains(key) && !responseOptions.contains(key))
                .sorted().forEach(key -> issues.add(Issue.of(key, Kind.UNKNOWN_ARGUMENT)));
        @Nullable Object[] values = new @Nullable Object[parameters.size()];
        for (int i = 0; i < values.length; i++) {
            ToolParameter parameter = parameters.get(i);
            Object raw = given.get(parameter.name());
            if (raw == null) {
                if (parameter.required()) {
                    issues.add(Issue.of(parameter.name(), Kind.REQUIRED));
                }
            } else {
                values[i] = bindOne(parameter, parameterTypes[i], raw, issues, causes);
            }
        }
        for (ChoiceSlot slot : choiceSlots) {
            if (!slot.readByTheTool()) {
                checkChoice(slot, values, issues);
            }
        }
        return new Bound(values, List.copyOf(issues), causes.isEmpty() ? null : causes.getFirst());
    }

    private @Nullable Object bindOne(ToolParameter parameter, JavaType type, Object raw, List<Issue> issues, List<JacksonException> causes) {
        try {
            if (raw instanceof String && parameter.structured()) {
                // a JSON document in a string is not an object or an array
                issues.add(new Issue(parameter.name(), Kind.WRONG_TYPE, type.getRawClass().getSimpleName(), null, List.of()));
                return null;
            }
            Object value = mapper.convertValue(raw, type);
            if (value instanceof List<?> elements) {
                // an element of an array that is null is no element: it is refused at its position (ops[1]), never handed on
                for (int i = 0; i < elements.size(); i++) {
                    if (elements.get(i) == null) {
                        issues.add(Issue.of(parameter.name() + "[" + i + "]", Kind.REQUIRED));
                    }
                }
            }
            return value;
        } catch (JacksonException failure) {
            issues.add(issue(parameter.name(), failure));
            causes.add(failure);
            return null;
        }
    }

    private static Issue issue(String root, JacksonException failure) {
        StringBuilder path = new StringBuilder(root);
        for (JacksonException.Reference step : failure.getPath()) {
            if (step.getIndex() >= 0) {
                path.append('[').append(step.getIndex()).append(']');
            } else if (step.getPropertyName() != null) {
                path.append('.').append(step.getPropertyName());
            }
        }
        return switch (failure) {
            case PropertyBindingException _ -> Issue.of(path.toString(), Kind.UNKNOWN_ARGUMENT);
            case MismatchedInputException mismatch when mismatch.getTargetType() != null ->
                new Issue(path.toString(), Kind.WRONG_TYPE, mismatch.getTargetType().getSimpleName(), null, List.of());
            case InvalidTypeIdException typeId -> typeIdIssue(path.toString(), typeId);
            // the text of the JSON library names internal classes: the cause keeps it for the log
            default -> Issue.of(path.toString(), Kind.INVALID_JSON);
        };
    }

    /**
     * The type key of a variant is missing (REQUIRED) or names no variant (UNKNOWN_VALUE with the names that exist, read from the {@code @JsonSubTypes} of the base
     * type); the class names of Jackson's text are not passed on.
     */
    private static Issue typeIdIssue(String path, InvalidTypeIdException failure) {
        Class<?> base = failure.getBaseType() == null ? null : failure.getBaseType().getRawClass();
        JsonTypeInfo info = base == null ? null : base.getAnnotation(JsonTypeInfo.class);
        JsonSubTypes subtypes = base == null ? null : base.getAnnotation(JsonSubTypes.class);
        if (info == null || subtypes == null) {
            return Issue.of(path, Kind.INVALID_JSON);
        }
        String at = path + "." + WireNames.typeKey(info);
        if (failure.getTypeId() == null) {
            return Issue.of(at, Kind.REQUIRED);
        }
        return new Issue(at, Kind.UNKNOWN_VALUE, null, failure.getTypeId(), Arrays.stream(subtypes.value()).map(JsonSubTypes.Type::name).toList());
    }

    private void checkChoice(ChoiceSlot slot, @Nullable Object[] values, List<Issue> issues) {
        List<SlotPath.Segment> segments = SlotPath.parse(slot.path());
        for (int i = 0; i < values.length; i++) {
            if (Objects.equals(parameters.get(i).name(), slot.parameter())) {
                checkChoiceSegment(values[i], segments, 0, parameters.get(i).name(), slot.values(), issues);
            }
        }
    }

    private void checkChoiceSegment(@Nullable Object current, List<SlotPath.Segment> segments, int index, String issuePath, List<String> allowed,
            List<Issue> issues) {
        if (current == null) {
            return;
        }
        SlotPath.Segment segment = segments.get(index);
        boolean isList = segment.item();
        if (index == segments.size() - 1) {
            if (current instanceof String text) {
                checkText(text, issuePath, allowed, issues);
            } else if (isList && current instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String text) {
                        checkText(text, issuePath, allowed, issues);
                    }
                }
            }
            return;
        }
        String nextProperty = segments.get(index + 1).name();
        if (isList && current instanceof List<?> list) {
            for (int position = 0; position < list.size(); position++) {
                checkMember(list.get(position), segment, nextProperty, segments, index, issuePath + "[" + position + "]." + nextProperty, allowed, issues);
            }
        } else {
            checkMember(current, segment, nextProperty, segments, index, issuePath + "." + nextProperty, allowed, issues);
        }
    }

    private static void checkText(String text, String issuePath, List<String> allowed, List<Issue> issues) {
        if (!allowed.contains(text)) {
            issues.add(new Issue(issuePath, Kind.UNKNOWN_VALUE, null, text, allowed));
        }
    }

    private void checkMember(@Nullable Object value, SlotPath.Segment segment, String nextProperty, List<SlotPath.Segment> segments, int index, String childPath,
            List<String> allowed, List<Issue> issues) {
        if (value == null) {
            return;
        }
        String variant = variantName(value.getClass());
        if ((!value.getClass().isRecord() && variant == null) || !segment.selects(variant)) {
            return;
        }
        Object child = readProperty(value, nextProperty);
        if (child != MISSING_PROPERTY) {
            checkChoiceSegment(child, segments, index + 1, childPath, allowed, issues);
        }
    }

    /**
     * The name of the variant that the class is, read from the {@code @JsonSubTypes} of its union, which may be any of its superclasses and interfaces, direct or
     * not; {@code null} for no variant.
     */
    private static @Nullable String variantName(Class<?> type) {
        Deque<Class<?>> supertypes = new ArrayDeque<>();
        addSupertypes(type, supertypes);
        while (!supertypes.isEmpty()) {
            Class<?> union = supertypes.removeFirst();
            JsonSubTypes subtypes = union.getAnnotation(JsonSubTypes.class);
            if (subtypes != null) {
                for (JsonSubTypes.Type sub : subtypes.value()) {
                    if (sub.value() == type) {
                        return sub.name();
                    }
                }
            }
            addSupertypes(union, supertypes);
        }
        return null;
    }

    private static void addSupertypes(Class<?> type, Deque<Class<?>> supertypes) {
        if (type.getSuperclass() != null) {
            supertypes.add(type.getSuperclass());
        }
        supertypes.addAll(Arrays.asList(type.getInterfaces()));
    }

    private @Nullable Object readProperty(Object value, String wireName) {
        Class<?> type = value.getClass();
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                if (Objects.equals(WireNames.of(component), wireName)) {
                    try {
                        return component.getAccessor().invoke(value);
                    } catch (IllegalAccessException | InvocationTargetException failure) {
                        throw new IllegalStateException("tool " + tool + " cannot read component " + wireName, failure);
                    }
                }
            }
        } else {
            for (Field field : VariantFields.of(type)) {
                if (Objects.equals(WireNames.of(field), wireName)) {
                    ReflectionUtils.makeAccessible(field);
                    return ReflectionUtils.getField(field, value);
                }
            }
        }
        return MISSING_PROPERTY;
    }

    /**
     * Calls the method with bound values.
     *
     * @param values the values of {@link Bound#values()}
     * @return what the method returns
     * @throws RuntimeException what the method throws
     */
    public @Nullable Object invoke(@Nullable Object[] values) {
        try {
            return method.invoke(bean, values);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("tool " + tool + " raised a checked exception", cause);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("tool " + tool + " is not callable", failure);
        }
    }
}
