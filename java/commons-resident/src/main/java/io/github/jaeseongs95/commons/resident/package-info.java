// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * A program that stays running for one user, and its clients: finding it ({@link io.github.jaeseongs95.commons.resident.ResidentFinder}), starting and replacing it
 * ({@link io.github.jaeseongs95.commons.resident.ResidentSupervisor}), talking to it over the loopback ({@link io.github.jaeseongs95.commons.resident.LoopbackProgramClient}), the
 * copies it runs from ({@link io.github.jaeseongs95.commons.resident.ProgramCopy}) and its publication of itself ({@link io.github.jaeseongs95.commons.resident.ResidentPublication}).
 *
 * <p>A client may start once for every call, so what a call to a running program goes through loads the JDK alone, has no lambda and no method reference and asks for no logger.
 */
@NullMarked
package io.github.jaeseongs95.commons.resident;

import org.jspecify.annotations.NullMarked;
