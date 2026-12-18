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

import de.splatgames.aether.nodes.driver.cli.OptionSet;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic driver arguments and unsupported-feature failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DriverArgumentsTest {

    @Test
    @DisplayName("standard options precede extra arguments and source operands in fixed order")
    void buildsStandardArguments(@TempDir @NotNull final Path directory) throws Exception {
        final Path output = directory.resolve("out").toAbsolutePath();
        final Path cache = directory.resolve("cache").toAbsolutePath();
        final Path first = directory.resolve("src-one").toAbsolutePath();
        final Path second = directory.resolve("src-two").toAbsolutePath();
        final MojoSettings settings = settings(
                List.of("**/*.calc"),
                List.of("skip/**"),
                List.of("--x"),
                true);

        final List<String> actual = DriverArguments.build(
                OptionSet.standard(),
                settings,
                "calc",
                output,
                cache,
                List.of(first, second));

        assertThat(actual).containsExactly(
                "--output",
                output.toString(),
                "--cache-dir",
                cache.toString(),
                "--diagnostic-format",
                "short",
                "--include",
                "**/*.calc",
                "--exclude",
                "skip/**",
                "--werror",
                "--x",
                first.toString(),
                second.toString());
    }

    @Test
    @DisplayName("a driver without standard keys still receives extra arguments and source operands")
    void omitsUndeclaredStandardOptions(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = directory.resolve("src").toAbsolutePath();
        final MojoSettings settings = settings(List.of(), List.of(), List.of("--x"), false);

        final List<String> actual = DriverArguments.build(
                OptionSet.builder().build(),
                settings,
                "calc",
                directory.resolve("out"),
                directory.resolve("cache"),
                List.of(source));

        assertThat(actual).containsExactly("--x", source.toString());
    }

    @Test
    @DisplayName("unsupported include, exclude, and failOnWarning settings fail before invocation")
    void rejectsUnsupportedPluginFeatures(@TempDir @NotNull final Path directory) {
        final OptionSet bare = OptionSet.builder().build();
        final Path output = directory.resolve("out");
        final Path cache = directory.resolve("cache");
        final Path source = directory.resolve("src");

        assertAll(
                () -> assertThatThrownBy(() -> DriverArguments.build(
                        bare,
                        settings(List.of("**/*.calc"), List.of(), List.of(), false),
                        "calc",
                        output,
                        cache,
                        List.of(source)))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compiler does not support includes; remove the includes parameter"),
                () -> assertThatThrownBy(() -> DriverArguments.build(
                        bare,
                        settings(List.of(), List.of("skip/**"), List.of(), false),
                        "calc",
                        output,
                        cache,
                        List.of(source)))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compiler does not support excludes; remove the excludes parameter"),
                () -> assertThatThrownBy(() -> DriverArguments.build(
                        bare,
                        settings(List.of(), List.of(), List.of(), true),
                        "calc",
                        output,
                        cache,
                        List.of(source)))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compiler does not support failOnWarning; remove the failOnWarning "
                                + "parameter"));
    }

    /**
     * Creates the immutable setting shape needed by argument tests.
     *
     * @param includes include values
     * @param excludes exclude values
     * @param arguments extra driver arguments
     * @param failOnWarning warning-promotion flag
     * @return settings with all unrelated values at defaults
     */
    @NotNull
    private static MojoSettings settings(@NotNull final List<String> includes,
            @NotNull final List<String> excludes,
            @NotNull final List<String> arguments,
            final boolean failOnWarning) {
        return new MojoSettings(
                null,
                List.of(),
                includes,
                excludes,
                OutputKindParameter.SOURCES,
                null,
                arguments,
                null,
                failOnWarning,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
    }
}
