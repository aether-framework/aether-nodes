/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds one deterministic compiler-driver argument list from Maven settings.
 *
 * <p>Standard options are emitted only when the selected driver declares them, and their spellings come from the option
 * declarations. Unsupported non-empty include or exclude configuration and unsupported warning promotion fail before
 * the driver runs. Additional arguments retain caller order and are followed by absolute source-directory operands.
 * The stateless builder is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DriverArguments {

    /**
     * Prevents construction of the stateless argument builder.
     */
    private DriverArguments() {
    }

    /**
     * Builds an immutable driver argument list in stable option order.
     *
     * @param options selected driver's option declarations
     * @param settings immutable mojo settings
     * @param language selected provider language used in configuration failures
     * @param outputDirectory absolute output directory
     * @param cacheDirectory absolute cache directory
     * @param sources absolute existing source directories in caller order
     * @return immutable arguments ready for {@code DriverInvocation}
     * @throws NullPointerException if an argument or source is {@code null}
     * @throws MojoExecutionException if configured plugin features are unsupported by the driver
     */
    @NotNull
    static @Unmodifiable List<String> build(@NotNull final OptionSet options,
            @NotNull final MojoSettings settings,
            @NotNull final String language,
            @NotNull final Path outputDirectory,
            @NotNull final Path cacheDirectory,
            @NotNull final List<Path> sources) throws MojoExecutionException {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Objects.requireNonNull(cacheDirectory, "cacheDirectory");
        final List<Path> sourceSnapshot = List.copyOf(Objects.requireNonNull(sources, "sources"));
        final List<String> arguments = new ArrayList<>();

        addValue(arguments, options, StandardOptions.OUTPUT, outputDirectory.toString());
        addValue(arguments, options, StandardOptions.CACHE_DIR, cacheDirectory.toString());
        addValue(arguments, options, StandardOptions.DIAGNOSTIC_FORMAT, "short");

        requireSupported(options, StandardOptions.INCLUDE, settings.includes(), language, "includes");
        for (final String include : settings.includes()) {
            arguments.add(StandardOptions.INCLUDE.longName());
            arguments.add(include);
        }
        requireSupported(options, StandardOptions.EXCLUDE, settings.excludes(), language, "excludes");
        for (final String exclude : settings.excludes()) {
            arguments.add(StandardOptions.EXCLUDE.longName());
            arguments.add(exclude);
        }
        if (settings.failOnWarning()) {
            if (!options.contains(StandardOptions.WERROR)) {
                throw unsupported(language, "failOnWarning");
            }
            arguments.add(StandardOptions.WERROR.longName());
        }
        arguments.addAll(settings.arguments());
        for (final Path source : sourceSnapshot) {
            arguments.add(source.toString());
        }
        return List.copyOf(arguments);
    }

    /**
     * Appends one value option only when the driver declares it.
     *
     * @param arguments mutable destination
     * @param options driver option set
     * @param key standard option declaration
     * @param value argument value
     */
    private static void addValue(@NotNull final List<String> arguments,
            @NotNull final OptionSet options,
            @NotNull final OptionKey<?> key,
            @NotNull final String value) {
        if (options.contains(key)) {
            arguments.add(key.longName());
            arguments.add(value);
        }
    }

    /**
     * Rejects a non-empty plugin list whose corresponding standard option is absent.
     *
     * @param options driver option set
     * @param key expected standard option
     * @param values configured plugin values
     * @param language selected language
     * @param parameter Maven parameter name
     * @throws MojoExecutionException if values are configured but the option is absent
     */
    private static void requireSupported(@NotNull final OptionSet options,
            @NotNull final OptionKey<?> key,
            @NotNull final List<String> values,
            @NotNull final String language,
            @NotNull final String parameter) throws MojoExecutionException {
        if (!values.isEmpty() && !options.contains(key)) {
            throw unsupported(language, parameter);
        }
    }

    /**
     * Creates the stable error for plugin configuration unsupported by a language driver.
     *
     * @param language selected language
     * @param parameter unsupported Maven parameter
     * @return Maven execution failure
     */
    @NotNull
    private static MojoExecutionException unsupported(@NotNull final String language,
            @NotNull final String parameter) {
        return new MojoExecutionException(
                "the " + language + " compiler does not support " + parameter + "; remove the " + parameter
                        + " parameter");
    }
}
