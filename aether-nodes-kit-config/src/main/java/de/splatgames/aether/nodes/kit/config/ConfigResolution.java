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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Contains a resolved configuration, its diagnostics, and how resolution ended.
 *
 * <p>The configuration is partial when completion is not {@link Completion#COMPLETE}. Ordinary malformed configuration
 * still has complete execution and carries error diagnostics and poisoned values. A definition-count limit produces
 * {@link Completion#LIMIT_EXCEEDED}; cancellation takes precedence over every other completion.
 *
 * <p>{@link #configOrThrow()} supports fail-fast callers: cancellation rethrows the shared cancellation exception, and
 * diagnostic failure becomes a {@link DiagnosticException}. Callers that need recovery or partial entries inspect the
 * other accessors instead.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configResolveCancellable :
 * final LayeredConfig config = LayeredConfig.builder()
 *         .set(Layer.DEFAULT, ConfigPath.of("answer"), IntegerValue.of(42), null)
 *         .build();
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ConfigResolution resolution = config.resolve(
 *         ResolveOptions.defaults(), diagnostics, cancellation);
 * final String status = switch (resolution.completion()) {
 *     case COMPLETE -> Long.toString(resolution.configOrThrow().integer("answer"));
 *     case CANCELLED -> "cancelled";
 *     case LIMIT_EXCEEDED -> "limited";
 * };
 * final var collected = diagnostics.finish();
 * // Cancellation.NONE -> 42
 * // a cancelled token -> cancelled
 * }
 * <!-- @formatter:on -->
 *
 * <p>Resolution results are immutable and thread-safe. They retain identity equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayeredConfig#resolve()
 */
public final class ConfigResolution {

    /**
     * States how a resolution operation ended.
     *
     * <p>The set is closed and intended for exhaustive switches. Cancellation has greater precedence than a definition
     * limit, which has greater precedence than normal completion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Completion {
        /**
         * All retained and selected definitions were processed.
         */
        COMPLETE,
        /**
         * Cancellation stopped processing and the configuration is partial.
         */
        CANCELLED,
        /**
         * Definitions were omitted by the active count limit.
         */
        LIMIT_EXCEEDED
    }

    /**
     * Resolved entries, possibly partial.
     */
    @NotNull
    private final ResolvedConfig config;

    /**
     * Diagnostics accepted for this resolution.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Terminal completion state.
     */
    @NotNull
    private final Completion completion;

    /**
     * Creates one immutable result from engine output.
     *
     * @param config the complete or partial configuration
     * @param diagnostics diagnostics accepted for this resolution
     * @param completion how processing ended
     * @throws NullPointerException if an argument is {@code null}
     */
    ConfigResolution(@NotNull final ResolvedConfig config,
            @NotNull final DiagnosticList diagnostics,
            @NotNull final Completion completion
    ) {
        this.config = Objects.requireNonNull(config, "config");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.completion = Objects.requireNonNull(completion, "completion");
    }

    /**
     * Returns resolved entries produced before completion.
     *
     * @return the immutable complete or partial configuration
     */
    @Contract(pure = true)
    @NotNull
    public ResolvedConfig config() {
        return this.config;
    }

    /**
     * Returns diagnostics accepted for this resolution after lint policy and before parent deduplication.
     *
     * @return the immutable diagnostic list
     */
    @Contract(pure = true)
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether retained diagnostics include an error or bug.
     *
     * @return {@link DiagnosticList#hasErrors()}
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }

    /**
     * Returns how the operation ended.
     *
     * @return the terminal completion state
     */
    @Contract(pure = true)
    @NotNull
    public Completion completion() {
        return this.completion;
    }

    /**
     * Returns the configuration only when resolution was not cancelled and no error was retained.
     *
     * @return the resolved configuration
     * @throws CancelledException if {@link #completion()} is {@link Completion#CANCELLED}
     * @throws DiagnosticException if diagnostics contain an error or bug
     */
    @NotNull
    public ResolvedConfig configOrThrow() {
        if (this.completion == Completion.CANCELLED) {
            throw CancelledException.shared();
        }
        if (this.diagnostics.hasErrors()) {
            throw DiagnosticException.of(this.diagnostics, null);
        }
        return this.config;
    }

    /**
     * Returns a bounded completion, entry-count, and error-count summary.
     *
     * @return text in the form {@code ConfigResolution[COMPLETE, 2 entries, 0 errors]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ConfigResolution[" + this.completion + ", " + this.config.size() + " entries, "
                + this.diagnostics.errors().size() + " errors]";
    }
}
