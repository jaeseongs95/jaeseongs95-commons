// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.LoadableConstantEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LineNumber;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.invoke.MethodHandleInfo;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * The shape of an adapter at the edge of an application (a handler of a web or a protocol front end),
 * read from the class files: every handler method calls exactly one method of an application service and branches nowhere (no
 * {@code if}, no conditional expression, no loop, no {@code switch}). What the method hands the call and what it does with
 * the answer is conversion at the boundary, written without a branch in the handler; a conversion that has to look at a value
 * is a method of a class of presentation that the handler calls, and a check of the input or a choice between two services is
 * a method of the service. The application services are the types that the caller of the rule names.
 *
 * <p>What is looked at, starting from the handler method: its own body; the bodies of the lambdas it holds and of the methods
 * it names by a method reference (a lambda is followed by its synthetic name, so a lambda inside a lambda is followed too);
 * with {@link Options#followHelpers()} also the other methods of the same class that it calls (a private helper, so that a
 * second service call or a branch cannot be moved there), those that it inherits from a superclass or as a default method of an
 * interface among them (not those of the JDK, of Jakarta or of Spring); and, for each class that
 * {@link Options#collaborator()} names (the presentation classes of the same module), the methods that are called, to any depth. A collaborator may branch (a
 * presentation choice such as the name of a flash key is no business decision), but it must not reach an application service:
 * a handler that goes through such a class to a service would call the service where the rule cannot count it.
 *
 * <p>A call of a method of a type that the {@code service} test names counts as the call of a service method (a constructor
 * does not: a record of the application is a value); a call of anything else (a mapper, a ticket, the framework) is not counted.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class HandlerShape {

    /** The supertypes whose methods are no code of the build. */
    private static final List<String> LIBRARIES = List.of("java.", "javax.", "jdk.", "jakarta.", "org.springframework.");

    /**
     * How far the walk goes.
     *
     * @param followHelpers whether the other methods of the handler class that a handler calls are followed (their calls and
     *     their branches count as the handler's); the lambdas of the handler are followed in either case
     * @param collaborator tells by the binary name of a class whether it is a presentation class of the module whose
     *     methods are followed for a service they reach
     */
    public record Options(boolean followHelpers, Predicate<String> collaborator) {

        /**
         * The helpers of the handler class too, and the collaborators that {@code collaborator} names.
         *
         * @param collaborator as {@link Options}
         * @return the options
         */
        public static Options strict(Predicate<String> collaborator) {
            return new Options(true, collaborator);
        }
    }

    /**
     * Checks every handler method of the classes.
     *
     * @param classes the classes whose handler methods are checked
     * @param handler tells whether a method of such a class is a handler
     * @param service tells by the binary name of a class whether it is an application service
     * @param options how far the walk goes
     * @return one text per fault, naming the handler method; empty when every handler has that shape
     * @throws IllegalArgumentException when no class has a handler method
     */
    public static List<String> problems(Collection<Class<?>> classes, Predicate<Method> handler,
            Predicate<String> service, Options options) {
        if (classes.stream().flatMap(type -> Arrays.stream(type.getDeclaredMethods())).noneMatch(handler)) {
            throw new IllegalArgumentException("no handler method to check in " + classes);
        }
        List<String> problems = new ArrayList<>();
        for (Class<?> type : classes) {
            Walk walk = new Walk(type, service, options);
            for (Method method : type.getDeclaredMethods()) {
                if (handler.test(method)) {
                    problems.addAll(walk.problemsOf(type.getSimpleName() + "." + method.getName(), method));
                }
            }
        }
        return problems;
    }

    /**
     * The handler methods of the classes, as {@code Class.method}, sorted.
     *
     * @param classes the classes
     * @param handler tells whether a method of such a class is a handler
     * @return their names
     */
    public static List<String> handlers(Collection<Class<?>> classes, Predicate<Method> handler) {
        return classes.stream().flatMap(type -> Arrays.stream(type.getDeclaredMethods()).filter(handler)
                .map(method -> type.getSimpleName() + "." + method.getName())).sorted().toList();
    }

    /** One walk over the class files from the handlers of one class. */
    private static final class Walk {

        private final Class<?> type;
        private final String typeName;
        private final Predicate<String> service;
        private final Options options;
        /** The supertypes of the handler class whose methods it may run as its own. */
        private final Set<String> inherited = new HashSet<>();
        private final Map<String, @Nullable ClassModel> models = new HashMap<>();
        private List<String> calls = List.of();
        private List<String> branches = List.of();
        private List<String> reaches = List.of();
        private Set<String> followed = Set.of();

        Walk(Class<?> type, Predicate<String> service, Options options) {
            this.type = type;
            this.typeName = type.getName();
            this.service = service;
            this.options = options;
            addSupertypes(type);
        }

        private void addSupertypes(Class<?> of) {
            Stream.concat(Stream.ofNullable(of.getSuperclass()), Arrays.stream(of.getInterfaces()))
                    .filter(parent -> !isOfALibrary(parent.getName())).forEach(parent -> {
                        inherited.add(parent.getName());
                        addSupertypes(parent);
                    });
        }

        List<String> problemsOf(String label, Method handler) {
            calls = new ArrayList<>();
            branches = new ArrayList<>();
            reaches = new ArrayList<>();
            followed = new HashSet<>();
            visit(typeName, handler.getName(), descriptorOf(handler), new HashSet<>());
            List<String> problems = new ArrayList<>();
            String place = place(handler);
            if (calls.size() != 1) {
                problems.add(label + " calls " + calls.size() + " application-service methods, not exactly one " + calls + place);
            }
            if (!branches.isEmpty()) {
                problems.add(label + " branches (" + String.join(", ", branches) + ")" + place);
            }
            for (String reach : reaches) {
                problems.add(label + " reaches an application service through a class of its module: " + reach + place);
            }
            return problems;
        }

        /** The file and the first line of the handler method, as far as its class file tells them. */
        private String place(Method handler) {
            ClassModel model = model(typeName);
            MethodModel method = find(model, handler.getName(), descriptorOf(handler));
            if (model == null || method == null) {
                return "";
            }
            String file = model.findAttribute(Attributes.sourceFile()).map(source -> source.sourceFile().stringValue())
                    .orElse(type.getSimpleName());
            return method.code().stream().flatMap(code -> code.elementList().stream())
                    .filter(LineNumber.class::isInstance).map(LineNumber.class::cast).findFirst()
                    .map(line -> " (" + file + ":" + line.line() + ")").orElse("");
        }

        private static String descriptorOf(Method method) {
            return MethodType.methodType(method.getReturnType(), method.getParameterTypes()).toMethodDescriptorString();
        }

        /** Walks one method; {@code path} holds the methods of the handler class that are being walked (a cycle ends). */
        private void visit(String owner, String name, String descriptor, Set<String> path) {
            String declaring = declaring(owner, name, descriptor);
            if (declaring == null) {
                return;
            }
            boolean own = Objects.equals(typeName, declaring) || inherited.contains(declaring);
            String key = declaring + "." + name + descriptor;
            if (own ? !path.add(key) : !followed.add(key)) {
                return;
            }
            MethodModel method = find(model(declaring), name, descriptor);
            if (method != null) {
                method.code().ifPresent(code -> {
                    int line = 0;
                    for (CodeElement element : code.elementList()) {
                        if (element instanceof LineNumber number) {
                            line = number.line();
                        }
                        element(element, declaring, name, line, own, path);
                    }
                });
            }
            if (own) {
                path.remove(key);
            }
        }

        /**
         * The class that holds the method that a lookup from {@code owner} finds: itself, a superclass or, for a default method,
         * an interface; null when none of the code of the build does.
         */
        private @Nullable String declaring(String owner, String name, String descriptor) {
            ClassModel model = isOfALibrary(owner) ? null : model(owner);
            if (model == null) {
                return null;
            }
            if (find(model, name, descriptor) != null) {
                return owner;
            }
            return Stream.concat(model.superclass().stream(), model.interfaces().stream())
                    .map(parent -> declaring(parent.asInternalName().replace('/', '.'), name, descriptor))
                    .filter(Objects::nonNull).findFirst().orElse(null);
        }

        private void element(CodeElement element, String owner, String method, int line, boolean own, Set<String> path) {
            if (element instanceof InvokeInstruction call) {
                target(call.owner().asInternalName().replace('/', '.'), call.name().stringValue(),
                        call.type().stringValue(), call.opcode() == Opcode.INVOKEVIRTUAL
                                || call.opcode() == Opcode.INVOKEINTERFACE, owner, method, line, own, path);
            } else if (element instanceof InvokeDynamicInstruction dynamic) {
                for (LoadableConstantEntry argument : dynamic.invokedynamic().bootstrap().arguments()) {
                    if (argument instanceof MethodHandleEntry handle) {
                        target(handle.reference().owner().asInternalName().replace('/', '.'),
                                handle.reference().name().stringValue(), handle.reference().type().stringValue(),
                                handle.kind() == MethodHandleInfo.REF_invokeVirtual
                                        || handle.kind() == MethodHandleInfo.REF_invokeInterface,
                                owner, method, line, own, path);
                    }
                }
            } else if (own && element instanceof BranchInstruction branch) {
                branches.add(branch.opcode().name() + " at line " + line);
            } else if (own && (element instanceof TableSwitchInstruction || element instanceof LookupSwitchInstruction)) {
                branches.add("switch at line " + line);
            }
        }

        private void target(String targetOwner, String targetName, String descriptor, boolean dispatched, String owner,
                String method, int line, boolean own, Set<String> path) {
            boolean constructor = Objects.equals("<init>", targetName);
            if (!constructor && service.test(targetOwner)) {
                String call = simple(targetOwner) + "." + targetName;
                if (own) {
                    calls.add(call);
                } else {
                    reaches.add(simple(owner) + "." + method + " calls " + call + " at line " + line);
                }
            } else if (Objects.equals(typeName, targetOwner) || !constructor && inherited.contains(targetOwner)) {
                if (options.followHelpers() || targetName.startsWith("lambda$")) {
                    visit(dispatched ? dispatchedFrom(targetOwner, targetName, descriptor) : targetOwner, targetName,
                            descriptor, path);
                }
            } else if (options.collaborator().test(targetOwner)) {
                visit(targetOwner, targetName, descriptor, path);
            }
        }

        /**
         * Where the lookup of a virtual call on the handler begins: at the handler class, for it may override what a superclass
         * calls; a private method is the one that is named.
         */
        private String dispatchedFrom(String targetOwner, String name, String descriptor) {
            String named = declaring(targetOwner, name, descriptor);
            MethodModel method = named == null ? null : find(model(named), name, descriptor);
            return method != null && method.flags().has(AccessFlag.PRIVATE) ? targetOwner : typeName;
        }

        private static boolean isOfALibrary(String binaryName) {
            return LIBRARIES.stream().anyMatch(binaryName::startsWith);
        }

        private @Nullable ClassModel model(String binaryName) {
            return models.computeIfAbsent(binaryName, name -> {
                byte[] bytes = bytesOf(name);
                return bytes == null ? null : ClassFile.of().parse(bytes);
            });
        }

        private static @Nullable MethodModel find(@Nullable ClassModel model, String name, String descriptor) {
            if (model == null) {
                return null;
            }
            for (MethodModel candidate : model.methods()) {
                if (Objects.equals(name, candidate.methodName().stringValue())
                        && Objects.equals(descriptor, candidate.methodType().stringValue())) {
                    return candidate;
                }
            }
            return null;
        }

        private byte @Nullable [] bytesOf(String binaryName) {
            String resource = binaryName.replace('.', '/') + ".class";
            ClassLoader loader = type.getClassLoader();
            try (InputStream in = loader == null ? ClassLoader.getSystemResourceAsStream(resource)
                    : loader.getResourceAsStream(resource)) {
                return in == null ? null : in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static String simple(String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('.') + 1);
    }
}
