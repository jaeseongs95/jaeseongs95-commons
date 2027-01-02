// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaFieldAccess;
import com.tngtech.archunit.core.domain.JavaMethod;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;

/**
 * Whether code gets to something from a starting point, through the code it leads to. The two ways of following differ in what
 * they take as leading on, and a rule chooses one:
 *
 * <ul>
 *   <li>{@link #byCalls} follows only what certainly runs: a rule that demands that every way <em>arrives</em> somewhere uses it,
 *       for a wider walk would let code pass that never gets there;</li>
 *   <li>{@link #byAnyCode} follows everything that may run: a rule that <em>refuses</em> what can be reached uses it.</li>
 * </ul>
 *
 * <p>Both see what ArchUnit sees: the accesses in the class files, those of a lambda body as accesses of the method that holds
 * it.
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class CallReach {

    // imported classes do not change, and members are equal by identity only, so what is worked out from them is kept
    private static final Map<JavaCodeUnit, List<JavaCodeUnit>> ANY_CODE = new ConcurrentHashMap<>();
    private static final Map<Called, List<JavaCodeUnit>> OVERRIDES = new ConcurrentHashMap<>();
    private static final Map<JavaClass, Map<String, JavaMethod>> DECLARED_METHODS = new ConcurrentHashMap<>();

    private final Function<JavaCodeUnit, Stream<AccessTarget>> targets;
    private final Function<JavaCodeUnit, Stream<JavaCodeUnit>> next;
    private final Predicate<JavaClass> within;

    /**
     * Follows the method calls and the method references, and the methods of the anonymous classes that are made. Only these
     * calls and references are asked about.
     *
     * @param within the classes whose methods are followed; a call of another class is still asked about
     * @return the walk
     */
    public static CallReach byCalls(Predicate<JavaClass> within) {
        return new CallReach(CallReach::calls, CallReach::calledMethods, within);
    }

    /**
     * Follows every call and reference, constructors too, the methods of subclasses that may run instead of a called one, and the
     * code that gave a field that is read its value. Every access is asked about, that of a field too.
     *
     * @param within the classes whose code is followed; an access to another class is still asked about
     * @return the walk
     */
    public static CallReach byAnyCode(Predicate<JavaClass> within) {
        return new CallReach(unit -> unit.getAccessesFromSelf().stream().<AccessTarget>map(JavaAccess::getTarget),
                unit -> anyCodeBehind(unit).stream(), within);
    }

    /**
     * Whether the code unit, or one that it leads to, accesses a wanted target.
     *
     * @param start  where the walk begins
     * @param wanted the targets that are looked for
     * @return true when one is reached
     */
    public boolean reaches(JavaCodeUnit start, Predicate<AccessTarget> wanted) {
        return walk(start, new HashSet<>(), unit -> targets.apply(unit).anyMatch(wanted));
    }

    /** The code units that the walk from the start comes to, the start among them. */
    Set<JavaCodeUnit> reached(JavaCodeUnit start) {
        Set<JavaCodeUnit> seen = new HashSet<>();
        walk(start, seen, _ -> false);
        return seen;
    }

    /** Walks from the start until {@code found} accepts a unit; {@code seen} takes every unit that the walk comes to. */
    private boolean walk(JavaCodeUnit start, Set<JavaCodeUnit> seen, Predicate<JavaCodeUnit> found) {
        seen.add(start);
        Deque<JavaCodeUnit> open = new ArrayDeque<>(List.of(start));
        while (!open.isEmpty()) {
            JavaCodeUnit unit = open.remove();
            if (found.test(unit)) {
                return true;
            }
            next.apply(unit).filter(each -> within.test(each.getOwner())).filter(seen::add).forEach(open::add);
        }
        return false;
    }

    private static Stream<AccessTarget> calls(JavaCodeUnit unit) {
        return Stream.<JavaAccess<?>>concat(unit.getMethodCallsFromSelf().stream(), unit.getMethodReferencesFromSelf().stream())
                .<AccessTarget>map(JavaAccess::getTarget);
    }

    private static Stream<JavaCodeUnit> calledMethods(JavaCodeUnit unit) {
        Stream<JavaCodeUnit> called = calls(unit).filter(AccessTarget.CodeUnitAccessTarget.class::isInstance)
                .map(AccessTarget.CodeUnitAccessTarget.class::cast)
                .flatMap(target -> target.resolveMember().stream());
        Stream<JavaCodeUnit> ofAnonymousClasses = unit.getConstructorCallsFromSelf().stream()
                .map(JavaAccess::getTargetOwner).filter(JavaClass::isAnonymousClass)
                .flatMap(type -> type.getMethods().stream());
        return Stream.concat(called, ofAnonymousClasses);
    }

    /** The code that may run directly from the unit, worked out once however many starts reach it. */
    private static List<JavaCodeUnit> anyCodeBehind(JavaCodeUnit unit) {
        return ANY_CODE.computeIfAbsent(unit,
                from -> from.getAccessesFromSelf().stream().flatMap(CallReach::codeBehind).distinct().toList());
    }

    private static Stream<JavaCodeUnit> codeBehind(JavaAccess<?> access) {
        return switch (access.getTarget()) {
            case AccessTarget.FieldAccessTarget field -> field.resolveMember().stream()
                    .flatMap(read -> read.getAccessesToSelf().stream())
                    .filter(write -> write.getAccessType() == JavaFieldAccess.AccessType.SET).map(JavaAccess::getOrigin);
            case AccessTarget.CodeUnitAccessTarget unit -> Stream.concat(unit.resolveMember().stream(),
                    JavaConstructor.CONSTRUCTOR_NAME.equals(unit.getName()) ? Stream.of()
                            : overrides(unit).stream());
            default -> Stream.of();
        };
    }

    /** A method as a call names it: the type that it is called on, and its name with the types of its parameters. */
    private record Called(JavaClass owner, String signature) {
    }

    /** The methods of the subclasses that may run instead of the called one. */
    private static List<JavaCodeUnit> overrides(AccessTarget.CodeUnitAccessTarget target) {
        Called called = new Called(target.getOwner(), signature(target.getName(), target.getRawParameterTypes()));
        return OVERRIDES.computeIfAbsent(called, asked -> asked.owner().getAllSubclasses().stream()
                .<JavaCodeUnit>flatMap(type -> Optional.ofNullable(declaredMethods(type).get(asked.signature())).stream())
                .toList());
    }

    /** The methods of the class by their signature, so that looking one up does not go through them all. */
    private static Map<String, JavaMethod> declaredMethods(JavaClass type) {
        return DECLARED_METHODS.computeIfAbsent(type, declaring -> declaring.getMethods().stream()
                .collect(Collectors.toMap(method -> signature(method.getName(), method.getRawParameterTypes()),
                        method -> method, (first, _) -> first)));
    }

    private static String signature(String name, List<JavaClass> parameterTypes) {
        return parameterTypes.stream().map(JavaClass::getName).collect(Collectors.joining(",", name + "(", ")"));
    }
}
