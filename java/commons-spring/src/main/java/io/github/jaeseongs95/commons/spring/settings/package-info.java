// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * Settings files that fail without showing their text. The library registers none of these in {@code META-INF/spring.factories}: a dependency alone must not change how an
 * application reads its settings. An application names in its own {@code spring.factories} the loaders, the {@code .properties} one first (which keeps the precedence of Spring
 * Boot between two files of one place), and its subclass of the reporter:
 *
 * <pre>
 * org.springframework.boot.env.PropertySourceLoader=\
 * io.github.jaeseongs95.commons.spring.settings.SettingsPropertiesFileLoader,\
 * io.github.jaeseongs95.commons.spring.settings.SettingsFileLoader
 * org.springframework.boot.SpringBootExceptionReporter=com.example.SettingsReporter
 * </pre>
 */
@NullMarked
package io.github.jaeseongs95.commons.spring.settings;

import org.jspecify.annotations.NullMarked;
