// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/** Rules of the Gradle wrapper: the distribution and the wrapper jar are fixed, and a job checks the wrapper before it runs it. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class GradleWrapperRules {

    private static final String VALIDATION = "uses: gradle/actions/wrapper-validation@";
    private static final Pattern JOB = Pattern.compile("^([A-Za-z_][A-Za-z0-9_-]*):[ \\t]*(?:#.*)?$");

    /**
     * What the wrapper properties do not fix: the distribution is named by the expected URL, its SHA-256 sum is the expected one
     * ({@code distributionSha256Sum}) and the URL is checked ({@code validateDistributionUrl=true}). The values are those that
     * the publisher of the distribution gives.
     *
     * @param properties         {@code gradle-wrapper.properties}
     * @param distributionUrl    the address of the distribution
     * @param distributionSha256 its sum in lower case hex
     * @return one text per property that differs
     * @throws UncheckedIOException when the file cannot be read
     */
    public static List<String> propertyProblems(Path properties, String distributionUrl, String distributionSha256) {
        Properties read = new Properties();
        try (Reader reader = Files.newBufferedReader(properties)) {
            read.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> problems = new ArrayList<>();
        expect(properties, read, "distributionUrl", distributionUrl, problems);
        expect(properties, read, "distributionSha256Sum", distributionSha256, problems);
        expect(properties, read, "validateDistributionUrl", "true", problems);
        return problems;
    }

    private static void expect(Path file, Properties read, String key, String value, List<String> problems) {
        if (!value.equals(read.getProperty(key))) {
            problems.add(file + ": " + key + " is " + read.getProperty(key) + " and not " + value);
        }
    }

    /**
     * Whether the wrapper jar is the published one.
     *
     * @param jar    {@code gradle-wrapper.jar}
     * @param sha256 the sum of the published jar in lower case hex
     * @return a text when the sum differs, else nothing
     * @throws UncheckedIOException when the file cannot be read
     */
    public static List<String> jarProblems(Path jar, String sha256) {
        try {
            String found = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
            return found.equals(sha256) ? List.of() : List.of(jar + ": SHA-256 is " + found + " and not " + sha256);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }

    /**
     * The jobs that run Gradle ({@code gradlew} or {@code setup-gradle}) without validating the wrapper first: they check the
     * repository out, then validate the wrapper, once, before the first step that sets up or runs Gradle.
     *
     * @param workflows the workflow files, at least one
     * @return one text per job, as {@code file:job: what}
     * @throws IllegalArgumentException     when no file is given or no job of them runs Gradle
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public static List<String> unvalidatedJobs(List<Path> workflows) {
        List<String> problems = new ArrayList<>();
        int running = 0;
        for (Path file : SourceFiles.required(workflows, "the list of workflows")) {
            for (Job job : jobs(WorkflowRules.lines(file))) {
                int gradlew = job.text().indexOf("gradlew");
                int setup = job.text().indexOf("setup-gradle");
                if (gradlew < 0 && setup < 0) {
                    continue;
                }
                running++;
                String problem = problemOf(job.text(), gradlew < 0 ? setup : setup < 0 ? gradlew : Math.min(gradlew, setup));
                if (problem != null) {
                    problems.add(file + ":" + job.name() + ": " + problem);
                }
            }
        }
        if (running == 0) {
            throw new IllegalArgumentException("no job runs Gradle in " + workflows);
        }
        return problems;
    }

    private static @Nullable String problemOf(String job, int firstGradle) {
        int validation = job.indexOf(VALIDATION);
        if (validation < 0) {
            return "does not validate the wrapper";
        }
        if (job.indexOf(VALIDATION, validation + 1) >= 0) {
            return "validates the wrapper more than once";
        }
        if (validation > firstGradle) {
            return "validates the wrapper after Gradle";
        }
        int checkout = job.indexOf("uses: actions/checkout@");
        return checkout < 0 || checkout > validation ? "validates the wrapper before the repository is checked out" : null;
    }

    /** A job: its name and its lines without comment lines. */
    private record Job(String name, String text) {
    }

    private static List<Job> jobs(List<String> lines) {
        List<Job> jobs = new ArrayList<>();
        boolean inside = false;
        int indent = -1;
        String name = null;
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            if (line.isBlank() || WorkflowRules.isComment(line)) {
                continue;
            }
            int depth = WorkflowRules.indent(line);
            if (depth == 0) {
                inside = line.startsWith("jobs:");
                continue;
            }
            if (!inside) {
                continue;
            }
            if (indent < 0) {
                indent = depth;
            }
            Matcher job = JOB.matcher(line.substring(depth));
            if (depth == indent && job.matches()) {
                if (name != null) {
                    jobs.add(new Job(name, text.toString()));
                }
                name = job.group(1);
                text.setLength(0);
            } else {
                text.append(line).append('\n');
            }
        }
        if (name != null) {
            jobs.add(new Job(name, text.toString()));
        }
        return jobs;
    }
}
