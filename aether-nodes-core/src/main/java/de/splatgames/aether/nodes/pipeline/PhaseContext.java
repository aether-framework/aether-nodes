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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Gives a running phase access to diagnostics, cancellation and artifact exchange.
 *
 * <h2>Lifecycle</h2>
 * A context is valid only while its phase callback is executing. After the callback returns or throws, all methods
 * except {@link #phaseName()} and {@link #unitIndex()} throw {@link IllegalStateException}. Artifact lookup resolves a
 * graph phase's declared requirements first and then the run seeds supplied by {@link RunOptions#withSeed(ArtifactKey,
 * Object)}. A linear phase has no declared requirements, so it can read only run seeds. Publishing through
 * {@link #produce(ArtifactKey, Object)} is legal only during a whole-input graph phase; linear and per-unit phases
 * cannot publish keyed artifacts.
 *
 * <h2>Thread safety</h2>
 * Instances are confined to one whole-input or per-unit invocation and are not safe for concurrent use. Each per-unit
 * context owns a child diagnostic collector, which the runner joins in element order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PhaseFunction
 */
@ApiStatus.NonExtendable
public interface PhaseContext {

    /**
     * Returns the name of the active phase, including after context invalidation.
     *
     * @return the phase name preserved verbatim
     */
    @NotNull
    String phaseName();

    /**
     * Returns the current element index, including after context invalidation.
     *
     * @return {@code -1} for whole-input execution, otherwise the zero-based element index
     */
    @Range(from = -1, to = Integer.MAX_VALUE)
    int unitIndex();

    /**
     * Returns the diagnostic collector assigned to the active invocation.
     *
     * <p>A whole-input callback receives the run collector directly. Each per-unit callback receives an independent
     * child collector whose retained diagnostics are joined in element order.
     *
     * @return the active whole-input or child collector
     * @throws IllegalStateException if the phase invocation has ended
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the token selected for the run.
     *
     * @return the configured token, or {@link Cancellation#NONE} by default
     * @throws IllegalStateException if the phase invocation has ended
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Checks the run token at a cooperative cancellation point.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalStateException if the phase invocation has ended
     */
    void checkCancelled();

    /**
     * Requires a declared graph requirement or run seed.
     *
     * <p>A graph requirement takes precedence over a seed carrying the same key. A linear phase and a per-unit callback
     * may read run seeds but have no additional implicit artifacts.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the artifact associated with {@code key}
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the context has ended or no visible artifact carries that key
     */
    @NotNull
    <T> T require(@NotNull final ArtifactKey<T> key);

    /**
     * Finds a declared graph requirement or run seed.
     *
     * <p>A graph requirement takes precedence over a seed carrying the same key. Artifacts produced by another graph
     * phase remain invisible unless the active phase declared their keys as requirements.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the visible artifact, or {@code null} when none is available
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the phase invocation has ended
     */
    @Nullable
    <T> T find(@NotNull final ArtifactKey<T> key);

    /**
     * Publishes one declared product from a whole-input graph phase.
     *
     * <p>Each declared key may be published once. A linear phase and every per-unit callback reject publication.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @param value the non-null artifact
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalStateException if the context has ended, the execution mode cannot publish, the graph phase did
     *         not declare the key, or that phase already published the key
     */
    <T> void produce(@NotNull final ArtifactKey<T> key, @NotNull final T value);
}
