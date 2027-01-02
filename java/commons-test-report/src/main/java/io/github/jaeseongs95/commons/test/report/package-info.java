// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * Test reports as other tools write them: the results of JUnit XML with the merging of the results of one case, code coverage added up from JaCoCo XML, Cobertura XML and
 * lcov, and the bounded reading of such files, compressed or not. A file that breaks its format or a limit of the caller is refused with a {@link
 * io.github.jaeseongs95.commons.test.report.ReportFormatException} that holds no text of the file.
 */
@NullMarked
package io.github.jaeseongs95.commons.test.report;

import org.jspecify.annotations.NullMarked;
