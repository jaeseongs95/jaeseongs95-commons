// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The check of a request's body: a body must have an accepted media type (by default UTF-8 {@code application/json}) and fit within a resource-protection limit.
 *
 * <p>A body of declared length is judged by its headers and handed on unread. A body of undeclared length (chunked, or an HTTP/2 request without Content-Length, which has no
 * Transfer-Encoding either) is judged by reading one byte first, so that a body of a type that is not accepted is refused without being buffered, and then up to one byte past the
 * limit. Such a body is handed on from memory, as one stream or one reader. For a {@code POST} with a form body ({@code application/x-www-form-urlencoded}) of undeclared length
 * the parameters are decoded as Tomcat decodes the same body sent with a length, and follow those of the query. A {@code multipart} body of undeclared length is refused: once read,
 * the container cannot give its parts any more.
 *
 * <p>A refusal sets the status, closes the connection (a refused request's body is not read to its end) and is answered by the {@link Refusals} given.
 *
 * <p>A server that allows more for some requests subclasses this filter and overrides {@link #limit}. Where one limit holds for a request before the application knows the caller and a
 * smaller one for an anonymous caller after it, two filters are chained: the outer one with the larger limit, the inner one behind authentication with the smaller limit, which its
 * {@link #limit} raises for a signed-in caller. The two need a class of their own each (or a filter name of their own), since {@link OncePerRequestFilter} runs only once per name.
 *
 * <p>This filter exists because the standard parts do not bound every body before the handler: Tomcat's {@code maxPostSize} bounds only what the container parses itself, and neither Tomcat
 * nor Spring has a filter that refuses a larger body.
 *
 * <p>The form of a {@code POST} of undeclared length is decoded by Tomcat's classes: an application whose clients send one needs {@code org.apache.tomcat.embed:tomcat-embed-core}, which
 * this module does not bring.
 *
 * @see <a href="https://jakarta.ee/specifications/servlet/6.1/jakarta-servlet-spec-6.1">Jakarta Servlet 6.1</a>
 */
@Slf4j
public class BodyGuardFilter extends OncePerRequestFilter {
    /** The smallest limit: no body at all. */
    public static final long MIN_LIMIT = 0;

    /** The largest limit: one byte more is read into one array, which must not exceed the JVM's largest, {@code Integer.MAX_VALUE - 8}. */
    public static final long MAX_LIMIT = Integer.MAX_VALUE - 9;

    /** Why a request was refused. */
    public enum Reason {
        /** The {@code Content-Type} header is not a usable media type (415). */
        CONTENT_TYPE_UNREADABLE,
        /** The media type of the body is not accepted, or the request has a body but no {@code Content-Type} (415). */
        CONTENT_TYPE_NOT_ACCEPTED,
        /** The character encoding of the request is none this runtime has (415). */
        CHARSET_UNSUPPORTED,
        /** The body is larger than the limit (413). */
        BODY_TOO_LARGE,
        /** A form body of undeclared length is no valid form, or the request has too many parameters (400). */
        FORM_INVALID
    }

    /** Answers a refused request; the filter does not continue the chain after it. */
    @FunctionalInterface
    public interface Refusals {
        /**
         * Writes the refusal response for a rejected request. The status is already set on the response and the connection is marked to be closed.
         *
         * @param request the rejected HTTP request
         * @param response the HTTP response
         * @param status the HTTP status code (400, 413 or 415)
         * @param reason the refusal reason
         * @param detail what could not be read, from the library that refused it (the client's own text may be in it), or null
         */
        void refuse(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status, Reason reason, @Nullable String detail);
    }

    /** Which media types a body may have. */
    public static final class ContentTypes {
        private final @Nullable Predicate<MediaType> accepted;

        private ContentTypes(@Nullable Predicate<MediaType> accepted) {
            this.accepted = accepted;
        }

        /**
         * UTF-8 {@code application/json}, with or without an explicit {@code charset=UTF-8}.
         *
         * @return the JSON types
         */
        public static ContentTypes utf8Json() {
            return of(Set.of(MediaType.APPLICATION_JSON));
        }

        /**
         * The listed types. An entry without a charset matches a request with no charset or with UTF-8; an entry with a charset requires exactly that charset.
         *
         * @param types the non-empty set of accepted media types
         * @return the listed types
         * @throws IllegalArgumentException when {@code types} is empty
         * @throws NullPointerException when {@code types} or an element is null
         */
        public static ContentTypes of(Set<MediaType> types) {
            Set<MediaType> allowed = Set.copyOf(Objects.requireNonNull(types, "types"));
            if (allowed.isEmpty()) {
                throw new IllegalArgumentException("types must not be empty");
            }
            return new ContentTypes(actual -> allowed.stream().anyMatch(candidate -> matches(candidate, actual)));
        }

        /**
         * The types a predicate accepts, which is asked for every media type that can be read.
         *
         * @param accepted decides whether a parsed media type is accepted
         * @return the types of the predicate
         * @throws NullPointerException when {@code accepted} is null
         */
        public static ContentTypes matching(Predicate<MediaType> accepted) {
            return new ContentTypes(Objects.requireNonNull(accepted, "accepted"));
        }

        /**
         * Every type, also no {@code Content-Type} at all. A {@code Content-Type} that cannot be read, or a character encoding that the runtime does not have, is still refused, whether or
         * not the request has a body.
         *
         * @return any type
         */
        public static ContentTypes any() {
            return new ContentTypes(null);
        }

        private static boolean matches(MediaType candidate, MediaType actual) {
            if (!actual.equalsTypeAndSubtype(candidate)) {
                return false;
            }
            Charset required = candidate.getCharset();
            Charset given = actual.getCharset();
            return required == null ? given == null || StandardCharsets.UTF_8.equals(given) : required.equals(given);
        }
    }

    /**
     * What the filter checks against.
     *
     * @param maxBodyBytes the largest body that is accepted, {@value #MIN_LIMIT} to {@code Integer.MAX_VALUE - 9}
     * @param accepted the media types a body may have
     * @param unguardedPaths the exact request URIs that pass without this check, because each has a bounded body guard of its own
     * @param maxFormParameters the most parameters, of the query and of a form body of undeclared length together; Tomcat's connector default ({@code maxParameterCount}) is 1000
     */
    public record Settings(long maxBodyBytes, ContentTypes accepted, Set<String> unguardedPaths, int maxFormParameters) {
        /**
         * Checks the values.
         *
         * @throws IllegalArgumentException when {@code maxBodyBytes} is outside its range or {@code maxFormParameters} is negative
         * @throws NullPointerException when {@code accepted} or {@code unguardedPaths} is null
         */
        public Settings {
            if (!isUsableLimit(maxBodyBytes)) {
                throw new IllegalArgumentException("maxBodyBytes must be from " + MIN_LIMIT + " to " + MAX_LIMIT + ": " + maxBodyBytes);
            }
            Objects.requireNonNull(accepted, "accepted");
            unguardedPaths = Set.copyOf(unguardedPaths);
            if (maxFormParameters < 0) {
                throw new IllegalArgumentException("maxFormParameters must not be negative: " + maxFormParameters);
            }
        }

        /**
         * UTF-8 {@code application/json} bodies, no unguarded path and the parameter count of Tomcat's default.
         *
         * @param maxBodyBytes the largest body that is accepted
         * @return the settings
         * @throws IllegalArgumentException when {@code maxBodyBytes} is outside its range
         */
        public static Settings json(long maxBodyBytes) {
            return new Settings(maxBodyBytes, ContentTypes.utf8Json(), Set.of(), 1000);
        }
    }

    private final Settings settings;
    private final Refusals refusals;

    /**
     * For a subclass.
     *
     * @param settings what is checked
     * @param refusals answers a refused request
     * @throws NullPointerException when an argument is null
     */
    protected BodyGuardFilter(Settings settings, Refusals refusals) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.refusals = Objects.requireNonNull(refusals, "refusals");
    }

    /**
     * A filter with one limit for every request.
     *
     * @param settings what is checked
     * @param refusals answers a refused request
     * @return the filter
     * @throws NullPointerException when an argument is null
     */
    public static BodyGuardFilter of(Settings settings, Refusals refusals) {
        return new BodyGuardFilter(settings, refusals);
    }

    /**
     * Whether {@code bytes} is a limit that the filter can enforce, for the check of a configuration.
     *
     * @param bytes the limit
     * @return true from {@link #MIN_LIMIT} to {@link #MAX_LIMIT}
     */
    public static boolean isUsableLimit(long bytes) {
        return bytes >= MIN_LIMIT && bytes <= MAX_LIMIT;
    }

    /**
     * The limit of {@code request}: the configured one unless a subclass raises it. It is asked only for a body larger than the configured limit, so a subclass may look the raised limit up
     * without paying for that on every request. It must be from the configured limit to {@link #MAX_LIMIT}.
     *
     * @param request the request
     * @return its limit
     */
    protected long limit(HttpServletRequest request) {
        return maxBytes();
    }

    /**
     * The configured limit.
     *
     * @return the limit of {@link Settings#maxBodyBytes}
     */
    protected final long maxBytes() {
        return settings.maxBodyBytes();
    }

    @Override
    protected final void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        // These exact routes have their own bounded guard.
        if (settings.unguardedPaths().contains(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }
        boolean anyType = settings.accepted().accepted == null;
        if (anyType && !headersReadable(request, response)) {
            return;
        }
        long declared = request.getContentLengthLong();
        if (declared >= 0) {
            if (declared > 0 && !anyType && !typeAccepted(request, response)) {
                return;
            }
            if (declared > maxBytes() && declared > checkedLimit(request)) {
                reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE, null);
                return;
            }
            chain.doFilter(request, response);
            return;
        }
        // Whether there is a body, and its size, are known only by reading it. Reading one byte first allows refusing a type without buffering up to the limit.
        ServletInputStream input = request.getInputStream();
        int first = input.read();
        byte[] body = new byte[0];
        Map<String, List<String>> form = null;
        if (first != -1) {
            if (!anyType && !typeAccepted(request, response)) {
                return;
            }
            MediaType type = mediaType(request);
            if (type != null && "multipart".equalsIgnoreCase(type.getType())) {
                reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_ACCEPTED, "A multipart body needs a Content-Length.");
                return;
            }
            byte[] read = readWithinLimit(request, input, (byte) first);
            if (read == null) {
                reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE, null);
                return;
            }
            body = read;
            // The container parses a form of a POST only; a form of undeclared length is decoded here as it would decode it.
            if ("POST".equals(request.getMethod()) && type != null && MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(type)) {
                Charset charset = formCharset(request, response, type);
                if (charset == null) {
                    return;
                }
                // The body was taken, so the container reads only the query: its parameters count against the same number.
                int inQuery = request.getParameterMap().values().stream().mapToInt(values -> values.length).sum();
                form = FormBody.parse(body, charset, Math.max(0, settings.maxFormParameters() - inQuery));
                if (form == null) {
                    reject(request, response, HttpStatus.BAD_REQUEST, Reason.FORM_INVALID, null);
                    return;
                }
            }
        }
        // The stream is spent, so even an empty body is given on buffered.
        chain.doFilter(new BufferedBodyRequest(request, body, form), response);
    }

    /** The body whose first byte was read, or null when it is over the limit of the request. Only a body past the configured limit asks for that limit. */
    private byte @Nullable [] readWithinLimit(HttpServletRequest request, ServletInputStream input, byte first) throws IOException {
        int max = (int) maxBytes();
        byte[] head = input.readNBytes(max);
        byte[] rest = new byte[0];
        // head.length == max means one byte past the configured limit was already read (the first one and max more).
        if (head.length >= max) {
            long limit = checkedLimit(request);
            long read = 1L + head.length;
            if (read > limit) {
                return null;
            }
            rest = input.readNBytes((int) (limit + 1 - read));
            if (read + rest.length > limit) {
                return null;
            }
        }
        byte[] body = new byte[1 + head.length + rest.length];
        body[0] = first;
        System.arraycopy(head, 0, body, 1, head.length);
        System.arraycopy(rest, 0, body, 1 + head.length, rest.length);
        return body;
    }

    private long checkedLimit(HttpServletRequest request) {
        long limit = limit(request);
        if (limit < maxBytes() || limit > MAX_LIMIT) {
            throw new IllegalStateException("The limit of a request must be from " + maxBytes() + " to " + MAX_LIMIT + " bytes, not " + limit);
        }
        return limit;
    }

    /** For {@link ContentTypes#any()}: the header and the character encoding must be readable, body or not. */
    private boolean headersReadable(HttpServletRequest request, HttpServletResponse response) {
        String contentType = request.getContentType();
        if (contentType != null && !contentType.isBlank()) {
            try {
                MediaType.parseMediaType(contentType);
            } catch (InvalidMediaTypeException invalid) {
                // The header is the client's input and Spring has no parse that reports a malformed one as a value.
                LOG.debug("The Content-Type header is not a usable media type", invalid);
                reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_UNREADABLE, invalid.getMessage());
                return false;
            }
        }
        String encoding = request.getCharacterEncoding();
        return encoding == null || charsetOf(request, response, encoding) != null;
    }

    /** Whether the media type of a body is one that is accepted; refuses the request when it is not. */
    private boolean typeAccepted(HttpServletRequest request, HttpServletResponse response) {
        String contentType = request.getContentType();
        if (contentType == null) {
            reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_ACCEPTED, null);
            return false;
        }
        MediaType media;
        try {
            media = MediaType.parseMediaType(contentType);
        } catch (InvalidMediaTypeException invalid) {
            // The header is the client's input and Spring has no parse that reports a malformed one as a value.
            LOG.debug("The Content-Type header is not a usable media type", invalid);
            reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_UNREADABLE, invalid.getMessage());
            return false;
        }
        // Outside the try: an exception of the caller's predicate is its bug and not a refusal.
        if (!Objects.requireNonNull(settings.accepted().accepted).test(media)) {
            reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_ACCEPTED, null);
            return false;
        }
        return true;
    }

    /** The media type of a header that has already been found readable; null without one. */
    private static @Nullable MediaType mediaType(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType == null || contentType.isBlank() ? null : MediaType.parseMediaType(contentType);
    }

    /** The character encoding of the request (the container takes it from the header unless the application set one), else that of the header, else UTF-8. */
    private @Nullable Charset formCharset(HttpServletRequest request, HttpServletResponse response, MediaType type) {
        String encoding = request.getCharacterEncoding();
        if (encoding != null) {
            return charsetOf(request, response, encoding);
        }
        Charset fromHeader = type.getCharset();
        return fromHeader == null ? StandardCharsets.UTF_8 : fromHeader;
    }

    private @Nullable Charset charsetOf(HttpServletRequest request, HttpServletResponse response, String encoding) {
        try {
            return Charset.forName(encoding);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException invalid) {
            LOG.debug("The character encoding of the request is not supported", invalid);
            reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CHARSET_UNSUPPORTED, invalid.getMessage());
            return null;
        }
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status, Reason reason, @Nullable String detail) {
        // Set before the callback: a callback that writes nothing must not leave an empty 200.
        response.setStatus(status.value());
        response.setHeader("Connection", "close");
        refusals.refuse(request, response, status, reason, detail);
    }
}
