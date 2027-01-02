// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;

import org.springframework.util.StringUtils;
import org.springframework.web.util.WebUtils;

import io.github.jaeseongs95.commons.base.Page;

/**
 * The links of a list page that is read by keyset: the first page, the page before, the page that follows and the number of the page. An address holds one position alone,
 * either the cursor the page was read after or the cursor it was read before, so it does not grow with the pages a person walks through. The number of the page is shown
 * only: nothing is read by it.
 *
 * <p>A page that was read after a cursor must carry the cursor of the page before it ({@link Page#precededBy}); one that was read before a cursor comes from
 * {@link Page#fromLookbehind}, which leaves that cursor out where the list starts. Needs spring-web and the servlet API on the class path.
 *
 * @param limit the rows of a page
 * @param number the number of this page, counted from 1
 * @param firstHref the link to the first page, {@code null} on a page whose address holds no position
 * @param previousHref the link to the page before, {@code null} when there is none
 * @param nextHref the link to the page that follows, {@code null} when there is none
 */
public record PageLinks(int limit, int number, @Nullable String firstHref, @Nullable String previousHref, @Nullable String nextHref) {

    /**
     * The links of a page.
     *
     * @param path the path of the list page
     * @param filters the filters of the list by parameter name, as {@link QueryAddress#of} writes them; a page with two lists carries the place of the other one here
     * @param names the names of the parameters of this list
     * @param limit the rows of a page
     * @param place the position the address of this page holds
     * @param page the page that was read for that position
     * @return the links
     */
    public static PageLinks of(String path, Map<String, ? extends @Nullable Object> filters, Names names, int limit, Place place, Page<?> page) {
        boolean positioned = place.cursor() != null || place.before() != null;
        String previousCursor = page.previousCursor();
        boolean atStart = !positioned || place.before() != null && previousCursor == null && !page.items().isEmpty();
        Integer told = place.page();
        int number = atStart ? 1 : Math.clamp(told == null ? 2 : told, 2, Integer.MAX_VALUE - 1);
        String firstHref = positioned ? first(path, filters, names, limit) : null;
        String previousHref = null;
        if (positioned && previousCursor != null) {
            previousHref = current(path, filters, names, limit, new Place(null, previousCursor, Math.max(1, number - 1)));
        } else if (positioned && (place.before() == null || page.items().isEmpty())) {
            previousHref = firstHref;
        }
        String nextCursor = page.nextCursor();
        String nextHref = nextCursor == null ? null : current(path, filters, names, limit, new Place(nextCursor, null, number + 1));
        return new PageLinks(limit, number, firstHref, previousHref, nextHref);
    }

    /**
     * The address of the page of a position, such as the address of a page itself to come back to it.
     *
     * @param path the path of the list page
     * @param filters the filters of the list
     * @param names the names of the parameters of this list
     * @param limit the rows of a page
     * @param place the position
     * @return the address
     */
    public static String current(String path, Map<String, ? extends @Nullable Object> filters, Names names, int limit, Place place) {
        Map<String, @Nullable Object> parameters = new LinkedHashMap<>(filters);
        Integer page = place.page();
        parameters.put(names.size(), limit);
        parameters.put(names.cursor(), place.cursor());
        parameters.put(names.before(), place.before());
        parameters.put(names.page(), page == null || page <= 1 ? null : page);
        return QueryAddress.of(path, parameters);
    }

    /**
     * The address of the first page of the list.
     *
     * @param path the path of the list page
     * @param filters the filters of the list
     * @param names the names of the parameters of this list
     * @param limit the rows of a page
     * @return the address
     */
    public static String first(String path, Map<String, ? extends @Nullable Object> filters, Names names, int limit) {
        return current(path, filters, names, limit, Place.FIRST);
    }

    /**
     * The names of the parameters of a list in its address.
     *
     * @param size the rows of a page
     * @param cursor the cursor the page is read after
     * @param before the cursor the page is read before
     * @param page the number of the page
     */
    public record Names(String size, String cursor, String before, String page) {
        /** {@code limit}, {@code cursor}, {@code before} and {@code page}. */
        public static final Names DEFAULT = new Names("limit", "cursor", "before", "page");

        /** Refuses a missing name. */
        public Names {
            Objects.requireNonNull(size, "size");
            Objects.requireNonNull(cursor, "cursor");
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(page, "page");
        }
    }

    /**
     * The position the address of a page holds, as the request sent it. A blank cursor is none. An address has one position: with a cursor to read before, the cursor to
     * read after is dropped.
     *
     * @param cursor the cursor the page is read after, or {@code null}
     * @param before the cursor the page is read before, or {@code null}
     * @param page the number of the page the address tells, or {@code null}
     */
    public record Place(@Nullable String cursor, @Nullable String before, @Nullable Integer page) {
        /** The first page. */
        public static final Place FIRST = new Place(null, null, null);

        /** Takes blank cursors for none. */
        public Place {
            before = StringUtils.hasText(before) ? before : null;
            cursor = before == null && StringUtils.hasText(cursor) ? cursor : null;
        }
    }

    /**
     * The sizes of the pages of the lists of an application and the cookie in which its browser tells the rows of a list: the number the person chose, or else, after
     * {@code fit-}, the number its window showed last. A number that is none of {@code sizes} is ignored.
     *
     * @param sizes the sizes a person may choose
     * @param defaultSize the rows while neither the address nor the browser tells a number
     * @param maxSize the most rows an address may ask for
     * @param rowsCookie the name of the cookie, or {@code null} when the browser tells none
     */
    public record Settings(List<Integer> sizes, int defaultSize, int maxSize, @Nullable String rowsCookie) {
        private static final String FITTING = "fit-";

        /**
         * Keeps a copy of the sizes.
         *
         * @throws IllegalArgumentException when there is no size, or a size or the default is not within 1 to {@code maxSize}
         */
        public Settings {
            sizes = List.copyOf(sizes);
            if (sizes.isEmpty() || sizes.stream().anyMatch(size -> size < 1 || size > maxSize) || defaultSize < 1 || defaultSize > maxSize) {
                throw new IllegalArgumentException("the sizes and the default must be within 1 to the maximum: " + sizes + ", " + defaultSize + ", " + maxSize);
            }
        }

        /**
         * The rows of a list page: those its address asks for, brought within 1 to {@code maxSize}; without them those of the cookie, else {@code defaultSize}.
         *
         * @param requested the number of the address, or {@code null}
         * @param request the request
         * @return the rows
         */
        public int limitOf(@Nullable Integer requested, HttpServletRequest request) {
            return limitOf(requested, defaultSize, request);
        }

        /**
         * The same for a list that has {@code otherwise} rows while the browser tells none. It takes a chosen number as it is, but one that only fitted a window no higher
         * than {@code otherwise}.
         *
         * @param requested the number of the address, or {@code null}
         * @param otherwise the rows of this list
         * @param request the request
         * @return the rows
         */
        public int limitOf(@Nullable Integer requested, int otherwise, HttpServletRequest request) {
            if (requested != null) {
                return Math.clamp(requested, 1, maxSize);
            }
            String name = rowsCookie;
            Cookie cookie = name == null ? null : WebUtils.getCookie(request, name);
            String value = cookie == null ? null : cookie.getValue();
            if (value == null) {
                return otherwise;
            }
            boolean fitting = value.startsWith(FITTING);
            String number = fitting ? value.substring(FITTING.length()) : value;
            return sizes.stream().filter(size -> Objects.equals(size.toString(), number)).findFirst()
                    .map(size -> fitting ? Math.min(size, otherwise) : size).orElse(otherwise);
        }

        /**
         * The rows of a request that is no list page, which reads no cookie.
         *
         * @param requested the number that was asked for, or {@code null}
         * @return the number brought within 1 to {@code maxSize}, or {@code defaultSize}
         */
        public int limitWithoutBrowser(@Nullable Integer requested) {
            return requested == null ? defaultSize : Math.clamp(requested, 1, maxSize);
        }
    }
}
