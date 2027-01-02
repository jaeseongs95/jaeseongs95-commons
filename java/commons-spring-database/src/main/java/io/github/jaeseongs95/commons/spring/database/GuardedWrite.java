// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.core.Ordered;

/**
 * Marks a service method whose transaction serializes writes on a shared database row for update. Such transactions run one after another in the database anyway: a second one waits for
 * the first one's commit, and while it waits it holds a connection of the pool. The advisor that {@link EnableGuardedWrites} registers lets such a method borrow a connection only
 * when it is its turn, so that the waiting is done in this process and not on a pooled connection. The method's own transaction is unchanged; the database still decides who wins.
 *
 * <p>Every public transactional method that reaches such a serialized write carries this annotation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface GuardedWrite {
    /** The order of the advisor of the turns: outside Spring's transaction advice (lowest precedence), inside an advisor ordered before it, such as an error translation. */
    int ORDER = Ordered.LOWEST_PRECEDENCE - 500;
}
