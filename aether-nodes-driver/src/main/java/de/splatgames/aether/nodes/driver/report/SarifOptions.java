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

package de.splatgames.aether.nodes.driver.report;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * Configures deterministic SARIF 2.1.0 output.
 *
 * <p>Source roots are stored as normalized absolute paths. A root lets locations beneath it use portable relative
 * artifact URIs. Emitting the absolute {@code SRCROOT} URI is a separate opt-in because it can reveal machine-local
 * paths. Snippets and fingerprints are enabled by default, while Markdown messages, full rule descriptions and the
 * absolute root are disabled.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SarifLogWriter
 */
public final class SarifOptions {

    /**
     * Default immutable option set.
     */
    @NotNull
    private static final SarifOptions DEFAULTS = new Builder().build();

    /**
     * Normalized absolute source root, or {@code null}.
     */
    @Nullable
    private final Path sourceRoot;

    /**
     * Whether to emit the absolute root URI.
     */
    private final boolean emitAbsoluteRoot;

    /**
     * Whether bounded source snippets are emitted.
     */
    private final boolean snippets;

    /**
     * Whether result messages include Markdown.
     */
    private final boolean markdownMessages;

    /**
     * Whether rule explanations supply full descriptions.
     */
    private final boolean fullDescriptions;

    /**
     * Whether stable partial fingerprints are emitted.
     */
    private final boolean fingerprints;

    /**
     * Whether the finished log is indented.
     */
    private final boolean prettyPrint;

    /**
     * Freezes one builder state.
     *
     * @param builder source builder
     */
    private SarifOptions(@NotNull final Builder builder) {
        this.sourceRoot = builder.sourceRoot;
        this.emitAbsoluteRoot = builder.emitAbsoluteRoot;
        this.snippets = builder.snippets;
        this.markdownMessages = builder.markdownMessages;
        this.fullDescriptions = builder.fullDescriptions;
        this.fingerprints = builder.fingerprints;
        this.prettyPrint = builder.prettyPrint;
    }

    /**
     * Returns the shared default options.
     *
     * @return immutable defaults
     */
    @NotNull
    @Contract(pure = true)
    public static SarifOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Starts a builder with the documented defaults.
     *
     * @return new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts a builder initialized from this option set.
     *
     * @return new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Returns the normalized absolute source root used for relative artifact locations.
     *
     * @return absolute root, or {@code null} when none is configured
     */
    @Nullable
    @Contract(pure = true)
    public Path sourceRoot() {
        return this.sourceRoot;
    }

    /**
     * Reports whether the log declares an absolute {@code SRCROOT} URI.
     *
     * @return absolute-root emission flag
     */
    @Contract(pure = true)
    public boolean emitAbsoluteRoot() {
        return this.emitAbsoluteRoot;
    }

    /**
     * Reports whether non-empty regions of at most 4,096 UTF-16 units include snippets.
     *
     * @return snippet flag
     */
    @Contract(pure = true)
    public boolean snippets() {
        return this.snippets;
    }

    /**
     * Reports whether result messages include a Markdown representation.
     *
     * @return Markdown-message flag
     */
    @Contract(pure = true)
    public boolean markdownMessages() {
        return this.markdownMessages;
    }

    /**
     * Reports whether rule explanations provide full descriptions.
     *
     * @return full-description flag
     */
    @Contract(pure = true)
    public boolean fullDescriptions() {
        return this.fullDescriptions;
    }

    /**
     * Reports whether results include stable partial fingerprints.
     *
     * @return fingerprint flag
     */
    @Contract(pure = true)
    public boolean fingerprints() {
        return this.fingerprints;
    }

    /**
     * Reports whether the finished log is indented rather than compact.
     *
     * @return pretty-print flag
     */
    @Contract(pure = true)
    public boolean prettyPrint() {
        return this.prettyPrint;
    }

    /**
     * Compares every option structurally.
     *
     * @param other candidate value
     * @return {@code true} when all options are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final SarifOptions options
                && java.util.Objects.equals(this.sourceRoot, options.sourceRoot)
                && this.emitAbsoluteRoot == options.emitAbsoluteRoot
                && this.snippets == options.snippets
                && this.markdownMessages == options.markdownMessages
                && this.fullDescriptions == options.fullDescriptions
                && this.fingerprints == options.fingerprints
                && this.prettyPrint == options.prettyPrint;
    }

    /**
     * Returns a deterministic hash of every option.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        int result = this.sourceRoot == null ? 0 : this.sourceRoot.hashCode();
        result = 31 * result + Boolean.hashCode(this.emitAbsoluteRoot);
        result = 31 * result + Boolean.hashCode(this.snippets);
        result = 31 * result + Boolean.hashCode(this.markdownMessages);
        result = 31 * result + Boolean.hashCode(this.fullDescriptions);
        result = 31 * result + Boolean.hashCode(this.fingerprints);
        result = 31 * result + Boolean.hashCode(this.prettyPrint);
        return result;
    }

    /**
     * Returns a bounded description of every option.
     *
     * @return deterministic option description
     */
    @NotNull
    @Override
    public String toString() {
        return "SarifOptions[sourceRoot=" + this.sourceRoot
                + ", emitAbsoluteRoot=" + this.emitAbsoluteRoot
                + ", snippets=" + this.snippets
                + ", markdownMessages=" + this.markdownMessages
                + ", fullDescriptions=" + this.fullDescriptions
                + ", fingerprints=" + this.fingerprints
                + ", prettyPrint=" + this.prettyPrint + ']';
    }

    /**
     * Builds immutable SARIF option sets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Configured normalized absolute source root.
         */
        @Nullable
        private Path sourceRoot;

        /**
         * Whether to emit an absolute root URI.
         */
        private boolean emitAbsoluteRoot;

        /**
         * Whether to emit bounded snippets.
         */
        private boolean snippets = true;

        /**
         * Whether to emit Markdown messages.
         */
        private boolean markdownMessages;

        /**
         * Whether to emit explanation-derived rule descriptions.
         */
        private boolean fullDescriptions;

        /**
         * Whether to emit stable fingerprints.
         */
        private boolean fingerprints = true;

        /**
         * Whether to indent the finished log.
         */
        private boolean prettyPrint = true;

        /**
         * Creates a builder with default values.
         */
        private Builder() {
        }

        /**
         * Creates a builder copied from an immutable option set.
         *
         * @param options source options
         */
        private Builder(@NotNull final SarifOptions options) {
            this.sourceRoot = options.sourceRoot;
            this.emitAbsoluteRoot = options.emitAbsoluteRoot;
            this.snippets = options.snippets;
            this.markdownMessages = options.markdownMessages;
            this.fullDescriptions = options.fullDescriptions;
            this.fingerprints = options.fingerprints;
            this.prettyPrint = options.prettyPrint;
        }

        /**
         * Sets the source root used to make descendant artifact paths relative.
         *
         * @param root source root, or {@code null} to disable root-relative locations
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder sourceRoot(@Nullable final Path root) {
            this.sourceRoot = root == null ? null : root.toAbsolutePath().normalize();
            return this;
        }

        /**
         * Chooses whether the log declares the absolute source-root URI.
         *
         * @param enabled absolute-root emission flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder emitAbsoluteRoot(final boolean enabled) {
            this.emitAbsoluteRoot = enabled;
            return this;
        }

        /**
         * Chooses whether bounded non-empty regions include source snippets.
         *
         * @param enabled snippet flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder snippets(final boolean enabled) {
            this.snippets = enabled;
            return this;
        }

        /**
         * Chooses whether result messages include Markdown.
         *
         * @param enabled Markdown-message flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder markdownMessages(final boolean enabled) {
            this.markdownMessages = enabled;
            return this;
        }

        /**
         * Chooses whether code explanations supply full rule descriptions.
         *
         * @param enabled full-description flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fullDescriptions(final boolean enabled) {
            this.fullDescriptions = enabled;
            return this;
        }

        /**
         * Chooses whether results include partial fingerprints.
         *
         * @param enabled fingerprint flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fingerprints(final boolean enabled) {
            this.fingerprints = enabled;
            return this;
        }

        /**
         * Chooses whether the finished log is indented.
         *
         * @param enabled pretty-print flag
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder prettyPrint(final boolean enabled) {
            this.prettyPrint = enabled;
            return this;
        }

        /**
         * Freezes the current option values.
         *
         * @return immutable option set
         * @throws IllegalStateException if absolute-root emission is enabled without a source root
         */
        @NotNull
        @CheckReturnValue
        public SarifOptions build() {
            if (this.emitAbsoluteRoot && this.sourceRoot == null) {
                throw new IllegalStateException("emitAbsoluteRoot requires sourceRoot");
            }
            return new SarifOptions(this);
        }
    }
}
