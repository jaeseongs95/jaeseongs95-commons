// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * A body of undeclared length, already read and within the limit: one stream or one reader, as Servlet 6.1 asks. With a form body the parameters are those of the query followed by those
 * of the body, which the container no longer reads once the stream was taken; without one they are the container's.
 */
final class BufferedBodyRequest extends HttpServletRequestWrapper {
    private final byte[] body;
    private final @Nullable Map<String, List<String>> form;
    private @Nullable Map<String, String[]> parameters;
    private @Nullable ServletInputStream stream;
    private @Nullable BufferedReader reader;

    BufferedBodyRequest(HttpServletRequest request, byte[] body, @Nullable Map<String, List<String>> form) {
        super(request);
        this.body = body;
        this.form = form;
    }

    @Override
    public int getContentLength() {
        return body.length;
    }

    @Override
    public long getContentLengthLong() {
        return body.length;
    }

    @Override
    public ServletInputStream getInputStream() {
        if (reader != null) {
            throw new IllegalStateException("getReader() has already been called for this request");
        }
        if (stream == null) {
            ByteArrayInputStream bytes = new ByteArrayInputStream(body);
            stream = new ServletInputStream() {
                @Override
                public int read() {
                    return bytes.read();
                }

                @Override
                public int read(byte[] target, int offset, int length) {
                    return bytes.read(target, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return bytes.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("The server does not read request bodies asynchronously.");
                }
            };
        }
        return stream;
    }

    @Override
    public void setCharacterEncoding(String encoding) throws UnsupportedEncodingException {
        if (reader != null) {
            return;
        }
        super.setCharacterEncoding(encoding);
    }

    @Override
    public BufferedReader getReader() throws IOException {
        if (stream != null) {
            throw new IllegalStateException("getInputStream() has already been called for this request");
        }
        if (reader == null) {
            String encoding = getCharacterEncoding();
            Charset charset;
            if (encoding == null) {
                charset = StandardCharsets.UTF_8;
            } else {
                try {
                    charset = Charset.forName(encoding);
                } catch (IllegalCharsetNameException | UnsupportedCharsetException invalid) {
                    UnsupportedEncodingException checked = new UnsupportedEncodingException(encoding);
                    checked.initCause(invalid);
                    throw checked;
                }
            }
            reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), charset));
        }
        return reader;
    }

    @Override
    public @Nullable String getParameter(String name) {
        if (form == null) {
            return super.getParameter(name);
        }
        String[] values = parameters().get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    @Override
    public String @Nullable [] getParameterValues(String name) {
        if (form == null) {
            return super.getParameterValues(name);
        }
        String[] values = parameters().get(name);
        return values == null ? null : values.clone();
    }

    @Override
    public Enumeration<String> getParameterNames() {
        return form == null ? super.getParameterNames() : Collections.enumeration(parameters().keySet());
    }

    /** A copy: a caller that changes the map or a value of it changes nothing that another caller reads. */
    @Override
    public Map<String, String[]> getParameterMap() {
        if (form == null) {
            return super.getParameterMap();
        }
        Map<String, String[]> copy = new LinkedHashMap<>();
        parameters().forEach((name, values) -> copy.put(name, values.clone()));
        return Collections.unmodifiableMap(copy);
    }

    /** The parameters of the query and the form, merged once; never handed out, since its arrays are not copies. */
    private Map<String, String[]> parameters() {
        Map<String, String[]> known = parameters;
        if (known == null) {
            Map<String, List<String>> merged = new LinkedHashMap<>();
            super.getParameterMap().forEach((name, values) -> merged.put(name, new ArrayList<>(Arrays.asList(values))));
            if (form != null) {
                form.forEach((name, values) -> merged.computeIfAbsent(name, _ -> new ArrayList<>()).addAll(values));
            }
            Map<String, String[]> built = new LinkedHashMap<>();
            merged.forEach((name, values) -> built.put(name, values.toArray(String[]::new)));
            known = Collections.unmodifiableMap(built);
            parameters = known;
        }
        return known;
    }
}
