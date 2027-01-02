// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;

/** The protection that is chosen at its first use ({@link PathProtection#lazy}). */
@VeridgerKind("UNIT")
class LazyPathProtectionTest {

    private static final Path PATH = Path.of("some-path");

    /** A protection that notes what is asked of it. */
    private static final class Noting implements PathProtection {

        private final List<String> asked = new CopyOnWriteArrayList<>();
        private final Settlement settlement = new Settlement(List.of(), true);

        private Settlement note(String call) {
            asked.add(call);
            return settlement;
        }

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) {
            note("creation " + path + " " + directory);
            return new FileAttribute<?>[0];
        }

        @Override
        public List<Exposure> inspect(Path path, boolean directory) {
            note("inspect " + path + " " + directory);
            return List.of();
        }

        @Override
        public Settlement repair(Path path, boolean directory) {
            return note("repair " + path + " " + directory);
        }

        @Override
        public Settlement enforce(Path path, boolean directory) {
            return note("enforce " + path + " " + directory);
        }

        @Override
        public Settlement settleNew(Path justMade) {
            return note("settleNew " + justMade);
        }

        @Override
        public Settlement settleNewKeepingOwner(Path justMade) {
            return note("settleNewKeepingOwner " + justMade);
        }
    }

    // TODO-CASE A lazy protection chooses nothing until it is used, chooses once and passes every call on.
    @Test
    @DisplayName("chosen at the first use, once")
    void chosenAtTheFirstUseOnce() throws IOException {
        Noting chosen = new Noting();
        AtomicInteger choices = new AtomicInteger();
        PathProtection lazy = PathProtection.lazy(() -> {
            choices.incrementAndGet();
            return chosen;
        });
        assertThat(choices).hasValue(0);

        assertThat(lazy.creation(PATH, true)).isEmpty();
        assertThat(lazy.inspect(PATH, false)).isEmpty();
        assertThat(lazy.repair(PATH, true)).isSameAs(chosen.settlement);
        assertThat(lazy.enforce(PATH, false)).isSameAs(chosen.settlement);
        assertThat(lazy.settleNew(PATH)).isSameAs(chosen.settlement);
        assertThat(lazy.settleNewKeepingOwner(PATH)).isSameAs(chosen.settlement);

        assertThat(chosen.asked).containsExactly("creation some-path true", "inspect some-path false", "repair some-path true", "enforce some-path false",
                "settleNew some-path", "settleNewKeepingOwner some-path");
        assertThat(choices).hasValue(1);
    }

    // TODO-CASE A choice that fails is told and not remembered: the next call chooses again.
    @Test
    @DisplayName("a failed choice is made again")
    void aFailedChoiceIsMadeAgain() throws IOException {
        Noting chosen = new Noting();
        AtomicInteger choices = new AtomicInteger();
        PathProtection lazy = PathProtection.lazy(() -> {
            if (choices.incrementAndGet() == 1) {
                throw new IOException("the volume cannot be found");
            }
            return chosen;
        });

        assertThatThrownBy(() -> lazy.settleNew(PATH)).isInstanceOf(IOException.class).hasMessage("the volume cannot be found");
        lazy.settleNew(PATH);

        assertThat(chosen.asked).containsExactly("settleNew some-path");
        assertThat(choices).hasValue(2);
    }

    // TODO-CASE Two threads that use a lazy protection at once share one choice.
    @Test
    @DisplayName("two threads share one choice")
    void twoThreadsShareOneChoice() throws Exception {
        AtomicInteger choices = new AtomicInteger();
        AtomicReference<@Nullable PathProtection> lazy = new AtomicReference<>();
        FutureTask<Object> second = new FutureTask<>(() -> Objects.requireNonNull(lazy.get()).repair(PATH, true));
        Thread other = Thread.ofPlatform().daemon().unstarted(second);
        lazy.set(PathProtection.lazy(() -> {
            // The first choice is held until the other thread waits for it, or has begun a choice of its own.
            if (choices.incrementAndGet() == 1) {
                other.start();
                try {
                    Awaiting.until(() -> other.getState() == Thread.State.BLOCKED || choices.get() > 1, Duration.ofSeconds(60), "the other thread at the choice");
                } catch (InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
            }
            return new Noting();
        }));

        Object first = Objects.requireNonNull(lazy.get()).repair(PATH, true);

        assertThat(second.get(60, TimeUnit.SECONDS)).isSameAs(first);
        assertThat(choices).hasValue(1);
    }
}
