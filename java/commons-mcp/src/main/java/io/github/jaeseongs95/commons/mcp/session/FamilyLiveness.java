// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.util.Set;

/**
 * Whether the grants (token families) of the callers still hold. A family stops holding when it expires or is revoked; what "holds" means is the application's.
 */
public interface FamilyLiveness {

    /**
     * The families whose listening streams may stay. The stream of any other family is ended. A failure of this method ends the streams that it was asked about.
     *
     * @param families the families of the streams, never empty
     * @return those of them that may be sent to, none when sign-in by a grant is turned off
     */
    Set<String> liveOf(Set<String> families);

    /**
     * Whether a session of this family may be established again after the server lost it. A failure refuses.
     *
     * @param family the family of the caller
     * @return whether it may
     */
    boolean recoverable(String family);

    /**
     * The families that have not ended, whether sign-in by a grant is turned on or not: the server keeps the IDs of the deleted sessions of these and forgets
     * those of the others, which nothing can recover. A failure forgets nothing.
     *
     * @param families the families of the deleted sessions, never empty
     * @return those of them that have not ended
     */
    Set<String> unendedOf(Set<String> families);
}
