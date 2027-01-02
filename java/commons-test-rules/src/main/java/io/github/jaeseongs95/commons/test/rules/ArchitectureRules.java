// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaConstructorCall;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaTypeVariable;
import com.tngtech.archunit.core.domain.TryCatchBlock;
import com.tngtech.archunit.core.domain.ReferencedClassObject;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Rules of the dependencies and accesses of classes. A test imports its own production classes and checks the rules that apply to
 * it; each rule is chosen by itself. ArchUnit fails a rule that has no class to check, unless it is configured otherwise.
 *
 * <p>A rule names no framework class in its own code: Spring and Jackson types are named as texts, so a consumer needs them only
 * when its classes do. A rule that has to know the own code of a build takes an {@link OwnCode}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ArchitectureRules {

    private static final java.util.Map<String, JavaClasses> PRODUCTION_CLASSES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, JavaClasses> CLASSES_WITH_TESTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<List<Path>, JavaClasses> COMPILED_CLASSES = new ConcurrentHashMap<>();
    // imported classes do not change, so what is worked out from them is kept: several rules ask the same of the same classes
    // by identity: two imports of classes with the same names are equal, but their class objects are not
    private static final Map<JavaClasses, Set<JavaClass>> BEAN_TYPES = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<JavaCodeUnit, Boolean> ASKS_A_CONTAINER = new ConcurrentHashMap<>();

    /**
     * The production classes (no test classes) of a package tree, imported once per test JVM: the classes do not change while the
     * tests run, and importing them is the slow part of an architecture test.
     *
     * @param rootPackage the package with those below it
     * @return the classes
     * @throws IllegalArgumentException when the package holds no such class
     */
    public static JavaClasses productionClasses(String rootPackage) {
        return PRODUCTION_CLASSES.computeIfAbsent(rootPackage, root -> required(new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).withImportOption(NO_OTHER_SOURCE_SET)
                .importPackages(root), root));
    }

    /**
     * Every class of a package tree on the class path of the test, test classes included (the planted classes a rule test checks
     * the rule on), imported once per test JVM like {@link #productionClasses}.
     *
     * @param rootPackage the package with those below it
     * @return the classes
     * @throws IllegalArgumentException when the package holds no class
     */
    public static JavaClasses classesWithTests(String rootPackage) {
        return CLASSES_WITH_TESTS.computeIfAbsent(rootPackage,
                root -> required(new ClassFileImporter().importPackages(root), root));
    }

    /**
     * Just these classes (a planted class or two that a rule test checks the rule on). Not kept: importing a few classes is cheap,
     * and each test asks for its own set.
     *
     * @param types the classes
     * @return their class files
     * @throws IllegalArgumentException when no class is given
     */
    public static JavaClasses classesOf(Class<?>... types) {
        return required(new ClassFileImporter().importClasses(types), "the list of classes");
    }

    /**
     * The classes in these folders of compiled classes, main and test code alike, imported once per test JVM like
     * {@link #productionClasses}: rules over the test code of several modules read it from the build folders, since no class path
     * holds the tests of another module.
     *
     * @param folders the folders of class files
     * @return the classes
     * @throws IllegalArgumentException when the folders hold no class
     */
    public static JavaClasses compiledClasses(List<Path> folders) {
        return COMPILED_CLASSES.computeIfAbsent(List.copyOf(folders),
                paths -> required(new ClassFileImporter().importPaths(paths), paths));
    }

    private static JavaClasses required(JavaClasses classes, Object from) {
        if (classes.isEmpty()) {
            throw new IllegalArgumentException("no class to check in " + from);
        }
        return classes;
    }

    /**
     * Leaves out the classes of every source set but main ({@code build/classes/java/<source set>}): ArchUnit's own option knows the
     * built-in test source set only, and the test suites by size (integrationTest, processTest, repositoryScanTest) are not production
     * code either, nor are the test fixtures of a module, in its build folder or in the jar that another module gets. Classes in the
     * other jars (the main code of the other modules) are kept.
     */
    private static final ImportOption NO_OTHER_SOURCE_SET = location -> !location.matches(
            java.util.regex.Pattern.compile(".*/build/classes/[^/]+/(?!main/)[^/]+/.*|.*-test-fixtures\\.jar!/.*"));

    /**
     * Lombok writes code while javac runs, and no class file may refer to it, for it is on no runtime classpath.
     *
     * @return the rule
     */
    public static ArchRule noLombok() {
        return noClasses().should().dependOnClassesThat().resideInAnyPackage("lombok..");
    }

    /**
     * No class starts a process.
     *
     * @return the rule
     */
    public static ArchRule noProcessExecution() {
        DescribedPredicate<JavaMethodCall> runtimeExec = DescribedPredicate.describe(
                "calls any Runtime.exec(..) overload",
                call -> call.getTargetOwner().isEquivalentTo(Runtime.class)
                        && "exec".equals(call.getTarget().getName()));
        return noClasses().should().dependOnClassesThat().haveFullyQualifiedName("java.lang.ProcessBuilder")
                .orShould().callMethodWhere(runtimeExec);
    }

    /**
     * No class writes to the standard streams, prints a stack trace or uses a logging library other than SLF4J.
     *
     * @return the rule
     */
    public static ArchRule noStandardStreamsAndOtherLoggers() {
        // the bytecode names the static type of the receiver (an Exception, an IOException...), so the owner is matched by
        // what it extends rather than equal to Throwable; an access is a call or a method reference
        DescribedPredicate<JavaAccess<?>> printedStackTrace = DescribedPredicate.describe(
                "prints a stack trace (Throwable.printStackTrace on any Throwable)",
                access -> access.getTargetOwner().isAssignableTo(Throwable.class)
                        && "printStackTrace".equals(access.getTarget().getName()));
        return noClasses().should().accessField(System.class, "out")
                .orShould().accessField(System.class, "err")
                .orShould().accessTargetWhere(printedStackTrace)
                .orShould().dependOnClassesThat().resideInAnyPackage("java.util.logging..", "org.apache.log4j..",
                        "org.apache.logging..", "org.apache.commons.logging..");
    }

    /**
     * No decision by the file separator and no operating system switch of a test (the bytecode part of
     * {@link SourceRules#operatingSystemDetection}).
     *
     * @return the rule
     */
    public static ArchRule noOperatingSystemDetection() {
        return noClasses().should().accessField(java.io.File.class, "separator")
                .orShould().accessField(java.io.File.class, "separatorChar")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.junit.jupiter.api.condition.OS")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.junit.jupiter.api.condition.EnabledOnOs")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.junit.jupiter.api.condition.DisabledOnOs");
    }

    /**
     * Which kind of file system the process works on (POSIX modes, ACLs, DOS attributes) and what makes a file or a folder
     * private are decided in the allowed packages only. No other class asks {@code FileSystem.supportedFileAttributeViews()},
     * names a view or a set of attributes of a kind of file system (the argument of {@code Files.getFileAttributeView} and
     * {@code Files.readAttributes}), makes a permission attribute or a mode string ({@code PosixFilePermissions}), reads and
     * sets the permissions of a file with {@code Files.getPosixFilePermissions} and {@code Files.setPosixFilePermissions}, reads
     * or sets an attribute by its name ({@code Files.getAttribute}, {@code Files.setAttribute}) or sets the owner of a file
     * ({@code Files.setOwner}).
     *
     * @param allowedPackages the package identifiers (ArchUnit syntax, such as {@code "com.example.files.."}) that may, at least one
     * @return the rule
     */
    public static ArchRule fileSystemKindIsAskedOnlyIn(String... allowedPackages) {
        if (allowedPackages.length == 0) {
            throw new IllegalArgumentException("no package that may ask the kind of a file system");
        }
        return noClasses().that().resideOutsideOfPackages(allowedPackages)
                .should().callMethod(java.nio.file.FileSystem.class, "supportedFileAttributeViews")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.PosixFileAttributeView")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.PosixFileAttributes")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.AclFileAttributeView")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.DosFileAttributeView")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.DosFileAttributes")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.nio.file.attribute.PosixFilePermissions")
                .orShould().callMethod(java.nio.file.Files.class, "getPosixFilePermissions", java.nio.file.Path.class,
                        java.nio.file.LinkOption[].class)
                .orShould().callMethod(java.nio.file.Files.class, "setPosixFilePermissions", java.nio.file.Path.class,
                        java.util.Set.class)
                .orShould().callMethod(java.nio.file.Files.class, "getAttribute", java.nio.file.Path.class, String.class,
                        java.nio.file.LinkOption[].class)
                .orShould().callMethod(java.nio.file.Files.class, "setAttribute", java.nio.file.Path.class, String.class,
                        Object.class, java.nio.file.LinkOption[].class)
                .orShould().callMethod(java.nio.file.Files.class, "setOwner", java.nio.file.Path.class,
                        java.nio.file.attribute.UserPrincipal.class);
    }

    /**
     * Every class with a {@code main} method that starts a program ({@code main()} or {@code main(String[])}) calls the named
     * method (with no parameters), such as one that pins the time zone of the JVM before anything reads it.
     *
     * @param ownerType the binary name of the class that declares the method
     * @param methodName the name of the method
     * @return the rule
     */
    public static ArchRule mainMethodsCall(String ownerType, String methodName) {
        return classes()
                .that(DescribedPredicate.describe("have a main method",
                        (JavaClass type) -> type.getMethods().stream().anyMatch(ArchitectureRules::startsAProgram)))
                .should().callMethod(ownerType, methodName);
    }

    /**
     * No class keeps state in a {@code ThreadLocal}.
     *
     * @return the rule
     */
    public static ArchRule noThreadLocalAndNoMutableStatics() {
        return noClasses().should().dependOnClassesThat().haveFullyQualifiedName("java.lang.ThreadLocal");
    }

    /**
     * Every static field is final.
     *
     * @return the rule
     */
    public static ArchRule staticFieldsAreFinal() {
        return fields().that().areStatic().should().beFinal();
    }

    /** What starts a virtual thread, or turns them on in a builder or an executor, by name: some are methods of Spring. */
    private static final Set<String> VIRTUAL_THREADS = Set.of("ofVirtual", "startVirtualThread", "newVirtualThreadPerTaskExecutor",
            "setVirtualThreads", "virtualThreads");

    /**
     * No virtual threads: one that loads a class cannot leave its carrier while it waits for a lock (JDK 25). When such threads
     * hold every carrier and the owner of the lock is a virtual thread too, the program stops for good. A method reference
     * starts them like a call, and the executor of Spring that has no other threads is refused as a class.
     *
     * @return the rule
     */
    public static ArchRule noVirtualThreads() {
        return noClasses().should().accessTargetWhere(DescribedPredicate.describe("starts virtual threads",
                (JavaAccess<?> access) -> VIRTUAL_THREADS.contains(access.getTarget().getName())))
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.springframework.core.task.VirtualThreadTaskExecutor");
    }

    private static final String COMPONENT = "org.springframework.stereotype.Component";
    private static final String BEAN = "org.springframework.context.annotation.Bean";

    /**
     * A bean has one constructor, whether its class is a component or a {@code @Bean} method makes it: the container builds it in one
     * way only, and a second constructor would be there for the tests alone. A {@code @Bean} method is followed to every class of its
     * type that is made in what it runs, whatever the methods on the way say that they answer.
     *
     * @param all the classes of the application
     * @return the rule
     */
    public static ArchRule beansHaveOneConstructor(JavaClasses all) {
        Set<JavaClass> beans = beanTypes(all);
        return classes().that(DescribedPredicate.describe("are beans", beans::contains))
                .should(ArchCondition.from(DescribedPredicate.describe("have one constructor at most",
                        type -> type.getConstructors().size() <= 1)));
    }

    /**
     * The types that the container makes: the components among the classes, and every type that a {@code @Bean} method answers or
     * makes on the way to its answer.
     *
     * @param all the classes of the application
     * @return the bean types
     */
    public static Set<JavaClass> beanTypes(JavaClasses all) {
        return BEAN_TYPES.computeIfAbsent(all, ArchitectureRules::findBeanTypes);
    }

    private static Set<JavaClass> findBeanTypes(JavaClasses all) {
        Stream<JavaClass> components = all.stream()
                .filter(type -> type.isAnnotatedWith(COMPONENT) || type.isMetaAnnotatedWith(COMPONENT));
        Stream<JavaClass> made = all.stream().flatMap(type -> type.getMethods().stream())
                .filter(method -> method.isAnnotatedWith(BEAN))
                .flatMap(method -> Stream.concat(Stream.of(method.getRawReturnType()),
                        CallReach.byAnyCode(_ -> true).reached(method).stream()
                        .flatMap(unit -> unit.getAccessesFromSelf().stream()).filter(ArchitectureRules::makesAnInstance)
                        .map(JavaAccess::getTargetOwner)
                        .filter(type -> type.isAssignableTo(method.getRawReturnType().getName()))));
        return Stream.concat(components, made).collect(Collectors.toUnmodifiableSet());
    }

    /** A class that says how beans are put together: a configuration, or a class with a {@code @Bean} method. */
    private static boolean isConfiguration(JavaClass type) {
        return type.isAnnotatedWith(CONFIGURATION) || type.isMetaAnnotatedWith(CONFIGURATION)
                || type.getMethods().stream().anyMatch(method -> method.isAnnotatedWith(BEAN));
    }

    /** The class and the classes that it is declared in, the innermost first. */
    private static Stream<JavaClass> withEnclosing(JavaClass type) {
        return Stream.iterate(java.util.Optional.of(type), java.util.Optional::isPresent,
                inner -> inner.flatMap(JavaClass::getEnclosingClass)).map(java.util.Optional::orElseThrow);
    }

    /** Whether the one class is neither the other nor declared inside it. */
    private static boolean isOutside(JavaClass inner, JavaClass outer) {
        return withEnclosing(inner).noneMatch(outer::equals);
    }

    /** The programs that use Spring ({@link OwnCode#program}): those with a class that depends on it. */
    private static Set<String> springPrograms(OwnCode code) {
        return code.classes().stream().filter(type -> type.getDirectDependenciesFromSelf().stream()
                        .anyMatch(dependency -> dependency.getTargetClass().getPackageName().startsWith("org.springframework.")))
                .map(code::program).collect(Collectors.toSet());
    }

    /**
     * Whether the Java launcher starts a program with the method: {@code main()} or {@code main(String[])}, not private; one that
     * is not static needs a constructor without parameters that is not private either.
     */
    private static boolean startsAProgram(JavaMethod method) {
        List<JavaClass> parameters = method.getRawParameterTypes();
        return "main".equals(method.getName()) && method.getRawReturnType().isEquivalentTo(void.class)
                && !method.getModifiers().contains(JavaModifier.PRIVATE)
                && (parameters.isEmpty() || parameters.size() == 1 && parameters.getFirst().isEquivalentTo(String[].class))
                && (method.getModifiers().contains(JavaModifier.STATIC) || method.getOwner().getConstructors().stream()
                        .anyMatch(constructor -> constructor.getRawParameterTypes().isEmpty()
                                && !constructor.getModifiers().contains(JavaModifier.PRIVATE)));
    }

    /**
     * Whether the class gets its parts from the container. It does not where objects are put together by hand for a reason: a
     * configuration, a condition, and the code that runs before there is a container, which is the entry point of a program and
     * what Spring itself makes from {@code spring.factories}.
     */
    private static boolean mustBeGivenItsParts(JavaClass type) {
        return withEnclosing(type).noneMatch(each -> isConfiguration(each) || BEFORE_THE_CONTAINER.stream().anyMatch(each::isAssignableTo)
                || each.getMethods().stream().anyMatch(ArchitectureRules::startsAProgram));
    }

    /** What Spring makes or calls while there is no container that could give it its parts. */
    private static final Set<String> BEFORE_THE_CONTAINER = Set.of("org.springframework.context.annotation.Condition",
            "org.springframework.boot.EnvironmentPostProcessor", "org.springframework.boot.diagnostics.FailureAnalyzer");

    /** A condition that reports each access of a class that the filter takes. */
    private static ArchCondition<JavaClass> makeNo(String what, Predicate<JavaAccess<?>> refused) {
        return new ArchCondition<>(what) {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                item.getAccessesFromSelf().stream().filter(refused)
                        .forEach(access -> events.add(SimpleConditionEvent.violated(access, access.getDescription())));
            }
        };
    }

    /**
     * A type that is a bean is made by the container. One made by hand elsewhere is a second object that the settings, the
     * proxies (transaction) and a replacement in the configuration do not reach. Configurations, conditions, code that runs before
     * the container and a type that makes itself (a factory method) are what builds objects; a static method elsewhere is no such
     * place. A program without Spring has no container and is left out (a program is a package directly below an own one); a
     * record is a value, whoever else makes one.
     * <b>Not found:</b> a type that no bean method and no component names, such as a helper that was never a bean.
     *
     * @param code the classes of the application, and the packages whose beans the rule is about
     * @return the rule
     */
    public static ArchRule beansAreMadeByTheContainerOnly(OwnCode code) {
        Set<JavaClass> beans = beanTypes(code.classes());
        Set<String> spring = springPrograms(code);
        return classes().should(makeNo("make no bean by hand", access -> {
            JavaClass made = access.getTargetOwner();
            return makesAnInstance(access) && code.owns(made.getName()) && beans.contains(made) && !made.isRecord()
                    && isOutside(access.getOriginOwner(), made) && spring.contains(code.program(access.getOriginOwner()))
                    && mustBeGivenItsParts(access.getOriginOwner());
        }));
    }

    /**
     * A bean does not make its collaborators. Refused is what can be told apart for certain: a bean makes an own class, no record,
     * enum or exception and no part of its own, whose constructor takes an own bean. <b>Not found:</b> a collaborator whose
     * constructor takes no own bean (only values, types of the JDK or of a library, or nothing). By the types alone it cannot be told
     * from a value that is made for one call.
     *
     * @param code the classes of the application, and the packages of the own classes
     * @return the rule
     */
    public static ArchRule beansDoNotMakeTheirCollaborators(OwnCode code) {
        Set<JavaClass> beans = beanTypes(code.classes());
        Set<JavaClass> own = beans.stream().filter(type -> code.owns(type.getName())).collect(Collectors.toSet());
        Set<JavaClass> injected = Stream.concat(own.stream(), own.stream().flatMap(type -> type.getAllRawInterfaces().stream())
                .filter(type -> code.owns(type.getName()))).collect(Collectors.toSet());
        return classes().should(makeNo("make no collaborator of their own", access -> {
            JavaClass made = access.getTargetOwner();
            JavaClass origin = access.getOriginOwner();
            return makesAnInstance(access) && code.owns(made.getName()) && !beans.contains(made)
                    && !made.isRecord() && !made.isEnum() && !made.isAssignableTo(Throwable.class)
                    && isOutside(made, origin) && isOutside(origin, made) && withEnclosing(origin).anyMatch(beans::contains)
                    && mustBeGivenItsParts(origin)
                    && made.getConstructors().stream().flatMap(constructor -> constructor.getRawParameterTypes().stream())
                            .anyMatch(injected::contains);
        }));
    }

    private static final String BEAN_FACTORY = "org.springframework.beans.factory.BeanFactory";

    /**
     * A bean is given its parts and does not fetch them from the container (a service locator). A class that makes a context
     * of its own reads what it built there, and an interface that a base class of a library brings is not asked for by the own code.
     *
     * @param all the classes of the application
     * @return the rule
     */
    public static ArchRule beansDoNotLookUpBeans(JavaClasses all) {
        Set<JavaClass> beans = beanTypes(all);
        ArchCondition<JavaClass> noLookup = makeNo("fetch no bean from the container",
                access -> access.getTargetOwner().isAssignableTo(BEAN_FACTORY) && access.getTarget().getName().startsWith("getBean")
                        && !makesAContext(access.getOriginOwner()));
        return classes().that(DescribedPredicate.describe("are beans",
                (JavaClass type) -> withEnclosing(type).anyMatch(beans::contains)))
                .should(noLookup)
                .andShould(ArchCondition.from(DescribedPredicate.describe("do not ask for the container",
                        (JavaClass type) -> type.getRawInterfaces().stream().noneMatch(each -> AWARE.contains(each.getName())))));
    }

    private static final Set<String> AWARE = Set.of("org.springframework.beans.factory.BeanFactoryAware",
            "org.springframework.context.ApplicationContextAware");

    private static boolean makesAContext(JavaClass type) {
        return type.getAccessesFromSelf().stream().anyMatch(access -> makesAnInstance(access)
                && access.getTargetOwner().isAssignableTo("org.springframework.context.ApplicationContext"));
    }

    /**
     * A call inside a class goes past the proxy, so the {@code @Transactional} of the called method does nothing. Refused is
     * such a call where it matters: a way into the caller opens no transaction, or a read-only one for a writing method, or one
     * with other rollback rules. A private method without the annotation is entered only through its callers, so it runs in
     * their transaction. A private, static or final method with the annotation is refused too: no proxy reaches it.
     *
     * @return the rule
     */
    public static ArchRule transactionsAreNotBypassedBySelfCalls() {
        return classes().should(new ArchCondition<>("reach a transaction through the proxy only") {
            @Override
            public void check(JavaClass type, ConditionEvents events) {
                type.getMethods().stream().filter(method -> method.isAnnotatedWith(TRANSACTIONAL))
                        .filter(method -> Stream.of(JavaModifier.PRIVATE, JavaModifier.STATIC, JavaModifier.FINAL)
                                .anyMatch(method.getModifiers()::contains))
                        .forEach(method -> events.add(SimpleConditionEvent.violated(method,
                                method.getFullName() + " is annotated, but no proxy can reach it at "
                                        + method.getSourceCodeLocation())));
                type.getCodeUnits().forEach(origin -> origin.getAccessesFromSelf().stream()
                        .filter(access -> java.util.Objects.equals(access.getTargetOwner(), type))
                        .forEach(access -> {
                            if (access.getTarget() instanceof AccessTarget.CodeUnitAccessTarget target
                                    && target.resolveMember().filter(called -> bypasses(origin, called)).isPresent()) {
                                events.add(SimpleConditionEvent.violated(access, access.getDescription()
                                        + ": the transaction of the called method does not start"));
                            }
                        }));
            }
        });
    }

    private static boolean bypasses(JavaCodeUnit origin, JavaCodeUnit called) {
        return transactionOfCalled(called).map(wanted -> !runsWithin(origin, wanted, new HashSet<>())).orElse(false);
    }

    /** Whether every way into the unit has opened a transaction that serves the wanted one. */
    private static boolean runsWithin(JavaCodeUnit unit, Transaction wanted, Set<JavaCodeUnit> seen) {
        return transactionOf(unit)
                .map(open -> !(open.readOnly() && !wanted.readOnly())
                        && java.util.Objects.equals(open.rollbackRules(), wanted.rollbackRules()))
                .orElseGet(() -> entersWithin(unit, wanted, seen));
    }

    /** For a unit that opens no transaction itself: only a private method has all its ways in within view, its callers. */
    private static boolean entersWithin(JavaCodeUnit unit, Transaction wanted, Set<JavaCodeUnit> seen) {
        if (unit.isConstructor() || !unit.getModifiers().contains(JavaModifier.PRIVATE)) {
            return false;
        }
        // a unit that was looked at already adds no further way in
        if (!seen.add(unit)) {
            return true;
        }
        Set<? extends JavaAccess<?>> callers = unit.getAccessesToSelf();
        return !callers.isEmpty() && callers.stream().allMatch(call -> runsWithin(call.getOrigin(), wanted, seen));
    }

    private record Transaction(boolean readOnly, String rollbackRules) {
    }

    /** The transaction that a call through the proxy would open: of the method, else of its class. */
    private static java.util.Optional<Transaction> transactionOf(JavaCodeUnit unit) {
        if (unit.isConstructor()) {
            return java.util.Optional.empty();
        }
        return unit.tryGetAnnotationOfType(TRANSACTIONAL).map(ArchitectureRules::transaction)
                .or(() -> unit.getOwner().tryGetAnnotationOfType(TRANSACTIONAL).map(ArchitectureRules::transaction));
    }

    /** As {@link #transactionOf}, for a called method: the annotation of a class reaches only what a proxy can intercept. */
    private static java.util.Optional<Transaction> transactionOfCalled(JavaCodeUnit called) {
        return called.isAnnotatedWith(TRANSACTIONAL) || !called.getModifiers().contains(JavaModifier.PRIVATE)
                && !called.getModifiers().contains(JavaModifier.STATIC) ? transactionOf(called) : java.util.Optional.empty();
    }

    private static Transaction transaction(JavaAnnotation<?> annotation) {
        return new Transaction(Boolean.TRUE.equals(annotation.get("readOnly").orElse(false)),
                Stream.of("rollbackFor", "noRollbackFor", "rollbackForClassName", "noRollbackForClassName")
                        .map(name -> java.util.Arrays.deepToString(new Object[] {annotation.get(name).orElse("")}))
                        .collect(Collectors.joining()));
    }

    /**
     * Nothing commits or rolls back by hand, neither on a connection nor on a transaction manager; a transaction is
     * {@code @Transactional}. ({@link #noTransactionTemplate} and {@link #noHandMadeTransactionControl} close the other ways.)
     *
     * @return the rule
     */
    public static ArchRule noHandMadeCommit() {
        return noClasses().should().accessTargetWhere(
                DescribedPredicate.describe("commits or rolls back by hand", ArchitectureRules::commitsByHand));
    }

    /**
     * The services in the packages reach HTTP and the database through an abstraction. Only an adapter package and a
     * configuration name the client of a library, the client of the JDK or a JDBC connection.
     *
     * @param adapterPackage the package identifier of the adapters, such as {@code "..http.."}
     * @param packages the package identifiers of the services
     * @return the rule
     */
    public static ArchRule servicesAreNotBoundToHttpOrJdbc(String adapterPackage, String... packages) {
        return noClasses().that().resideInAnyPackage(packages)
                .and().resideOutsideOfPackage(adapterPackage)
                .and(DescribedPredicate.describe("are no configuration", (JavaClass type) -> !isConfiguration(type)))
                .should().dependOnClassesThat().resideInAnyPackage("org.apache.hc..", "java.net.http..")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.sql.Connection")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.sql.DriverManager");
    }

    /**
     * A bean starts no thread and makes no executor. Such a thread is outside the shutdown, the error handling and the
     * settings of the container; the executor is a bean of a configuration and is injected.
     *
     * @param all the classes of the application
     * @return the rule
     */
    public static ArchRule beansStartNoThreads(JavaClasses all) {
        Set<JavaClass> beans = beanTypes(all);
        return classes().that(DescribedPredicate.describe("are beans",
                (JavaClass type) -> withEnclosing(type).anyMatch(beans::contains) && !isConfiguration(type)))
                .should(makeNo("start no thread and make no executor", access -> {
                    JavaClass target = access.getTargetOwner();
                    String member = access.getTarget().getName();
                    return target.isEquivalentTo(java.util.concurrent.Executors.class)
                            || target.isEquivalentTo(Thread.class) && "ofPlatform".equals(member)
                            || makesAnInstance(access) && mustBeGivenItsParts(access.getOriginOwner())
                                    && (target.isAssignableTo(Thread.class) || target.isAssignableTo(java.util.Timer.class)
                                            || target.isAssignableTo(java.util.concurrent.Executor.class));
                }));
    }

    /**
     * A test may make the one bean that it tests and give it fakes, mocks and values, but it does not put own beans together.
     * Refused is an own bean that a test makes by hand and that another own bean, made by hand in the same top-level class, takes in
     * its constructor: there the container assembles, so the test sees the object that the product runs. Refused too is a bean that a
     * test makes by hand when the top-level class fetched a part that the bean takes from a container, directly or through a helper
     * of the tests: that is the same assembly with the {@code new} of the part moved. A generic helper that answers the class it is
     * asked for ({@code <T> T bean(Class<T>)}), itself or through another such helper, fetches the classes named on the lines that
     * call it, for the beans that the same method makes. A configuration of a test may make beans, for Spring calls it. Test code is
     * what {@link #isTestCode} says. <b>Not found:</b> an assembly spread over two top-level classes without a container (a fixture
     * makes the part with {@code new} and the test makes the whole), and a part that one method asks of a generic helper and another
     * one hands on. Also refused, although it may assemble nothing: a class that makes the two, or calls {@code getBean} for one, in
     * different tests.
     *
     * @param code every class, main and test code, and the packages of the own classes
     * @return the rule
     */
    public static ArchRule testsAssembleNoBeans(OwnCode code) {
        JavaClasses all = code.classes();
        Set<JavaClass> beans = beanTypes(all).stream()
                .filter(type -> code.owns(type.getName()) && !type.isRecord())
                .collect(Collectors.toSet());
        Set<String> spring = springPrograms(code);
        Set<JavaClass> present = new HashSet<>(all);
        Map<JavaClass, List<JavaClass>> families = all.stream()
                .collect(Collectors.groupingBy(type -> outermost(type, present)));
        return classes().should(new ArchCondition<>("put no beans together by hand") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                if (!java.util.Objects.equals(outermost(item, present), item)) {
                    return;
                }
                List<JavaAccess<?>> made = families.getOrDefault(item, List.of()).stream()
                        .flatMap(member -> member.getAccessesFromSelf().stream())
                        .filter(access -> makesAnInstance(access) && beans.contains(access.getTargetOwner())
                                && spring.contains(code.program(access.getTargetOwner()))
                                && mustBeGivenItsParts(access.getOriginOwner()))
                        .toList();
                Set<JavaClass> wholes = made.stream().map(JavaAccess::getTargetOwner).collect(Collectors.toSet());
                Set<JavaClass> fetched = families.getOrDefault(item, List.of()).stream()
                        .flatMap(member -> member.getCodeUnits().stream())
                        .flatMap(unit -> fetchedBy(unit, beans)).collect(Collectors.toSet());
                made.forEach(whole -> Stream.concat(fetched.stream(), askedFor(whole.getOrigin(), beans))
                        .filter(part -> !java.util.Objects.equals(part, whole.getTargetOwner())
                                && takes(whole.getTargetOwner(), part, code))
                        .findFirst()
                        .ifPresent(part -> events.add(SimpleConditionEvent.violated(whole, whole.getDescription()
                                + ": takes " + part.getSimpleName() + " that the test fetched from a container"))));
                made.forEach(part -> wholes.stream().filter(whole -> !java.util.Objects.equals(whole, part.getTargetOwner()))
                        // a fake is a class of the tests that is given to a bean of the product
                        .filter(whole -> (!isTestCode(part.getTargetOwner()) || isTestCode(whole))
                                && takes(whole, part.getTargetOwner(), code))
                        .findFirst()
                        .ifPresent(whole -> events.add(SimpleConditionEvent.violated(part, part.getDescription()
                                + ": a part of " + whole.getSimpleName() + ", which the container assembles"))));
            }
        });
    }

    /**
     * The beans that the code of a test takes from a container: the classes it names where it calls {@code getBean}, and what
     * a helper of the tests that fetches from a container answers.
     */
    private static Stream<JavaClass> fetchedBy(JavaCodeUnit unit, Set<JavaClass> beans) {
        Stream<JavaClass> named = callsGetBean(unit)
                ? unit.getReferencedClassObjects().stream().map(ReferencedClassObject::getValue)
                : Stream.of();
        Stream<JavaClass> answered = unit.getAccessesFromSelf().stream()
                .flatMap(access -> testCodeCalled(access).stream())
                .filter(called -> fetches(called, new HashSet<>()))
                .map(JavaCodeUnit::getRawReturnType);
        return Stream.concat(named, answered).filter(beans::contains);
    }

    /**
     * The beans that the code asks a generic helper of the tests for: the classes it names on the lines that call one. Only of
     * these lines, for a method that asks for one bean names other classes too, such as the one it mocks.
     */
    private static Stream<JavaClass> askedFor(JavaCodeUnit unit, Set<JavaClass> beans) {
        Set<Integer> asking = unit.getAccessesFromSelf().stream()
                .filter(access -> testCodeCalled(access)
                        .filter(called -> answersTheClassAskedFor(called) && fetches(called, new HashSet<>()))
                        .isPresent())
                .map(JavaAccess::getLineNumber)
                .collect(Collectors.toSet());
        return unit.getReferencedClassObjects().stream().filter(named -> asking.contains(named.getLineNumber()))
                .map(ReferencedClassObject::getValue).filter(beans::contains);
    }

    private static Optional<JavaCodeUnit> testCodeCalled(JavaAccess<?> access) {
        if (access.getTarget() instanceof AccessTarget.CodeUnitAccessTarget target) {
            return target.resolveMember().<JavaCodeUnit>map(member -> member).filter(called -> isTestCode(called.getOwner()));
        }
        return Optional.empty();
    }

    /** Whether the code calls {@code getBean}, itself or through generic helpers of the tests. */
    private static boolean fetches(JavaCodeUnit unit, Set<JavaCodeUnit> seen) {
        return seen.add(unit) && (callsGetBean(unit) || unit.getAccessesFromSelf().stream()
                .flatMap(access -> testCodeCalled(access).stream())
                .anyMatch(called -> answersTheClassAskedFor(called) && fetches(called, seen)));
    }

    /** Whether the code unit is a {@code <T> T name(Class<T> ...)}: it hands out what the caller names. */
    private static boolean answersTheClassAskedFor(JavaCodeUnit unit) {
        return unit.getReturnType() instanceof JavaTypeVariable<?>
                && unit.getRawParameterTypes().stream().anyMatch(type -> type.isEquivalentTo(Class.class));
    }

    private static boolean callsGetBean(JavaCodeUnit unit) {
        // a helper is asked about once for every call of it, so its answer is kept
        return ASKS_A_CONTAINER.computeIfAbsent(unit, asked -> asked.getAccessesFromSelf().stream()
                .anyMatch(access -> access.getTargetOwner().isAssignableTo(BEAN_FACTORY)
                        && access.getTarget().getName().startsWith("getBean")));
    }

    /** Whether a constructor of the whole asks for the part, as itself, as an interface of it or inside a generic type. */
    private static boolean takes(JavaClass whole, JavaClass part, OwnCode code) {
        return whole.getConstructors().stream().flatMap(constructor -> constructor.getParameterTypes().stream())
                .flatMap(parameter -> parameter.getAllInvolvedRawTypes().stream())
                .anyMatch(asked -> code.owns(asked.getName()) && part.isAssignableTo(asked.getName()));
    }

    /** The outermost of the class and the classes that it is declared in, as far as they are among the classes given. */
    private static JavaClass outermost(JavaClass type, Set<JavaClass> present) {
        List<JavaClass> among = withEnclosing(type).filter(present::contains).toList();
        return among.isEmpty() ? type : among.getLast();
    }

    /**
     * Whether the class was compiled from a source set other than main (the {@code build/classes/java} layout of Gradle).
     *
     * @param type the class
     * @return true for test code
     */
    public static boolean isTestCode(JavaClass type) {
        String uri = type.getSource().map(source -> source.getUri().toString()).orElse("");
        return uri.contains("/build/classes/java/") && !uri.contains("/build/classes/java/main/");
    }

    private static boolean isHttpOrJdbcClient(JavaClass type) {
        String name = type.getName();
        return name.startsWith("java.net.http.") || name.startsWith("org.apache.hc.")
                || "java.sql.Connection".equals(name) || "java.sql.DriverManager".equals(name);
    }

    /**
     * A test of the packages calls HTTP and the database through the shared tools of the tests, so what a request or a
     * transaction is stands in one place. Refused is a call of a client or a connection and a type of the test that is one. A test
     * may hold such an object and hand it to the product.
     *
     * @param sharedTool whether a class is one of the shared tools, which may
     * @param packages the package identifiers of the tests the rule is about
     * @return the rule
     */
    public static ArchRule testsUseNoClientOfTheirOwn(Predicate<JavaClass> sharedTool, String... packages) {
        return classes().that().resideInAnyPackage(packages)
                .and(DescribedPredicate.describe("are no shared tool", sharedTool.negate()::test))
                .should(makeNo("call no HTTP client and no connection",
                        access -> isHttpOrJdbcClient(access.getTargetOwner())))
                .andShould(ArchCondition.from(DescribedPredicate.describe("are no client themselves",
                        (JavaClass type) -> Stream.concat(type.getAllRawSuperclasses().stream(),
                                type.getAllRawInterfaces().stream()).noneMatch(ArchitectureRules::isHttpOrJdbcClient))));
    }

    /**
     * As {@link #noHandMadeCommit}, for test code: only the shared tools commit or roll back by hand.
     *
     * @param sharedTool whether a class is one of the shared tools, which may
     * @return the rule
     */
    public static ArchRule testsCommitThroughTheSharedTools(Predicate<JavaClass> sharedTool) {
        return classes().that(DescribedPredicate.describe("are no shared tool", sharedTool.negate()::test))
                .should(makeNo("commit or roll back nothing by hand", ArchitectureRules::commitsByHand));
    }

    private static boolean commitsByHand(JavaAccess<?> access) {
        return access.getTargetOwner().isAssignableTo(java.sql.Connection.class)
                && Set.of("commit", "rollback", "setAutoCommit").contains(access.getTarget().getName())
                || access.getTargetOwner().isAssignableTo("org.springframework.transaction.PlatformTransactionManager")
                        && Set.of("getTransaction", "commit", "rollback").contains(access.getTarget().getName());
    }

    /** Whether the access makes an instance; the call of a constructor of the same instance or its superclass makes none. */
    private static boolean makesAnInstance(JavaAccess<?> access) {
        return JavaConstructor.CONSTRUCTOR_NAME.equals(access.getTarget().getName())
                && !(access.getOrigin().isConstructor() && access.getOriginOwner().isAssignableTo(access.getTargetOwner().getName()));
    }

    private static final Set<String> JSON_MAPPERS = Set.of("tools.jackson.databind.json.JsonMapper",
            "tools.jackson.databind.ObjectMapper");
    private static final Set<String> MAKES_A_MAPPER = Set.of("builder", "shared", JavaConstructor.CONSTRUCTOR_NAME);

    /**
     * No class makes a {@code JsonMapper} of its own, no {@code JsonMapper.builder()}, no {@code JsonMapper.shared()} and no
     * {@code new JsonMapper()}: the mapper of the container is injected, so that every JSON is written and read with the same
     * settings.
     *
     * @return the rule
     */
    public static ArchRule noOwnJsonMapper() {
        return noClasses().should().accessTargetWhere(DescribedPredicate.describe("makes a JsonMapper",
                (JavaAccess<?> access) -> JSON_MAPPERS.contains(access.getTargetOwner().getName())
                        && MAKES_A_MAPPER.contains(access.getTarget().getName())));
    }

    private static final String TRANSACTIONAL = "org.springframework.transaction.annotation.Transactional";
    private static final String SERVICE = "org.springframework.stereotype.Service";

    /**
     * Nothing opens a transaction by hand. A transaction is declared with {@code @Transactional} on a service method;
     * {@code TransactionTemplate} (made with {@code new}, or injected) is not used.
     *
     * @return the rule
     */
    public static ArchRule noTransactionTemplate() {
        return noClasses().should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.transaction.support.TransactionTemplate");
    }

    private static final Set<String> SAVEPOINT_OWNERS = Set.of("org.springframework.transaction.TransactionStatus",
            "org.springframework.transaction.SavepointManager");
    private static final Set<String> SAVEPOINT_METHODS = Set.of("createSavepoint", "rollbackToSavepoint",
            "releaseSavepoint");

    /**
     * No class manages a transaction or a savepoint by hand: {@code TransactionAspectSupport} (the handle of the current
     * transaction: {@code currentTransactionStatus()}, {@code setRollbackOnly()}) is not used, and neither are the savepoint methods
     * of {@code TransactionStatus}. A transaction by annotation that stands in for one made by hand (a propagation other than the
     * default) is what {@link PrincipleRules#refusedPropagations} finds.
     *
     * @return the rule
     */
    public static ArchRule noHandMadeTransactionControl() {
        DescribedPredicate<JavaMethodCall> savepointCall = DescribedPredicate.describe(
                "call createSavepoint, rollbackToSavepoint or releaseSavepoint of TransactionStatus or SavepointManager",
                call -> SAVEPOINT_OWNERS.contains(call.getTargetOwner().getName())
                        && SAVEPOINT_METHODS.contains(call.getTarget().getName()));
        return noClasses().should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.transaction.interceptor.TransactionAspectSupport")
                .orShould().callMethodWhere(savepointCall);
    }

    private static final String CONFIGURATION = "org.springframework.context.annotation.Configuration";

    /**
     * No class makes its own database plumbing: no {@code JdbcClient.create(..)}, no {@code new TransactionTemplate(..)} and no
     * {@code new DataSourceTransactionManager(..)} outside a {@code @Configuration} class. The {@code JdbcClient} and the
     * transaction manager are beans of the container, and a transaction is {@code @Transactional}.
     *
     * @param allowedClassNames classes that still do, each to be named in the test with its reason
     * @return the rule
     */
    public static ArchRule noOwnJdbcPlumbing(String... allowedClassNames) {
        java.util.Set<String> allowed = java.util.Set.of(allowedClassNames);
        DescribedPredicate<JavaClass> notAConfiguration = DescribedPredicate.describe(
                "are no @Configuration class and not one of the named exceptions",
                type -> !type.isAnnotatedWith(CONFIGURATION) && !allowed.contains(type.getName()));
        DescribedPredicate<JavaMethodCall> createsJdbcClient = DescribedPredicate.describe("call JdbcClient.create(..)",
                call -> "org.springframework.jdbc.core.simple.JdbcClient".equals(call.getTargetOwner().getName())
                        && "create".equals(call.getTarget().getName()));
        DescribedPredicate<JavaConstructorCall> createsTransactionPlumbing = DescribedPredicate.describe(
                "call a constructor of TransactionTemplate or DataSourceTransactionManager",
                call -> "org.springframework.transaction.support.TransactionTemplate".equals(call.getTargetOwner().getName())
                        || "org.springframework.jdbc.datasource.DataSourceTransactionManager"
                                .equals(call.getTargetOwner().getName()));
        return noClasses().that(notAConfiguration).should().callMethodWhere(createsJdbcClient)
                .orShould().callConstructorWhere(createsTransactionPlumbing);
    }

    /**
     * The transaction boundary is the service layer. A class that is no {@code @Service} is not annotated with
     * {@code @Transactional}.
     *
     * @return the rule
     */
    public static ArchRule transactionalOnlyOnServiceClasses() {
        return noClasses().that().areNotAnnotatedWith(SERVICE).should().beAnnotatedWith(TRANSACTIONAL);
    }

    /**
     * The same for a method: only a method of a {@code @Service} is {@code @Transactional}.
     *
     * @return the rule
     */
    public static ArchRule transactionalOnlyOnServiceMethods() {
        return noMethods().that().areDeclaredInClassesThat().areNotAnnotatedWith(SERVICE).should()
                .beAnnotatedWith(TRANSACTIONAL);
    }

    /**
     * No time without an injected {@code Clock}, no default zone, no old date classes.
     *
     * @param allowedPackages the package identifiers that may read the time themselves
     * @return the rule
     */
    public static ArchRule noAmbientTime(String... allowedPackages) {
        DescribedPredicate<JavaMethodCall> nowWithoutClock = DescribedPredicate.describe(
                "calls a java.time now(..) overload that does not take a Clock",
                call -> "now".equals(call.getTarget().getName())
                        && "java.time".equals(call.getTargetOwner().getPackageName())
                        && call.getTarget().getRawParameterTypes().stream()
                                .noneMatch(p -> p.isAssignableTo(Clock.class)));
        return noClasses().that().resideOutsideOfPackages(allowedPackages)
                .should().callMethodWhere(nowWithoutClock)
                .orShould().callMethod(java.time.ZoneId.class, "systemDefault")
                .orShould().callMethod(Clock.class, "systemDefaultZone")
                .orShould().callMethod(TimeZone.class, "getDefault")
                .orShould().callMethod(TimeZone.class, "setDefault", TimeZone.class)
                .orShould().callMethod(java.util.Calendar.class, "getInstance")
                .orShould().callMethod(System.class, "currentTimeMillis")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(Date.class.getName());
    }

    private static final Set<String> ERROR_ADVICE = Set.of("org.springframework.web.bind.annotation.ControllerAdvice",
            "org.springframework.web.bind.annotation.RestControllerAdvice");
    private static final String EXCEPTION_HANDLER = "org.springframework.web.bind.annotation.ExceptionHandler";
    private static final String ENTITY_EXCEPTION_HANDLER =
            "org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler";

    private static String[] requirePackages(String[] packages) {
        if (packages.length == 0) {
            throw new IllegalArgumentException("no package to check");
        }
        return packages;
    }

    /**
     * The types of a package of models are records, enums or interfaces. A class that the compiler makes (a synthetic one, such as
     * the switch table of an enum, or an anonymous one) is not a model type and is not judged.
     *
     * @param packages the package identifiers of the models, at least one
     * @return the rule
     * @throws IllegalArgumentException when no package is given
     */
    public static ArchRule typesAreRecordsEnumsOrInterfaces(String... packages) {
        return classes().that().resideInAnyPackage(requirePackages(packages))
                .should(new ArchCondition<JavaClass>("be a record, an enum or an interface") {
                    @Override
                    public void check(JavaClass type, ConditionEvents events) {
                        if (!type.getModifiers().contains(JavaModifier.SYNTHETIC) && !type.isAnonymousClass()
                                && !type.isRecord() && !type.isEnum() && !type.isInterface()) {
                            events.add(SimpleConditionEvent.violated(type,
                                    type.getName() + " is not a record, an enum or an interface"));
                        }
                    }
                });
    }

    /**
     * No class of the packages compares a text or bytes by the ordinary methods, whose time tells how much of a secret was right:
     * {@code String.equals}, {@code equalsIgnoreCase}, {@code contentEquals}, {@code compareTo}, {@code Arrays.equals} and
     * {@code Objects.equals}. {@code MessageDigest.isEqual} takes the same time for every content.
     *
     * @param packages the package identifiers whose classes hold secrets, at least one
     * @return the rule
     * @throws IllegalArgumentException when no package is given
     */
    public static ArchRule noPlainSecretComparison(String... packages) {
        DescribedPredicate<JavaMethodCall> plain = DescribedPredicate.describe(
                "compares a text or bytes without MessageDigest.isEqual", call -> {
                    String owner = call.getTargetOwner().getName();
                    String name = call.getTarget().getName();
                    return "java.lang.String".equals(owner)
                            && Set.of("equals", "equalsIgnoreCase", "contentEquals", "compareTo").contains(name)
                            || "equals".equals(name)
                            && ("java.util.Arrays".equals(owner) || "java.util.Objects".equals(owner));
                });
        return noClasses().that().resideInAnyPackage(requirePackages(packages)).should().callMethodWhere(plain);
    }

    /**
     * No class of the packages writes a response body of a servlet itself: filters and security handlers hand a failure to the
     * one place that writes bodies.
     *
     * @param packages the package identifiers, at least one
     * @return the rule
     * @throws IllegalArgumentException when no package is given
     */
    public static ArchRule noResponseBodyWrites(String... packages) {
        DescribedPredicate<JavaMethodCall> writes = DescribedPredicate.describe(
                "writes a response body (getWriter, getOutputStream)",
                call -> call.getTargetOwner().isAssignableTo("jakarta.servlet.ServletResponse")
                        && Set.of("getWriter", "getOutputStream").contains(call.getTarget().getName()));
        return noClasses().that().resideInAnyPackage(requirePackages(packages)).should().callMethodWhere(writes);
    }

    /**
     * There is one error advice, the given one: no other class is a controller advice, no other class declares an exception
     * handler, and the advice extends {@code ResponseEntityExceptionHandler}. The rule fails when the advice is not among the
     * classes.
     *
     * @param advice the one advice
     * @return the rule
     */
    public static ArchRule oneErrorAdvice(Class<?> advice) {
        String name = advice.getName();
        return classes().should(new ArchCondition<JavaClass>("leave the handling of errors to " + name) {
            private boolean seen;

            @Override
            public void init(java.util.Collection<JavaClass> all) {
                seen = false;
            }

            @Override
            public void check(JavaClass type, ConditionEvents events) {
                boolean isAdvice = ERROR_ADVICE.stream().anyMatch(type::isAnnotatedWith);
                if (type.getName().equals(name)) {
                    seen = true;
                    if (!isAdvice || !type.isAssignableTo(ENTITY_EXCEPTION_HANDLER)) {
                        events.add(SimpleConditionEvent.violated(type,
                                name + " is not a controller advice that extends ResponseEntityExceptionHandler"));
                    }
                    return;
                }
                if (isAdvice) {
                    events.add(SimpleConditionEvent.violated(type, type.getName() + " is a second controller advice"));
                }
                type.getMethods().stream().filter(method -> method.isAnnotatedWith(EXCEPTION_HANDLER))
                        .forEach(method -> events.add(SimpleConditionEvent.violated(method,
                                method.getFullName() + " handles an exception outside " + name)));
            }

            @Override
            public void finish(ConditionEvents events) {
                if (!seen) {
                    events.add(SimpleConditionEvent.violated(advice, "the advice " + name + " is not among the classes"));
                }
            }
        });
    }

    /**
     * A servlet filter is a component: its registration holds the URL pattern and the order only, and the container makes the
     * filter.
     *
     * @return the rule
     */
    public static ArchRule filtersAreComponents() {
        return classes().that().areAssignableTo("jakarta.servlet.Filter").and().areNotInterfaces().and()
                .doNotHaveModifier(JavaModifier.ABSTRACT).should().beAnnotatedWith(COMPONENT);
    }

    /**
     * No code catches the type outside the allowed packages, not even to throw it again. Only a catch of exactly this type is
     * found.
     *
     * @param caught          the type that may not be caught
     * @param allowedPackages the package identifiers that may catch it, such as the boundary of a driver
     * @return the rule
     */
    public static ArchRule noCodeCatches(Class<? extends Throwable> caught, String... allowedPackages) {
        String type = caught.getName();
        return classes().that().resideOutsideOfPackages(allowedPackages)
                .should(new ArchCondition<JavaClass>("not catch " + type) {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        for (JavaCodeUnit unit : item.getCodeUnits()) {
                            for (TryCatchBlock block : unit.getTryCatchBlocks()) {
                                if (block.getCaughtThrowables().stream().anyMatch(one -> type.equals(one.getName()))) {
                                    events.add(SimpleConditionEvent.violated(unit, unit.getFullName() + " catches " + type));
                                }
                            }
                        }
                    }
                });
    }

    /**
     * Every time of a model is an {@link Instant}: a field of a {@code java.time} type, a {@code java.util.Date} or a
     * {@code java.sql.Timestamp} is not, and neither is a field that is named {@code at} or ends with {@code At} and has
     * another type.
     *
     * @param modelPackage the package identifier of the models
     * @return the rule
     * @throws IllegalArgumentException when the package is blank
     */
    public static ArchRule timesAreInstants(String modelPackage) {
        if (modelPackage.isBlank()) {
            throw new IllegalArgumentException("no package to check");
        }
        return fields().that().areDeclaredInClassesThat().resideInAPackage(modelPackage)
                .should(new ArchCondition<JavaField>("hold a time as an Instant") {
                    @Override
                    public void check(JavaField field, ConditionEvents events) {
                        JavaClass type = field.getRawType();
                        boolean instant = type.isEquivalentTo(Instant.class);
                        boolean otherTime = !instant && (type.getPackageName().equals("java.time")
                                || type.isAssignableTo(Date.class));
                        if (otherTime || !instant && field.getName().matches(".*At|at")) {
                            events.add(SimpleConditionEvent.violated(field,
                                    field.getFullName() + " holds a time as " + type.getName()));
                        }
                    }
                });
    }
}
