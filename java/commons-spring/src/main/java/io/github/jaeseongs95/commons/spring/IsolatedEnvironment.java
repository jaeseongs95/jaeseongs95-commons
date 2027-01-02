// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.io.Serial;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.config.ConfigDataException;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.DescriptiveResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.util.ResourceUtils;
import org.springframework.util.StringUtils;

/**
 * An environment that holds the settings it is given and nothing of the process that runs it, for a program that carries out calls of other processes. A
 * {@link StandardEnvironment} always takes the system properties and variables of its own process, and Spring Boot reads relative settings files from the working directory of
 * that process; this class builds on the inheritance of {@code StandardEnvironment} and on Boot's reading of settings files and gives both the values of the caller instead.
 *
 * <p>The sources of a call rank as Spring Boot ranks them: the options of the arguments, the system properties, the environment variables, the given defaults and then the
 * settings files ({@code application.properties} and {@code application.yaml} in the folder and in its folder {@code config}, or what {@code spring.config.*} names). The
 * defaults are there before the files are read, so that a file location may use them; they rank above the files, except a source with the name
 * {@code defaultProperties}, which Boot moves to the end. A relative file starts at the folder of the call, and a {@code classpath:} location is read under the class path
 * prefix only.
 */
public final class IsolatedEnvironment extends StandardEnvironment {

    /** Folders with a trailing slash each, none of them {@code .} or {@code ..}. */
    private static final Pattern PREFIX = Pattern.compile("(?:(?!\\.\\.?/)[^/\\\\]+/)+");

    /** The settings of a call that cannot be read. The message says why. */
    public static final class RefusedSettingsException extends IllegalStateException {

        @Serial
        private static final long serialVersionUID = 1L;

        private RefusedSettingsException(String why, @Nullable Throwable cause) {
            super(why, cause);
        }
    }

    private IsolatedEnvironment() {
    }

    /**
     * The environment of one call.
     *
     * @param arguments the command line of the call, of which the options {@code --name=value} are settings
     * @param properties the system properties of the caller
     * @param variables the environment variables of the caller
     * @param defaults sources that the application adds after the variables and before the settings files are read
     * @param folder the folder of the call, absolute
     * @param classpathPrefix the part of the class path that a {@code classpath:} location is read in, such as {@code call-settings/}
     * @throws IllegalArgumentException when the folder is not absolute, or the prefix is not one or more folder names, each followed by a slash
     * @throws RefusedSettingsException when the settings files cannot be read; its message is that of Spring Boot, or, for a file that a parser or a value refuses, only the
     *         kind of the failure, because such a message shows the lines of the file, which can hold a secret
     */
    public IsolatedEnvironment(List<String> arguments, Map<String, String> properties, Map<String, String> variables, List<? extends PropertySource<?>> defaults,
            Path folder, String classpathPrefix) {
        if (!folder.isAbsolute()) {
            throw new IllegalArgumentException("the folder must be absolute");
        }
        if (!PREFIX.matcher(classpathPrefix).matches()) {
            throw new IllegalArgumentException("the class path prefix must be folder names, each followed by a slash");
        }
        setConversionService(new ApplicationConversionService());
        MutablePropertySources sources = getPropertySources();
        sources.addLast(new SimpleCommandLinePropertySource(arguments.toArray(String[]::new)));
        sources.addLast(new MapPropertySource(SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, new HashMap<>(properties)));
        sources.addLast(new SystemEnvironmentPropertySource(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, new HashMap<>(variables)));
        defaults.forEach(sources::addLast);
        try {
            ConfigDataEnvironmentPostProcessor.applyTo(this, new CallFiles(folder, classpathPrefix), null);
        } catch (ConfigDataException | BindException | IllegalStateException refused) {
            throw new RefusedSettingsException(String.valueOf(refused.getMessage()), refused);
        } catch (RuntimeException unreadable) {
            // no cause: whoever prints it would print the lines of the file with it
            throw new RefusedSettingsException(unreadable.getClass().getSimpleName(), null);
        }
    }

    /**
     * An environment with these settings and no other, for a program part whose settings are not those of its process.
     *
     * @param settings the settings
     * @return the environment
     */
    public static IsolatedEnvironment only(PropertySource<?> settings) {
        IsolatedEnvironment alone = new IsolatedEnvironment();
        alone.getPropertySources().addLast(settings);
        return alone;
    }

    /** The settings of this process stay out. */
    @Override
    protected void customizePropertySources(MutablePropertySources propertySources) {
        // the constructor and the factory method add the sources
    }

    /** The files of a call: a relative path starts at its folder, and the class path has none of the settings of this process. */
    private static final class CallFiles extends DefaultResourceLoader {

        private final Path folder;
        private final String prefix;

        CallFiles(Path folder, String prefix) {
            super(IsolatedEnvironment.class.getClassLoader());
            this.folder = folder;
            this.prefix = prefix;
        }

        @Override
        public Resource getResource(String location) {
            if (location.startsWith(CLASSPATH_URL_PREFIX)) {
                String name = StringUtils.cleanPath(prefix + StringUtils.trimLeadingCharacter(location.substring(CLASSPATH_URL_PREFIX.length()), '/'));
                // a name that climbs out of the folder of the call settings would reach the settings of this process
                return name.startsWith(prefix) ? new ClassPathResource(name, getClassLoader()) : new DescriptiveResource(location);
            }
            String path = location.startsWith(ResourceUtils.FILE_URL_PREFIX) ? location.substring(ResourceUtils.FILE_URL_PREFIX.length()) : "/";
            return path.startsWith("/") ? super.getResource(location) : new FileSystemResource(folder.resolve(path));
        }
    }
}
