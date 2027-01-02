// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.spring.database.work.IdempotentCalls.Done;
import io.github.jaeseongs95.commons.spring.database.work.IdempotentCalls.Reservation;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Call;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Finished;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Receipt;

/** What {@link IdempotentCalls} makes of what its store answers, also what a database would not answer on demand. */
@VeridgerKind("UNIT")
class IdempotentCallsTest {
    private static final Call CALL = new Call("ann:rcp", "op-alpha", "save", "digest-a", "direct");

    private record Payload(String status) {
    }

    private static final class Refused extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        private Refused(String message) {
            super(message);
        }
    }

    /** A store that answers what a test sets. */
    private static final class Answers implements ReceiptStore {
        private @Nullable Receipt found;
        private boolean free = true;
        private boolean finishes = true;
        private final List<Call> reserved = new ArrayList<>();
        private final List<Finished> written = new ArrayList<>();

        @Override
        public Optional<Receipt> find(String author, String key) {
            return Optional.ofNullable(found);
        }

        @Override
        public boolean reserve(Call call) {
            reserved.add(call);
            return free;
        }

        @Override
        public boolean finish(String author, String key, String response) {
            written.add(new Finished(author, key, response));
            return finishes;
        }
    }

    private final Answers store = new Answers();
    private final IdempotentCalls calls = new IdempotentCalls(store, new ResponseFormat() {
        @Override
        public String write(Object response) {
            return ((Payload) response).status();
        }

        @Override
        public <R> R read(String text, Class<R> type) {
            return type.cast(new Payload(text));
        }
    }, new ReceiptRefusals() {
        @Override
        public RuntimeException conflict(Call call) {
            return new Refused("conflict " + call.key());
        }

        @Override
        public RuntimeException duplicateKey(Call call) {
            return new Refused("duplicate " + call.key());
        }

        @Override
        public RuntimeException incomplete(Call call) {
            return new Refused("incomplete " + call.key());
        }

        @Override
        public RuntimeException unfinished(String author, String key) {
            return new Refused("unfinished " + key);
        }
    });

    private static String refusal(Runnable work) {
        return assertThrows(Refused.class, work::run).getMessage();
    }

    // TODO-CASE a receipt whose author or key differs in case is none, and the exact one is found and replayed
    @Test
    void authorsAndKeysAreComparedExactly() {
        for (Call spelled : List.of(new Call("ann:RCP", "op-alpha", "save", "digest-a", "direct"), new Call("ann:rcp", "OP-ALPHA", "save", "digest-a", "direct"))) {
            store.found = new Receipt(spelled, "ok");
            assertEquals(Optional.empty(), calls.find(CALL.author(), CALL.key()));
            assertEquals(new Reservation.Reserved<>(), calls.reserve(CALL, Payload.class));
        }

        store.found = new Receipt(CALL, "ok");
        assertEquals(Optional.of(new Receipt(CALL, "ok")), calls.find(CALL.author(), CALL.key()));
        assertEquals(new Reservation.Replayed<>(new Payload("ok")), calls.reserve(CALL, Payload.class));
    }

    // TODO-CASE a reservation skipped because the key was taken at the same moment answers from the receipt that won: a replay, a conflict or a duplicate key
    @Test
    void aSkippedReservationAnswersFromTheReceiptThatWon() {
        store.free = false;
        store.found = new Receipt(CALL, "won");

        assertEquals(new Reservation.Replayed<>(new Payload("won")), calls.reserve(CALL, Payload.class, Optional.empty()));
        assertEquals(List.of(CALL), store.reserved);
        Call other = new Call(CALL.author(), CALL.key(), CALL.operation(), "digest-b", CALL.channel());
        assertEquals("conflict op-alpha", refusal(() -> calls.reserve(other, Payload.class, Optional.empty())));

        store.found = new Receipt(new Call(CALL.author(), "OP-ALPHA", CALL.operation(), CALL.digest(), CALL.channel()), "won");
        assertEquals("duplicate op-alpha", refusal(() -> calls.reserve(CALL, Payload.class)));
    }

    // TODO-CASE every part of a request that differs from the receipt is a conflict, and a receipt without a response is refused as damage
    @Test
    void onlyTheSameRequestIsReplayed() {
        List<Call> others = List.of(
                new Call("ann:RCP", "op-alpha", "save", "digest-a", "direct"),
                new Call("ann:rcp", "OP-ALPHA", "save", "digest-a", "direct"),
                new Call("ann:rcp", "op-alpha", "transition", "digest-a", "direct"),
                new Call("ann:rcp", "op-alpha", "save", "digest-b", "direct"),
                new Call("ann:rcp", "op-alpha", "save", "digest-a", "review"));
        for (Call other : others) {
            assertEquals("conflict op-alpha", refusal(() -> calls.reserve(CALL, Payload.class, Optional.of(new Receipt(other, "ok")))));
        }
        assertEquals("incomplete op-alpha", refusal(() -> calls.reserve(CALL, Payload.class, Optional.of(new Receipt(CALL, null)))));
    }

    // TODO-CASE a finished receipt of the operation is answered, and a response that cannot be written is refused with its key, alone and in a batch
    @Test
    void answeringAndFinishing() {
        Optional<Receipt> complete = Optional.of(new Receipt(CALL, "done"));
        assertEquals(Optional.empty(), calls.answered(Optional.empty(), "save", Payload.class));
        assertEquals(Optional.empty(), calls.answered(complete, "link", Payload.class));
        assertEquals(Optional.empty(), calls.answered(Optional.of(new Receipt(CALL, null)), "save", Payload.class));
        assertEquals(Optional.of(new Payload("done")), calls.answered(complete, "save", Payload.class));

        calls.finish(CALL.author(), CALL.key(), new Payload("done"));
        assertEquals(List.of(new Finished(CALL.author(), CALL.key(), "done")), store.written);
        store.finishes = false;
        assertEquals("unfinished op-alpha", refusal(() -> calls.finish(CALL.author(), CALL.key(), new Payload("done"))));

        store.written.clear();
        calls.finishAll(List.of());
        assertEquals(List.of(), store.written);
        List<Done> batch = List.of(new Done(CALL.author(), "first", new Payload("one")), new Done(CALL.author(), "second", new Payload("two")));
        store.finishes = true;
        calls.finishAll(batch);
        assertEquals(List.of(new Finished(CALL.author(), "first", "one"), new Finished(CALL.author(), "second", "two")), store.written);
        store.finishes = false;
        assertEquals("unfinished first", refusal(() -> calls.finishAll(batch)));
    }
}
