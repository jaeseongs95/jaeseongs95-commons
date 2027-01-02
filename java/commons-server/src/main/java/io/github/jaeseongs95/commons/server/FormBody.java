// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.extern.slf4j.Slf4j;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.apache.tomcat.util.http.Parameters;
import org.jspecify.annotations.Nullable;

/**
 * The parameters of an {@code application/x-www-form-urlencoded} body, decoded by Tomcat's own {@link Parameters}, so that a form sent in chunks is read as the same form sent with a length:
 * an empty pair ({@code &&}) is skipped, a name without {@code =} has the empty value, and a broken escape, an empty name with {@code =}, bytes that are not text in the charset, or more
 * pairs than are still allowed make the whole body invalid.
 *
 * <p>Needs {@code org.apache.tomcat.embed:tomcat-embed-core}, which this module does not bring. {@link Parameters} is in a package of Tomcat's own, so a new Tomcat version is checked by
 * the tests that compare the filter with a running Tomcat.
 */
@Slf4j
final class FormBody {
    private FormBody() {
    }

    /** The parameters in the order of the body, the values of a repeated name in their order; null when the body is invalid. The body is left as it is. */
    static @Nullable Map<String, List<String>> parse(byte[] body, Charset charset, int maxPairs) {
        Parameters parameters = new Parameters();
        parameters.setCharset(charset);
        parameters.setLimit(maxPairs);
        // Tomcat decodes the escapes in the array it is given, and the body is read again after this.
        byte[] decoded = body.clone();
        try {
            parameters.processParameters(decoded, 0, decoded.length);
        } catch (InvalidParameterException invalid) {
            // The body is the client's input and Tomcat has no parse that reports an invalid one as a value.
            LOG.debug("The form body is not a valid form", invalid);
            return null;
        }
        Map<String, List<String>> parsed = new LinkedHashMap<>();
        for (String name : Collections.list(parameters.getParameterNames())) {
            parsed.put(name, Arrays.asList(parameters.getParameterValues(name)));
        }
        return parsed;
    }
}
