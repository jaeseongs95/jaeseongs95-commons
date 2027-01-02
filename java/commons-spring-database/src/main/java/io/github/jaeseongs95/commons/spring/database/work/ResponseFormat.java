// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

/** How the application writes the response of a call as the text of its receipt and reads it back. */
public interface ResponseFormat {
    /**
     * The text of a response.
     *
     * @param response the response
     * @return its text
     */
    String write(Object response);

    /**
     * The response of a stored text.
     *
     * @param <R> type of the response
     * @param text a text that {@link #write} made
     * @param type the class of the response
     * @return the response
     */
    <R> R read(String text, Class<R> type);
}
