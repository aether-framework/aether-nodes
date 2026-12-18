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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Explains why a unit is compiled instead of replayed from a cache.
 *
 * <p>A build-cache lookup returns only {@link NoEntry}, {@link CacheCorrupt}, or {@link CacheDisabled}. The build
 * executor derives source, option, compiler, dependency, recorded-input, output, forced-build, and previous-failure
 * reasons while comparing the current build state. Values are immutable and thread-safe.
 *
 * <p>The permitted records and their {@link #toWire()} spellings are frozen. Component text is appended verbatim; a
 * caller that embeds the result in another wire format remains responsible for that format's escaping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.driver.cache.BuildCache.Miss
 */
public sealed interface RebuildReason permits RebuildReason.NoEntry, RebuildReason.SourceChanged,
        RebuildReason.OptionChanged, RebuildReason.CompilerChanged, RebuildReason.DependencyInterfaceChanged,
        RebuildReason.InputFileChanged, RebuildReason.EnvironmentChanged, RebuildReason.OutputMissing,
        RebuildReason.CacheCorrupt, RebuildReason.Forced, RebuildReason.PreviousFailure,
        RebuildReason.CacheDisabled {

    /**
     * Returns the stable kebab-case wire representation.
     *
     * @return non-empty wire text
     */
    @NotNull
    String toWire();

    /**
     * Indicates that no result is stored for the action key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record NoEntry() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code no-entry}
         */
        @NotNull
        @Override
        public String toWire() {
            return "no-entry";
        }
    }

    /**
     * Indicates that the unit source content changed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SourceChanged() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code source-changed}
         */
        @NotNull
        @Override
        public String toWire() {
            return "source-changed";
        }
    }

    /**
     * Indicates that a tracked option changed.
     *
     * @param option non-empty option spelling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OptionChanged(@NotNull String option) implements RebuildReason {

        /**
         * Validates the option spelling.
         *
         * @throws NullPointerException if {@code option} is {@code null}
         * @throws IllegalArgumentException if {@code option} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OptionChanged {
            requireText(option, "option");
        }

        /**
         * Returns the stable reason spelling followed by the option.
         *
         * @return {@code option-changed:<option>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "option-changed:" + this.option;
        }
    }

    /**
     * Indicates that the compiler identity changed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CompilerChanged() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code compiler-changed}
         */
        @NotNull
        @Override
        public String toWire() {
            return "compiler-changed";
        }
    }

    /**
     * Indicates that a dependency's serialized interface changed.
     *
     * @param dependency dependency whose interface changed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DependencyInterfaceChanged(@NotNull UnitId dependency) implements RebuildReason {

        /**
         * Validates the dependency identity.
         *
         * @throws NullPointerException if {@code dependency} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DependencyInterfaceChanged {
            Objects.requireNonNull(dependency, "dependency");
        }

        /**
         * Returns the stable reason spelling followed by the dependency wire id.
         *
         * @return {@code dependency-interface-changed:<unit>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "dependency-interface-changed:" + this.dependency.toWire();
        }
    }

    /**
     * Indicates that a file read through the recording resolver changed.
     *
     * @param path non-empty recorded file name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record InputFileChanged(@NotNull String path) implements RebuildReason {

        /**
         * Validates the recorded file name.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public InputFileChanged {
            requireText(path, "path");
        }

        /**
         * Returns the stable reason spelling followed by the recorded file name.
         *
         * @return {@code input-file-changed:<path>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "input-file-changed:" + this.path;
        }
    }

    /**
     * Indicates that a recorded environment value changed.
     *
     * @param variable non-empty environment variable name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record EnvironmentChanged(@NotNull String variable) implements RebuildReason {

        /**
         * Validates the environment variable name.
         *
         * @throws NullPointerException if {@code variable} is {@code null}
         * @throws IllegalArgumentException if {@code variable} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EnvironmentChanged {
            requireText(variable, "variable");
        }

        /**
         * Returns the stable reason spelling followed by the variable name.
         *
         * @return {@code environment-changed:<variable>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "environment-changed:" + this.variable;
        }
    }

    /**
     * Indicates that an output required for an up-to-date result is missing.
     *
     * @param path non-empty output path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OutputMissing(@NotNull String path) implements RebuildReason {

        /**
         * Validates the output path text.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OutputMissing {
            requireText(path, "path");
        }

        /**
         * Returns the stable reason spelling followed by the output path.
         *
         * @return {@code output-missing:<path>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "output-missing:" + this.path;
        }
    }

    /**
     * Indicates that a stored result failed cache validation.
     *
     * @param detail non-empty deterministic path-free detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CacheCorrupt(@NotNull String detail) implements RebuildReason {

        /**
         * Validates the corruption detail.
         *
         * @throws NullPointerException if {@code detail} is {@code null}
         * @throws IllegalArgumentException if {@code detail} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CacheCorrupt {
            requireText(detail, "detail");
        }

        /**
         * Returns the stable reason spelling followed by the detail.
         *
         * @return {@code cache-corrupt:<detail>}
         */
        @NotNull
        @Override
        public String toWire() {
            return "cache-corrupt:" + this.detail;
        }
    }

    /**
     * Indicates that the caller forced compilation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Forced() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code forced}
         */
        @NotNull
        @Override
        public String toWire() {
            return "forced";
        }
    }

    /**
     * Indicates that the previous build of the unit failed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PreviousFailure() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code previous-failure}
         */
        @NotNull
        @Override
        public String toWire() {
            return "previous-failure";
        }
    }

    /**
     * Indicates that caching is disabled for the build.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CacheDisabled() implements RebuildReason {

        /**
         * Returns the stable reason spelling.
         *
         * @return {@code cache-disabled}
         */
        @NotNull
        @Override
        public String toWire() {
            return "cache-disabled";
        }
    }

    /**
     * Rejects absent and empty textual reason components.
     *
     * @param value candidate component
     * @param name parameter name used in failures
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty
     */
    private static void requireText(@NotNull final String value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }
}
