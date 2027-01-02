// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

/** Documents as an Inertia application writes them. */
final class Documents {
    static final DataPage.Fields FIELDS = new DataPage.Fields("app", "/app/csrf");

    private Documents() {
    }

    static String page(String component, String props) {
        return "<!doctype html><script data-page=\"app\" type=\"application/json\">{\"component\":\"" + component + "\",\"url\":\"/" + component
                + "\",\"props\":" + props + "}</script>";
    }

    static String withCsrf(String component, String token) {
        return page(component, "{\"app\":{\"csrf\":\"" + token + "\"}}");
    }
}
