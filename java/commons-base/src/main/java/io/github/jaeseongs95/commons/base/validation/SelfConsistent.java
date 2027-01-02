// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import java.util.List;

/**
 * An object with a rule over more than one of its values. The rule is a constraint of Jakarta Validation ({@link Consistent}, which every implementation inherits), so it is
 * checked wherever the object is validated, together with the constraints of its properties; a rule of a single value is one of those and not of this method.
 *
 * @param <I> what the application says about one broken rule
 */
@Consistent
public interface SelfConsistent<I> {

    /**
     * The rules that the values break.
     *
     * @return one entry per broken rule, empty when none is
     */
    List<I> inconsistencies();
}
