// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.jspecify.annotations.Nullable;
import org.sonar.api.utils.WildcardPattern;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * What the root build must keep true so that the included build build-logic is analyzed and measured: a build-logic source that is missing from the Sonar properties, excluded or skipped by
 * Sonar scope properties, or missing from the JaCoCo XML report that Sonar reads, is not an error of any build. It only drops out of the analysis and of the coverage figure. This class compares the
 * facts with the folders; the Gradle task {@link CheckBuildLogicCoverageTask} feeds it the properties the sonar task computes and the report jacocoBuildLogicReport wrote.
 *
 * <pre>
 * Case                                      Input                                            Problem
 * all properties name and retain build-logic sources, tests and report entries as expected   none
 * a main source is not under sonar.sources  an entry list without build-logic/src/main       one line per main source file
 * a test source is not under sonar.tests    an entry list without build-logic/src/test       one line per test source file
 * the report is not in xmlReportPaths       a list without the report file                   one line
 * a property is missing or empty            no key                                           one line naming the key
 * sonar.skip or sonar.scanner.skip is true  root or covering module skip enabled             one line naming the key
 * exclusions or coverage.exclusions match   pattern matches a build-logic main/test file     one line per matched file naming key and pattern
 * inclusions or test.inclusions exclude     non-empty inclusions miss a build-logic file     one line per unmatched file naming the key
 * the report lacks a main source            XML without one sourcefile                       one line naming that file
 * the report is missing or not XML          no file, or text                                 one line
 * </pre>
 */
public final class BuildLogicCoverageCheck {
    /** The property of the sources the scanner analyzes. */
    public static final String SOURCES = "sonar.sources";
    /** The property of the test sources the scanner analyzes. */
    public static final String TESTS = "sonar.tests";
    /** The property of the JaCoCo XML reports the scanner reads coverage from. */
    public static final String XML_REPORT_PATHS = "sonar.coverage.jacoco.xmlReportPaths";
    /** The property naming the base directory that relative Sonar scope patterns resolve against. */
    public static final String PROJECT_BASE_DIR = "sonar.projectBaseDir";
    /** The Gradle Sonar plugin property that skips analysis. */
    public static final String SKIP = "sonar.skip";
    /** The Sonar scanner property that skips analysis. */
    public static final String SCANNER_SKIP = "sonar.scanner.skip";
    /** The property that excludes main sources from analysis. */
    public static final String EXCLUSIONS = "sonar.exclusions";
    /** The global exclusion property for main sources. */
    public static final String GLOBAL_EXCLUSIONS = "sonar.global.exclusions";
    /** The property that restricts analyzed main sources to matching files. */
    public static final String INCLUSIONS = "sonar.inclusions";
    /** The property that excludes test sources from analysis. */
    public static final String TEST_EXCLUSIONS = "sonar.test.exclusions";
    /** The global exclusion property for test sources. */
    public static final String GLOBAL_TEST_EXCLUSIONS = "sonar.global.test.exclusions";
    /** The property that restricts analyzed test sources to matching files. */
    public static final String TEST_INCLUSIONS = "sonar.test.inclusions";
    /** The property that excludes main sources from coverage measurement. */
    public static final String COVERAGE_EXCLUSIONS = "sonar.coverage.exclusions";

    private static final String PROJECT_KEY = "sonar.projectKey";
    private static final List<String> MAIN_EXCLUSION_KEYS = List.of(EXCLUSIONS, GLOBAL_EXCLUSIONS, COVERAGE_EXCLUSIONS);
    private static final List<String> TEST_EXCLUSION_KEYS = List.of(TEST_EXCLUSIONS, GLOBAL_TEST_EXCLUSIONS);
    private static final List<String> SKIP_KEYS = List.of(SKIP, SCANNER_SKIP);
    private static final List<String> SCOPE_SUFFIXES = List.of(
            SKIP, SCANNER_SKIP, EXCLUSIONS, GLOBAL_EXCLUSIONS, COVERAGE_EXCLUSIONS,
            INCLUSIONS, TEST_EXCLUSIONS, GLOBAL_TEST_EXCLUSIONS, TEST_INCLUSIONS);

    private BuildLogicCoverageCheck() {
    }

    /**
     * Checks the Sonar properties of the root project, inferring the project base directory from the given paths when {@code sonar.projectBaseDir} is not set.
     *
     * @param properties the properties computed for the Sonar task, by key
     * @param mainSources the folder build-logic/src/main/java
     * @param testSources the folder build-logic/src/test/java
     * @param report the XML file that jacocoBuildLogicReport writes
     * @return one line per problem, empty when every build-logic source and the report are analyzed and measured
     */
    public static List<String> sonarProblems(Map<String, String> properties, Path mainSources, Path testSources, Path report) {
        return sonarProblems(properties, inferBaseDir(mainSources, testSources, report), mainSources, testSources, report);
    }

    /**
     * Checks the Sonar properties of the root project and any module-scoped keys that cover build-logic.
     *
     * @param properties the properties computed for the Sonar task, by key
     * @param projectBaseDir the root project directory fallback when {@code sonar.projectBaseDir} is not set
     * @param mainSources the folder build-logic/src/main/java
     * @param testSources the folder build-logic/src/test/java
     * @param report the XML file that jacocoBuildLogicReport writes
     * @return one line per problem, empty when every build-logic source and the report are analyzed and measured
     */
    public static List<String> sonarProblems(Map<String, String> properties, @Nullable Path projectBaseDir, Path mainSources, Path testSources, Path report) {
        List<String> problems = new ArrayList<>();
        List<Path> mainFiles = javaFiles(mainSources);
        List<Path> testFiles = javaFiles(testSources);

        for (String skipKey : SKIP_KEYS) {
            if (isTrue(properties.get(skipKey))) {
                problems.add(skipKey + " is true, so Sonar skips analysis of build-logic");
            }
        }

        List<Path> sources = entries(properties, SOURCES, problems);
        List<Path> tests = entries(properties, TESTS, problems);
        List<Path> reports = entries(properties, XML_REPORT_PATHS, problems);
        for (Path file : mainFiles) {
            if (sources.stream().noneMatch(entry -> covers(entry, file))) {
                problems.add(SOURCES + " does not name " + file + ", so Sonar does not analyze this build-logic source");
            }
        }
        for (Path file : testFiles) {
            if (tests.stream().noneMatch(entry -> covers(entry, file))) {
                problems.add(TESTS + " does not name " + file + ", so Sonar does not index this build-logic test as a test file");
            }
        }
        Path expectedReport = normalize(report);
        if (!reports.isEmpty() && reports.stream().noneMatch(entry -> entry.equals(expectedReport))) {
            problems.add(XML_REPORT_PATHS + " does not name " + expectedReport + ", so Sonar does not read the build-logic coverage");
        }

        Path rootBaseDir = resolveRootBaseDir(properties, projectBaseDir, mainFiles, testFiles, problems);
        checkScopeKeys(properties, "", rootBaseDir, rootBaseDir, mainFiles, testFiles, problems);
        checkModuleScopedKeys(properties, rootBaseDir, mainFiles, testFiles, problems);
        return problems;
    }

    private static @Nullable Path resolveRootBaseDir(Map<String, String> properties, @Nullable Path fallbackBaseDir, List<Path> mainFiles, List<Path> testFiles, List<String> problems) {
        String configured = properties.get(PROJECT_BASE_DIR);
        if (configured != null && !configured.isBlank()) {
            Path baseDir = normalize(Path.of(configured.strip()));
            for (Path file : mainFiles) {
                if (!covers(baseDir, file)) {
                    problems.add(PROJECT_BASE_DIR + " (" + baseDir + ") does not contain " + file + ", so Sonar cannot index this build-logic source");
                }
            }
            for (Path file : testFiles) {
                if (!covers(baseDir, file)) {
                    problems.add(PROJECT_BASE_DIR + " (" + baseDir + ") does not contain " + file + ", so Sonar cannot index this build-logic test");
                }
            }
            return baseDir;
        }
        return fallbackBaseDir == null ? null : normalize(fallbackBaseDir);
    }

    private static void checkModuleScopedKeys(Map<String, String> properties, @Nullable Path rootBaseDir, List<Path> mainFiles, List<Path> testFiles, List<String> problems) {
        Set<String> modulePrefixes = new TreeSet<>();
        for (String key : properties.keySet()) {
            for (String suffix : SCOPE_SUFFIXES) {
                String dotSuffix = "." + suffix;
                if (key.endsWith(dotSuffix) && key.length() > dotSuffix.length()) {
                    modulePrefixes.add(key.substring(0, key.length() - dotSuffix.length()));
                    break;
                }
            }
        }
        String rootProjectKey = properties.get(PROJECT_KEY);
        for (String modulePrefix : modulePrefixes) {
            String keyPrefix = modulePrefix + ".";
            List<Path> moduleSources = optionalEntries(properties.get(keyPrefix + SOURCES));
            List<Path> moduleTests = optionalEntries(properties.get(keyPrefix + TESTS));
            String explicitBaseValue = properties.get(keyPrefix + PROJECT_BASE_DIR);
            Path moduleBase;
            List<Path> affectedMain;
            List<Path> affectedTest;
            if (explicitBaseValue != null && !explicitBaseValue.isBlank()) {
                moduleBase = normalize(Path.of(explicitBaseValue.strip()));
                affectedMain = coveredFiles(mainFiles, moduleBase, moduleSources);
                affectedTest = coveredFiles(testFiles, moduleBase, moduleTests);
            } else {
                String clean = stripLeadingColons(modulePrefix);
                if (clean.isEmpty() || (rootProjectKey != null && modulePrefix.equals(rootProjectKey.strip()))) {
                    moduleBase = rootBaseDir;
                    affectedMain = mainFiles;
                    affectedTest = testFiles;
                } else {
                    Path candidateBase = rootBaseDir == null ? null : normalize(rootBaseDir.resolve(clean));
                    moduleBase = candidateBase;
                    affectedMain = coveredFiles(mainFiles, candidateBase, moduleSources);
                    affectedTest = coveredFiles(testFiles, candidateBase, moduleTests);
                }
            }
            if (!affectedMain.isEmpty() || !affectedTest.isEmpty()) {
                for (String skipKey : SKIP_KEYS) {
                    String scopedSkipKey = keyPrefix + skipKey;
                    if (isTrue(properties.get(scopedSkipKey))) {
                        problems.add(scopedSkipKey + " is true, so Sonar skips analysis of build-logic");
                    }
                }
                checkScopeKeys(properties, keyPrefix, moduleBase, rootBaseDir, affectedMain, affectedTest, problems);
            }
        }
    }

    private static void checkScopeKeys(
            Map<String, String> properties,
            String keyPrefix,
            @Nullable Path primaryBaseDir,
            @Nullable Path fallbackBaseDir,
            List<Path> mainFiles,
            List<Path> testFiles,
            List<String> problems) {
        for (String exclusionKey : MAIN_EXCLUSION_KEYS) {
            checkExclusions(properties, keyPrefix + exclusionKey, primaryBaseDir, fallbackBaseDir, mainFiles, "source", problems);
        }
        checkInclusions(properties, keyPrefix + INCLUSIONS, primaryBaseDir, fallbackBaseDir, mainFiles, "source", problems);
        for (String exclusionKey : TEST_EXCLUSION_KEYS) {
            checkExclusions(properties, keyPrefix + exclusionKey, primaryBaseDir, fallbackBaseDir, testFiles, "test", problems);
        }
        checkInclusions(properties, keyPrefix + TEST_INCLUSIONS, primaryBaseDir, fallbackBaseDir, testFiles, "test", problems);
    }

    private static void checkExclusions(
            Map<String, String> properties,
            String propertyKey,
            @Nullable Path primaryBaseDir,
            @Nullable Path fallbackBaseDir,
            List<Path> files,
            String kind,
            List<String> problems) {
        Map<String, Set<Path>> excluded = new LinkedHashMap<>();
        for (String pattern : patternsOf(properties.get(propertyKey))) {
            Set<Path> matched = new HashSet<>();
            for (Path file : files) {
                for (Path baseDir : baseDirs(file, primaryBaseDir, fallbackBaseDir)) {
                    if (matches(baseDir, file, pattern)) {
                        matched.add(file);
                    }
                }
            }
            excluded.put(pattern, matched);
        }
        for (Path file : files) {
            excluded.entrySet().stream().filter(entry -> entry.getValue().contains(file)).findFirst()
                    .ifPresent(entry -> problems.add(propertyKey + " excludes build-logic " + kind + " " + file + " via pattern \"" + entry.getKey() + "\""));
        }
    }

    private static void checkInclusions(
            Map<String, String> properties,
            String propertyKey,
            @Nullable Path primaryBaseDir,
            @Nullable Path fallbackBaseDir,
            List<Path> files,
            String kind,
            List<String> problems) {
        List<String> stated = patternsOf(properties.get(propertyKey));
        if (stated.isEmpty()) {
            return;
        }
        for (Path file : files) {
            List<Path> baseDirs = baseDirs(file, primaryBaseDir, fallbackBaseDir);
            if (baseDirs.stream().noneMatch(baseDir -> stated.stream().anyMatch(pattern -> matches(baseDir, file, pattern)))) {
                problems.add(propertyKey + " does not include build-logic " + kind + " " + file + ", so Sonar excludes it from analysis");
            }
        }
    }

    /** The folders among the two that hold the file, the primary one first: a pattern may be relative to either. */
    private static List<Path> baseDirs(Path file, @Nullable Path primaryBaseDir, @Nullable Path fallbackBaseDir) {
        Path normalized = normalize(file);
        return Stream.of(Optional.ofNullable(primaryBaseDir), Optional.ofNullable(fallbackBaseDir)).flatMap(Optional::stream).distinct().filter(normalized::startsWith).toList();
    }

    /** Whether a scope pattern names the file: Sonar's own comparison of a pattern with the path from the project's folder. The prefix {@code file:} is taken off before it, as by the scanner. */
    private static boolean matches(Path baseDir, Path file, String pattern) {
        String wildcard = pattern.startsWith("file:") ? pattern.substring("file:".length()) : pattern;
        return WildcardPattern.create(wildcard).match(toPosix(baseDir.relativize(normalize(file))));
    }

    private static List<Path> coveredFiles(List<Path> files, @Nullable Path baseDir, List<Path> explicitEntries) {
        List<Path> covered = new ArrayList<>();
        for (Path file : files) {
            if ((baseDir != null && covers(baseDir, file)) || explicitEntries.stream().anyMatch(entry -> covers(entry, file))) {
                covered.add(file);
            }
        }
        return covered;
    }

    private static List<Path> optionalEntries(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<Path> paths = new ArrayList<>();
        for (String entry : value.split(",")) {
            if (!entry.isBlank()) {
                paths.add(normalize(Path.of(entry.strip())));
            }
        }
        return paths;
    }

    private static boolean isTrue(@Nullable String value) {
        return value != null && Boolean.parseBoolean(value.strip());
    }

    private static String stripLeadingColons(String value) {
        int index = 0;
        while (index < value.length() && value.charAt(index) == ':') {
            index++;
        }
        return value.substring(index);
    }

    private static List<String> patternsOf(@Nullable String value) {
        return value == null ? List.of() : Stream.of(value.split(",")).map(String::strip).filter(pattern -> !pattern.isEmpty()).toList();
    }

    private static @Nullable Path inferBaseDir(Path mainSources, Path testSources, Path report) {
        Path ancestor = commonAncestor(normalize(mainSources), normalize(testSources));
        Path withReport = ancestor == null ? null : commonAncestor(ancestor, normalize(report));
        return withReport != null ? withReport : ancestor;
    }

    private static @Nullable Path commonAncestor(@Nullable Path first, @Nullable Path second) {
        if (first == null || second == null) {
            return null;
        }
        Path rootA = first.getRoot();
        Path rootB = second.getRoot();
        if (rootA == null || !rootA.equals(rootB)) {
            return null;
        }
        int shared = 0;
        int limit = Math.min(first.getNameCount(), second.getNameCount());
        while (shared < limit && first.getName(shared).equals(second.getName(shared))) {
            shared++;
        }
        return shared == 0 ? rootA : rootA.resolve(first.subpath(0, shared));
    }

    /** The names of a path joined by {@code /}: the same text on every operating system, whatever separator the system's paths are written with. */
    static String toPosix(Path path) {
        StringJoiner joined = new StringJoiner("/");
        for (Path name : path) {
            joined.add(name.toString());
        }
        return joined.toString();
    }

    /**
     * Checks that the JaCoCo XML report has a sourcefile for every main source of build-logic.
     *
     * @param report the XML file that jacocoBuildLogicReport wrote
     * @param mainSources the folder build-logic/src/main/java
     * @return one line per problem, empty when every main source is in the report
     */
    public static List<String> reportProblems(Path report, Path mainSources) {
        if (!Files.isRegularFile(report)) {
            return List.of("the JaCoCo report " + report + " does not exist: run jacocoBuildLogicReport after the test tasks that write the execution data");
        }
        Set<String> inReport;
        try {
            inReport = sourceFiles(report);
        } catch (IOException | SAXException | ParserConfigurationException e) {
            return List.of("the JaCoCo report " + report + " cannot be read as XML: " + e);
        }
        List<String> problems = new ArrayList<>();
        for (Path file : javaFiles(mainSources)) {
            String name = toPosix(mainSources.relativize(file));
            if (!inReport.contains(name)) {
                problems.add("the JaCoCo report " + report.getFileName() + " has no sourcefile " + name + ", so its coverage is not measured");
            }
        }
        return problems;
    }

    /** The sources of the report as package path and file name, such as {@code io/github/Foo.java}. */
    private static Set<String> sourceFiles(Path report) throws IOException, SAXException, ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        Document document;
        try (InputStream in = Files.newInputStream(report)) {
            DocumentBuilder builder = factory.newDocumentBuilder();
            // The report names report.dtd in its DOCTYPE. That file and every other external entity are read as empty, so parsing opens nothing but the report.
            builder.setEntityResolver((_, _) -> new InputSource(new StringReader("")));
            document = builder.parse(in);
        }
        Set<String> names = new TreeSet<>();
        NodeList packages = document.getElementsByTagName("package");
        for (int i = 0; i < packages.getLength(); i++) {
            Element element = (Element) packages.item(i);
            String folder = element.getAttribute("name");
            for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element source && "sourcefile".equals(source.getTagName())) {
                    names.add(folder.isEmpty() ? source.getAttribute("name") : folder + "/" + source.getAttribute("name"));
                }
            }
        }
        return names;
    }

    private static List<Path> entries(Map<String, String> properties, String key, List<String> problems) {
        String value = properties.get(key);
        if (value == null || value.isBlank()) {
            problems.add(key + " is not set in the Sonar properties of the root project");
            return List.of();
        }
        List<Path> paths = new ArrayList<>();
        for (String entry : value.split(",")) {
            if (!entry.isBlank()) {
                paths.add(normalize(Path.of(entry.strip())));
            }
        }
        return paths;
    }

    /** A property entry is a folder that holds the file, or the file itself. */
    private static boolean covers(Path entry, Path file) {
        return normalize(file).startsWith(entry);
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    private static List<Path> javaFiles(Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(folder)) {
            return walk.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".java")).sorted(Comparator.comparing(BuildLogicCoverageCheck::toPosix)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
