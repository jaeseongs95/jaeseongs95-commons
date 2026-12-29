// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;

/**
 * The heaps of the JVMs a build starts, as JVM size strings such as {@code 512m}. Gradle's own size is used unless a property of the computer or of the run says otherwise: this build states no
 * heap of its own.
 *
 * @param stated {@code -P<prefix>.test.heap}, the heap of a test JVM, present only when it is given
 * @param test the heap a test JVM has: the stated one, else Gradle's
 * @param child {@code -P<prefix>.test.childHeap}, the heap of the JVMs a test starts with java itself, else that of the test JVM
 * @param exec {@code -P<prefix>.exec.heap}, what the heap ledger counts for a JavaExec task that states none and for every Exec task, else Gradle's
 * @param childrenFloorMiB {@code -P<prefix>.heap.childrenFloorMiB}, the least the heap ledger counts for the JVMs a test JVM starts (a product whose tests start its own JVMs, with heaps the
 *         product fixes, states their sum); 0 when not given
 */
record HeapSizes(Provider<String> stated, Provider<String> test, Provider<String> child, Provider<String> exec, long childrenFloorMiB) {
    /** The heap Gradle gives a test JVM when none is stated: <a href="https://docs.gradle.org/current/dsl/org.gradle.api.tasks.testing.Test.html">Test</a>, maxHeapSize. */
    private static final String GRADLE_FORK_HEAP = "512m";

    static HeapSizes of(ProviderFactory providers) {
        ConsumerSettings settings = new ConsumerSettings(providers);
        Provider<String> stated = settings.property("test.heap");
        Provider<String> test = stated.orElse(GRADLE_FORK_HEAP);
        return new HeapSizes(stated, test, settings.property("test.childHeap").orElse(test), settings.property("exec.heap").orElse(GRADLE_FORK_HEAP),
                settings.property("heap.childrenFloorMiB").map(Long::parseLong).getOrElse(0L));
    }
}
