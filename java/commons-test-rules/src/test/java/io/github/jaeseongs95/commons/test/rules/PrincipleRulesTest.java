// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import io.github.jaeseongs95.commons.test.rules.principlefixture.Clean;
import io.github.jaeseongs95.commons.test.rules.principlefixture.CleanSpring;
import io.github.jaeseongs95.commons.test.rules.principlefixture.Planted;
import io.github.jaeseongs95.commons.test.rules.principlefixture.PlantedSpring;
import io.github.jaeseongs95.commons.test.rules.writefixture.Writes;
import io.github.jaeseongs95.commons.test.rules.PrincipleRules.Finding;

/**
 * Each rule finds exactly what is planted for it, in
 * {@link Planted} (bytecode rules) and in temporary sources (source rules), and nothing of the clean counterparts;
 * and the allow list works as it is meant to (a reason, and an entry that is used).
 */
@VeridgerKind("UNIT")
class PrincipleRulesTest {

    /** The package of the own classes of the samples. */
    private static final String OWN = "io.github.jaeseongs95.commons.test.rules";

    /** Every class of the fixture, the planted ones and the clean ones. */
    private static final JavaClasses FIXTURE = ArchitectureRules.classesWithTests(OWN + ".principlefixture");
    private static final JavaClasses CLEAN = ArchitectureRules.classesOf(Clean.Answer.class, Clean.Mapped.class,
            Clean.Registrations.class, Clean.ReadsOnly.class);

    /** No class of the samples is a shared tool. */
    private static final Predicate<JavaClass> NOT_SHARED = _ -> false;

    @TempDir
    Path sources;

    private static List<String> keys(List<Finding> findings) {
        return findings.stream().map(Finding::key).toList();
    }

    /**
     * The rule finds every planted sample when it is given that sample alone, so one violation never stands in for another; of the
     * whole fixture it finds these samples and nothing else, and of the clean classes nothing.
     *
     * @param planted the samples of the rule and the key each is found by
     */
    private static void assertFindsOnly(Function<JavaClasses, List<Finding>> rule, Map<Class<?>, String> planted) {
        planted.forEach((sample, key) -> assertThat(keys(rule.apply(ArchitectureRules.classesOf(sample))))
                .as(sample.getSimpleName()).containsOnly(key));
        assertThat(keys(rule.apply(FIXTURE))).hasSameElementsAs(planted.values());
        assertThat(rule.apply(CLEAN)).isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0102")
    @DisplayName("an Optional field and an Optional parameter are found, an Optional answer is not")
    void optionalStored() {
        assertFindsOnly(PrincipleRules::optionalStoredOrPassed, Map.of(Planted.Stored.class, "Planted$Stored.maybe",
                Planted.Passed.class, "Planted$Passed.accept"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0103")
    @DisplayName("Optional.get() is found, map and orElse are not")
    void optionalGet() {
        assertFindsOnly(PrincipleRules::optionalGet, Map.of(Planted.TakenApart.class, "Planted$TakenApart.get"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0104")
    @DisplayName("a transaction that writes a file, itself, through a method of ours or in a lambda it holds, is found, and so is one that a TransactionTemplate runs; one that only reads is not")
    void fileWriteInTransaction() {
        assertFindsOnly(classes -> PrincipleRules.fileWritesInTransactions(OwnCode.of(classes, OWN)), Map.of(
                Planted.DirectWrite.class, "Planted$DirectWrite.accept",
                Planted.IndirectWrite.class, "Planted$IndirectWrite.accept",
                Planted.WriteInALambda.class, "Planted$WriteInALambda.apply",
                Planted.WriteInATemplate.class, "Planted$WriteInATemplate.accept"));
    }

    // TODO-CASE a transaction that opens a file to write through a channel, random access or a printing constructor is found
    @Test
    void fileOpenedToWriteInTransaction() {
        String writes = "Writes$";
        for (Class<?> sample : List.of(Writes.ByByteChannel.class, Writes.ByFileChannel.class,
                Writes.ByAsynchronousChannel.class, Writes.ByRandomAccess.class, Writes.ByPrintWriter.class,
                Writes.ByPrintStream.class)) {
            assertThat(keys(PrincipleRules.fileWritesInTransactions(OwnCode.of(ArchitectureRules.classesOf(sample), OWN))))
                    .as(sample.getSimpleName()).containsOnly(writes + sample.getSimpleName() + ".accept");
        }
        assertThat(PrincipleRules.fileWritesInTransactions(OwnCode.of(
                ArchitectureRules.classesOf(Writes.IntoMemory.class), OWN))).isEmpty();
    }

    // TODO-CASE a bare main of a program, static or not, may put objects together before there is a container
    @Test
    void aMainWithoutParametersIsAnEntryPoint() {
        JavaClasses programs = ArchitectureRules.classesOf(CleanSpring.BareProgram.class,
                CleanSpring.BareStaticProgram.class, CleanSpring.SampleBean.class);

        assertThat(ArchitectureRules.beansAreMadeByTheContainerOnly(OwnCode.of(programs, OWN)).evaluate(programs)
                .getFailureReport().getDetails()).isEmpty();
    }

    // TODO-CASE a sleep of the own file is no Thread.sleep, and one that sleeps in it is still found when a loop calls it
    @Test
    void aSleepMethodOfTheFileIsNotTheThreads() throws IOException {
        source("OwnSleep.java", "class OwnSleep { void a() { while (true) { sleep(1); } } void sleep(int n) { } }");
        source("SleepsInItsOwn.java", """
                class SleepsInItsOwn { void a() throws Exception { while (true) { sleep(); } }
                  void sleep() throws Exception { Thread.sleep(1); } }""");

        assertThat(keys(PrincipleRules.handMadeWaits(sources))).containsExactly("SleepsInItsOwn.java");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0105")
    @DisplayName("the rules that refuse a hand-made transaction find a TransactionTemplate and the savepoint of TransactionAspectSupport where they are planted, and nothing in the clean class")
    void handMadeTransactions() {
        Map<ArchRule, Class<?>> refused = Map.of(
                ArchitectureRules.noTransactionTemplate(), Planted.WriteInATemplate.class,
                ArchitectureRules.noHandMadeTransactionControl(), Planted.SavepointByHand.class);
        refused.forEach((rule, sample) -> {
            assertThat(rule.evaluate(ArchitectureRules.classesOf(sample)).hasViolation())
                    .as("%s refuses %s", rule.getDescription(), sample.getSimpleName()).isTrue();
            assertThat(rule.evaluate(CLEAN).hasViolation()).as("%s refuses a clean class", rule.getDescription()).isFalse();
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0175")
    @DisplayName("a @Transactional with NESTED, REQUIRES_NEW or MANDATORY is found; the default propagation is not")
    void nonDefaultPropagation() {
        assertFindsOnly(classes -> PrincipleRules.refusedPropagations(classes,
                Set.of("NESTED", "REQUIRES_NEW", "MANDATORY")), Map.of(Planted.Nested.class, "Planted$Nested.run",
                Planted.RequiresNew.class, "Planted$RequiresNew.run", Planted.Mandatory.class, "Planted$Mandatory.run"));
    }

    // TODO-CASE two files of one name are keyed apart, so that an allow entry of one does not cover the other
    @Test
    void sourceFindingsAreKeyedByTheirPathBelowTheRoots() throws IOException {
        String compared = "class Same { boolean a(Object x, Object y) { return x.equals(y); } }";
        String waits = "class Same { void a() throws Exception { while (true) { Thread.sleep(1); } } }";
        Path one = Files.createDirectories(sources.resolve("one/src/org"));
        Path two = Files.createDirectories(sources.resolve("two/src/org"));
        Files.writeString(one.resolve("Same.java"), compared);
        Files.writeString(two.resolve("Same.java"), compared);
        Path waiting = Files.createDirectories(sources.resolve("three/src/org")).resolve("Same.java");
        Files.writeString(waiting, waits);

        assertThat(keys(PrincipleRules.variableEquals(sources.resolve("one/src"), sources.resolve("two/src"))))
                .containsExactly("one/src/org/Same.java", "two/src/org/Same.java");
        assertThat(keys(PrincipleRules.variableEquals(sources.resolve("one/src")))).containsExactly("org/Same.java");
        assertThat(keys(PrincipleRules.handMadeWaits(sources))).containsExactly("three/src/org/Same.java");
        assertThat(keys(PrincipleRules.handMadeWaits(waiting))).containsExactly("Same.java");
        assertThat(PrincipleRules.problems("variable-equals",
                PrincipleRules.variableEquals(sources.resolve("one/src"), sources.resolve("two/src")),
                Map.of("one/src/org/Same.java", "a reason"))).singleElement().asString().contains("two/src/org/Same.java");
    }

    private void source(String name, String text) throws IOException {
        Files.writeString(sources.resolve(name), text);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0176")
    @DisplayName("equals of two variables is found (also through calls); a literal, a constant, a type name, equalsIgnoreCase, a comment and a string are not")
    void variableEquals() throws IOException {
        source("Planted.java", "class Planted { boolean a(Object x, Object y) { return x.equals(y); } }");
        source("PlantedCalls.java", "class PlantedCalls { boolean a(Entry e, Entry f) { return e.principal().equals(f.principal()); } }");
        source("Clean.java", """
                class Clean { static final String OWNER = "o"; boolean a(String x, String y) {
                  // x.equals(y)
                  String text = "x.equals(y)";
                  return Objects.equals(x, y) || "lit".equals(x) || OWNER.equals(x) || Kind.OWNER.equals(x) || java.util.Arrays.equals(x, y)
                      || Boolean.TRUE.equals(x) || Clean.class.equals(x) || x.equalsIgnoreCase(y) || x == y; } }""");

        assertThat(keys(PrincipleRules.variableEquals(sources))).containsExactlyInAnyOrder("Planted.java",
                "PlantedCalls.java");
    }

    // TODO-CASE a refused text is found in each source that holds it and keyed by the path of the file below the roots
    @Test
    void refusedTextIsKeyedByPath() throws IOException {
        Path one = Files.createDirectories(sources.resolve("one/org"));
        Path two = Files.createDirectories(sources.resolve("two/org"));
        Files.writeString(one.resolve("Same.java"), "@Profile(\"!embedded\") class Same { }\n");
        Files.writeString(two.resolve("Same.java"), "class Same {\n    String a = \"embedded\";\n    String b = \"embedded\";\n}\n");
        Files.writeString(two.resolve("Clean.java"), "// the embedded database of the seed\nclass Clean { }\n");

        List<Finding> found = PrincipleRules.textInSources(Pattern.compile("\"!?embedded\""), "a bypass",
                sources.resolve("one"), sources.resolve("two"));

        assertThat(keys(found)).containsExactly("one/org/Same.java", "two/org/Same.java");
        assertThat(found.get(1).message()).endsWith("Same.java:2: \"embedded\": a bypass");
        assertThatThrownBy(() -> PrincipleRules.textInSources(Pattern.compile(""), "why", sources))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final JavaClasses CLEAN_SPRING = ArchitectureRules.classesOf(CleanSpring.SampleBean.class,
            CleanSpring.Accumulator.class, CleanSpring.Injected.class, CleanSpring.Assembly.class, CleanSpring.Early.class,
            CleanSpring.Program.class, CleanSpring.Transactions.class);

    /** What a test may do, which the code of the product may not. */
    private static final JavaClasses CLEAN_TESTS = ArchitectureRules.classesOf(CleanSpring.Port.class, CleanSpring.Whole.class,
            CleanSpring.TestsOneBean.class, CleanSpring.HandsAClientOn.class);

    /**
     * The rule refuses every planted sample, given with the bean that the samples depend on, and nothing of the clean classes.
     */
    private static void assertRefuses(Function<JavaClasses, ArchRule> rule, Class<?>... planted) {
        for (Class<?> sample : planted) {
            JavaClasses classes = ArchitectureRules.classesOf(sample, PlantedSpring.SampleBean.class);
            assertThat(rule.apply(classes).evaluate(classes).hasViolation()).as("refuses %s", sample.getSimpleName()).isTrue();
        }
        assertThat(rule.apply(CLEAN_SPRING).evaluate(CLEAN_SPRING).getFailureReport().getDetails()).isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0177")
    @DisplayName("a bean made by hand is found, also in a static method; a configuration, a condition, a main class and a factory method of the bean may make one")
    void beansAreMadeByTheContainer() {
        assertRefuses(classes -> ArchitectureRules.beansAreMadeByTheContainerOnly(OwnCode.of(classes, OWN)), PlantedSpring.MakesABean.class,
                PlantedSpring.StaticAssembly.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0178")
    @DisplayName("a test that puts beans together by hand is found; the one bean under test with a fake is not")
    void testsAssembleNoBeans() {
        JavaClasses planted = ArchitectureRules.classesOf(PlantedSpring.AssemblesBeans.class, PlantedSpring.Whole.class,
                PlantedSpring.SampleBean.class);

        assertThat(ArchitectureRules.testsAssembleNoBeans(OwnCode.of(planted, OWN)).evaluate(planted).getFailureReport().getDetails())
                .hasSize(1).allMatch(violation -> violation.contains("a part of Whole"));
        for (Class<?> fetching : List.of(PlantedSpring.AssemblesFetchedParts.class, PlantedSpring.AssemblesHelpedParts.class)) {
            JavaClasses fetched = ArchitectureRules.classesOf(fetching, PlantedSpring.PartsHelper.class,
                    PlantedSpring.Whole.class, PlantedSpring.SampleBean.class);
            assertThat(ArchitectureRules.testsAssembleNoBeans(OwnCode.of(fetched, OWN)).evaluate(fetched).getFailureReport().getDetails())
                    .hasSize(1).allMatch(violation -> violation.contains("fetched from a container"));
        }
        JavaClasses asked = ArchitectureRules.classesOf(PlantedSpring.AssemblesAskedForParts.class,
                PlantedSpring.PartsScene.class, PlantedSpring.PartsContainer.class, PlantedSpring.Whole.class,
                PlantedSpring.SampleBean.class);
        assertThat(ArchitectureRules.testsAssembleNoBeans(OwnCode.of(asked, OWN)).evaluate(asked).getFailureReport().getDetails())
                .hasSize(1).allMatch(violation -> violation.contains("fetched from a container"));
        assertThat(ArchitectureRules.testsAssembleNoBeans(OwnCode.of(CLEAN_TESTS, OWN)).evaluate(CLEAN_TESTS).hasViolation()).isFalse();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0179")
    @DisplayName("a test that calls a client, a connection or a commit of its own is found; one that hands a client on is not")
    void testsUseTheSharedTools() {
        String samples = OWN + ".principlefixture..";
        JavaClasses planted = ArchitectureRules.classesOf(PlantedSpring.BoundToHttp.class, PlantedSpring.BoundToJdbc.class,
                PlantedSpring.CommitsAConnection.class);

        assertThat(ArchitectureRules.testsUseNoClientOfTheirOwn(NOT_SHARED, samples).evaluate(planted).getFailureReport().getDetails())
                .anyMatch(violation -> violation.contains("BoundToHttp"))
                .anyMatch(violation -> violation.contains("BoundToJdbc"));
        assertThat(ArchitectureRules.testsUseNoClientOfTheirOwn(NOT_SHARED, samples).evaluate(CLEAN_TESTS).hasViolation()).isFalse();
        assertThat(ArchitectureRules.testsCommitThroughTheSharedTools(NOT_SHARED).evaluate(planted).hasViolation()).isTrue();
        assertThat(ArchitectureRules.testsCommitThroughTheSharedTools(NOT_SHARED).evaluate(CLEAN_TESTS).hasViolation()).isFalse();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0180")
    @DisplayName("a bean that makes a collaborator which takes a bean is found; a value that takes none is not")
    void beansDoNotMakeCollaborators() {
        JavaClasses planted = ArchitectureRules.classesOf(PlantedSpring.MakesACollaborator.class,
                PlantedSpring.Collaborator.class, PlantedSpring.SampleBean.class);

        assertThat(ArchitectureRules.beansDoNotMakeTheirCollaborators(OwnCode.of(planted, OWN)).evaluate(planted).hasViolation()).isTrue();
        assertThat(ArchitectureRules.beansDoNotMakeTheirCollaborators(OwnCode.of(CLEAN_SPRING, OWN)).evaluate(CLEAN_SPRING).hasViolation())
                .isFalse();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0181")
    @DisplayName("a bean that fetches from the container or asks for it is found; an ObjectProvider is not")
    void beansDoNotLookUp() {
        assertRefuses(ArchitectureRules::beansDoNotLookUpBeans, PlantedSpring.Locator.class,
                PlantedSpring.AsksForTheContainer.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0182")
    @DisplayName("a call inside a class that skips the transaction of the called method is found; one that keeps it is not")
    void selfCallsDoNotSkipTransactions() {
        assertRefuses(_ -> ArchitectureRules.transactionsAreNotBypassedBySelfCalls(), PlantedSpring.SelfCall.class,
                PlantedSpring.WriteInAReading.class, PlantedSpring.PrivateTransaction.class, PlantedSpring.SelfCallThroughAHelper.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0183")
    @DisplayName("a commit on a connection and a transaction asked of the manager are found")
    void noCommitByHand() {
        assertRefuses(_ -> ArchitectureRules.noHandMadeCommit(), PlantedSpring.CommitsAConnection.class,
                PlantedSpring.AsksTheManager.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0184")
    @DisplayName("a service bound to an HTTP client or to JDBC is found; a configuration is not")
    void servicesAreNotBound() {
        assertRefuses(_ -> ArchitectureRules.servicesAreNotBoundToHttpOrJdbc("..http..", OWN + ".principlefixture.."),
                PlantedSpring.BoundToHttp.class, PlantedSpring.BoundToJdbc.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0185")
    @DisplayName("a bean that starts a thread or makes an executor is found; a configuration may make one")
    void beansStartNoThreads() {
        assertRefuses(ArchitectureRules::beansStartNoThreads, PlantedSpring.OwnExecutor.class, PlantedSpring.OwnPool.class,
                PlantedSpring.OwnThread.class, PlantedSpring.NewThread.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0186")
    @DisplayName("a sleep that repeats or is handed on is found; one delay in straight code is not")
    void handMadeWaits() throws IOException {
        source("PlantedLoop.java", "class PlantedLoop { void a() throws Exception { while (true) { Thread.sleep(1); } } }");
        source("PlantedCalled.java", """
                class PlantedCalled { void a() throws Exception { for (int i = 0; i < 3; i++) { b(); } }
                  void b() throws Exception { java.util.concurrent.TimeUnit.SECONDS.sleep(1); } }""");
        source("PlantedReference.java", "class PlantedReference { Sleeper s = Thread::sleep; }");
        source("PlantedLambda.java", "class PlantedLambda { Sleeper s = d -> Thread.sleep(d); }");
        source("PlantedImported.java", """
                import static java.util.concurrent.TimeUnit.SECONDS;
                class PlantedImported { void a() throws Exception { while (true) { SECONDS.sleep(1); } } }""");
        source("PlantedWildcard.java", """
                import static java.util.concurrent.TimeUnit.*;
                class PlantedWildcard { void a() throws Exception { while (true) { MILLISECONDS.sleep(1); } } }""");
        source("Clean.java", """
                class Clean { void delay(java.time.Duration d) throws Exception { if (!d.isZero()) { Thread.sleep(d); } }
                  void other() { for (;;) { poller.sleep(1); } } }""");

        assertThat(keys(PrincipleRules.handMadeWaits(sources))).containsExactlyInAnyOrder("PlantedLoop.java",
                "PlantedCalled.java", "PlantedReference.java", "PlantedLambda.java", "PlantedImported.java",
                "PlantedWildcard.java");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0187")
    @DisplayName("the allow list: a finding with an entry is allowed, an entry without a reason and an entry that nothing uses are problems")
    void allowList() {
        List<Finding> findings = List.of(new Finding("A.a", "found a"), new Finding("B.b", "found b"));

        assertThat(PrincipleRules.problems("optional-stored", findings, Map.of("A.a", "a reason", "B.b", "another reason")))
                .isEmpty();
        assertThat(PrincipleRules.problems("optional-stored", findings, Map.of("A.a", "a reason")))
                .singleElement().asString().contains("B.b").contains("found b");
        assertThat(PrincipleRules.problems("optional-stored", findings, Map.of("A.a", " ", "B.b", "another reason")))
                .singleElement().asString().contains("A.a").contains("no reason");
        assertThat(PrincipleRules.problems("optional-stored", findings,
                Map.of("A.a", "a reason", "B.b", "another reason", "C.c", "a reason")))
                .singleElement().asString().contains("C.c").contains("remove the entry");
    }

    // TODO-CASE a rule of a build is named by its id and answers the findings that its allow list does not excuse
    @Test
    void aRuleOfABuildAnswersItsProblems() {
        Supplier<List<Finding>> findings = () -> List.of(new Finding("A.a", "found a"));
        PrincipleRules.Rule refused = new PrincipleRules.Rule("optional-stored", findings, Map.of());

        assertThat(refused).hasToString("optional-stored");
        assertThat(refused.problems()).singleElement().asString().contains("A.a").contains("found a");
        assertThat(new PrincipleRules.Rule("optional-stored", findings, Map.of("A.a", "a reason")).problems()).isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0188")
    void findingsNameTheFileAndLine() throws IOException {
        source("Planted.java", "class Planted {\n  /* two\n  lines */\n  boolean a(Object x, Object y) { return x.equals(y); } }");

        assertThat(PrincipleRules.variableEquals(sources)).singleElement().extracting(Finding::message).asString()
                .startsWith(sources.resolve("Planted.java") + ":4: x.equals(y)");
        assertThat(PrincipleRules.optionalGet(ArchitectureRules.classesOf(Planted.TakenApart.class))).singleElement()
                .extracting(Finding::message).asString().contains("Planted.java:");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0189")
    void aRuleWithoutAClassOrFileToReadFails() {
        JavaClasses none = ArchitectureRules.classesOf(Clean.Answer.class)
                .that(DescribedPredicate.describe("are none", (JavaClass _) -> false));

        assertThatThrownBy(() -> PrincipleRules.optionalStoredOrPassed(none)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrincipleRules.optionalGet(none)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrincipleRules.fileWritesInTransactions(OwnCode.of(none, OWN)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrincipleRules.refusedPropagations(none, Set.of("NESTED")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrincipleRules.variableEquals(sources)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PrincipleRules.handMadeWaits(sources)).isInstanceOf(IllegalArgumentException.class);
    }
}
