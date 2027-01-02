// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import org.springframework.web.util.HtmlUtils;

/**
 * The document that starts a page in the browser on its first visit. It names every script the page needs, so that the browser fetches them all at once, and holds the
 * page as JSON for the client to start from, before the element of id {@code app}.
 *
 * @param locale the language of the document
 * @param title the title, as plain text
 * @param head markup of the application for the head, such as its viewport, icon and first script; it is written as it is, so it must be a text of the application itself
 * @param styles the addresses of the style sheets
 * @param preloads what is asked for before the first text is drawn, such as fonts
 * @param script the address of the entry script
 * @param modules the addresses of the modules the page needs besides the entry script
 */
public record InertiaDocument(Locale locale, String title, String head, List<String> styles, List<Preload> preloads, String script, List<String> modules) {

    /** Keeps unchangeable copies. */
    public InertiaDocument {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(script, "script");
        styles = List.copyOf(styles);
        preloads = List.copyOf(preloads);
        modules = List.copyOf(modules);
    }

    /**
     * The document with a page.
     *
     * @param data the JSON of the page
     * @return the HTML
     */
    public String html(String data) {
        StringBuilder html = new StringBuilder(data.length() + 4096);
        html.append("<!DOCTYPE html>\n<html lang=\"").append(escaped(locale.toLanguageTag())).append("\">\n<head>\n<meta charset=\"UTF-8\">\n").append(head)
                .append("<title>").append(escaped(title)).append("</title>\n");
        styles.forEach(style -> html.append("<link rel=\"stylesheet\" href=\"").append(escaped(style)).append("\">\n"));
        preloads.forEach(preload -> preload.appendTo(html));
        html.append("<script type=\"module\" src=\"").append(escaped(script)).append("\"></script>\n");
        modules.forEach(module -> html.append("<link rel=\"modulepreload\" href=\"").append(escaped(module)).append("\">\n"));
        // "<" is the only character that could end the script element or start a comment in it
        return html.append("</head>\n<body>\n<script data-page=\"app\" type=\"application/json\">").append(data.replace("<", "\\u003c"))
                .append("</script>\n<div id=\"app\"></div>\n</body>\n</html>\n").toString();
    }

    private static String escaped(String text) {
        return HtmlUtils.htmlEscape(text, "UTF-8");
    }

    /**
     * A file the browser asks for before it needs it.
     *
     * @param href the address
     * @param as what the file is, such as {@code font}
     * @param type the media type, or {@code null}
     * @param crossOrigin whether it is fetched as from another origin, which a font always is
     */
    public record Preload(String href, String as, @Nullable String type, boolean crossOrigin) {

        /** Refuses a missing address or kind. */
        public Preload {
            Objects.requireNonNull(href, "href");
            Objects.requireNonNull(as, "as");
        }

        /**
         * A font.
         *
         * @param href the address
         * @param type the media type, such as {@code font/woff2}
         * @return the preload
         */
        public static Preload font(String href, String type) {
            return new Preload(href, "font", type, true);
        }

        private void appendTo(StringBuilder html) {
            html.append("<link rel=\"preload\" href=\"").append(escaped(href)).append("\" as=\"").append(escaped(as)).append('"');
            if (type != null) {
                html.append(" type=\"").append(escaped(type)).append('"');
            }
            html.append(crossOrigin ? " crossorigin>\n" : ">\n");
        }
    }
}
