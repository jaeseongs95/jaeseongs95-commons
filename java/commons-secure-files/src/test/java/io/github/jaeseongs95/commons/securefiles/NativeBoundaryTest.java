// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.rules.ArchitectureRules;

/** Where JNA may be used, and that a host without ACLs never loads it. */
@VeridgerKind("CLI")
class NativeBoundaryTest {

    /** Uses every class of the module as a host without ACLs does. */
    public static final class Uses {

        static void main(String[] arguments) throws IOException {
            Path folder = Path.of(arguments[0]).toRealPath();
            FileProtection protection = FileProtection.select(folder,
                    (fileSystem, _) -> AccessPolicy.ownedBy(ProcessAccount.principal(fileSystem), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING).orElseThrow();
            PrivateFolder.ensure(folder.resolve("private"), protection);
            Path file = PrivateTemp.file(folder.resolve("private"), "child-", ".tmp");
            OwnedPath.require(file);
            PinnedDirectory.fileKey(file, Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class));
            try (PinnedDirectory pinned = PinnedDirectory.open(folder)) {
                pinned.writeAtomic("written", NewFile.ownerOnly(folder), out -> out.write(1));
            }
            PinnedDirectory.discard(folder.resolve("written"));
            try (HeldFolder held = HeldFolder.open(folder.resolve("private"))) {
                held.makePrivate();
            }
        }
    }

    private static final JavaClasses MODULE = ArchitectureRules.productionClasses("io.github.jaeseongs95.commons.securefiles");

    /** The top level classes of the module, other than those that {@code targeted} itself accepts, that depend on a class it accepts. */
    private static Set<String> dependingOn(Predicate<JavaClass> targeted) {
        return MODULE.stream().filter(type -> !targeted.test(type))
                .filter(type -> type.getDirectDependenciesFromSelf().stream()
                        .anyMatch(dependency -> targeted.test(dependency.getTargetClass().getBaseComponentType())))
                .map(NativeBoundaryTest::topLevelName).collect(Collectors.toSet());
    }

    private static String topLevelName(JavaClass type) {
        String name = type.getName().substring(type.getPackageName().length() + 1);
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }

    private static Predicate<JavaClass> ownClass(String topLevelName) {
        return type -> type.getPackageName().equals(NativeBoundaryTest.class.getPackageName()) && topLevelName(type).equals(topLevelName);
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0009")
    void jnaStaysBehindTheBoundary() {
        assertThat(dependingOn(type -> type.getPackageName().startsWith("com.sun.jna")))
                .containsExactlyInAnyOrder("WindowsAccountNames", "WindowsPinnedDirectory");
        assertThat(dependingOn(ownClass("WindowsAccountNames"))).containsExactlyInAnyOrder("WellKnownAccounts");
        assertThat(dependingOn(ownClass("WindowsPinnedDirectory"))).containsExactlyInAnyOrder("PinnedDirectory", "AclAccess");
        for (Class<?> boundary : Stream.of(WellKnownAccounts.class.getPackageName() + ".WindowsAccountNames",
                WellKnownAccounts.class.getPackageName() + ".WindowsPinnedDirectory").map(NativeBoundaryTest::load).toList()) {
            assertThat(Modifier.isFinal(boundary.getModifiers())).as(boundary.getName()).isTrue();
            assertThat(Modifier.isPublic(boundary.getModifiers())).as(boundary.getName()).isFalse();
        }
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name, false, NativeBoundaryTest.class.getClassLoader());
        } catch (ClassNotFoundException missing) {
            throw new AssertionError(name, missing);
        }
    }

    // TODO-CASE No class of the module calls native code through java.lang.foreign.
    @Test
    void theForeignFunctionInterfaceIsNotUsed() {
        // without a class of the module there would be nothing to find a dependency in
        assertThat(MODULE.stream()).isNotEmpty();
        assertThat(dependingOn(type -> type.getPackageName().startsWith("java.lang.foreign"))).isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0010")
    void aHostWithoutAclsLoadsNoJna(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(FileSystems.getDefault().supportedFileAttributeViews().contains("acl"), "a host without ACLs");

        ChildJvm.Result result = ChildJvm.running(Uses.class).jvmOptions("-verbose:class").arguments(temp.toString()).run();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.output()).contains("securefiles.SecureDirectoryStreamPinnedDirectory").doesNotContain("com.sun.jna.");
    }
}
