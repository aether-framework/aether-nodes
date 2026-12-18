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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Enforces artifact visibility, declaration and single-production rules for one graph action.
 *
 * <p>The mutable sink and production-order set are confined to the run thread. Requirements and seeds arrive through
 * an immutable view, so an existing artifact that the phase did not require remains invisible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphPhaseContext implements PhaseContext {

    /**
     * Name retained for diagnostics and post-invalidation inspection.
     */
    @NotNull
    private final String phaseName;

    /**
     * Run collector exposed while the action remains active.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Run cancellation token exposed while the action remains active.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Immutable requirements-and-seeds read view.
     */
    @NotNull
    private final ArtifactView artifacts;

    /**
     * Product identities declared by the descriptor.
     */
    @NotNull
    private final Set<ArtifactKey<?>> declared;

    /**
     * Run-wide product map mutated only by the run thread.
     */
    @NotNull
    private final Map<ArtifactKey<?>, Object> sink;

    /**
     * Product identities in successful produce-call order.
     */
    @NotNull
    private final Set<ArtifactKey<?>> producedHere = new LinkedHashSet<>();

    /**
     * Whether mutable run services may still be accessed.
     */
    private boolean valid = true;

    /**
     * Creates one active whole-input graph context.
     *
     * @param phaseName the active phase name
     * @param diagnostics the open run collector
     * @param cancellation the run token
     * @param artifacts the immutable readable artifact view
     * @param declared the phase's declared product identities
     * @param sink the run-wide product map
     * @throws NullPointerException if an argument is {@code null}
     */
    GraphPhaseContext(@NotNull final String phaseName,
                      @NotNull final Diagnostics diagnostics,
                      @NotNull final Cancellation cancellation,
                      @NotNull final ArtifactView artifacts,
                      @NotNull final Set<ArtifactKey<?>> declared,
                      @NotNull final Map<ArtifactKey<?>, Object> sink) {
        this.phaseName = Objects.requireNonNull(phaseName, "phaseName");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.declared = Objects.requireNonNull(declared, "declared");
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    /**
     * Returns the stable phase name without consulting lifecycle state.
     *
     * @return the phase name
     */
    @NotNull
    @Override
    public String phaseName() {
        return this.phaseName;
    }

    /**
     * Returns the whole-input sentinel without consulting lifecycle state.
     *
     * @return {@code -1}
     */
    @Override
    public @Range(from = -1, to = Integer.MAX_VALUE) int unitIndex() {
        return -1;
    }

    /**
     * Returns the run collector while the action remains active.
     *
     * @return the open run collector
     * @throws IllegalStateException if invalidated
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireValid();
        return this.diagnostics;
    }

    /**
     * Returns the run cancellation token while the action remains active.
     *
     * @return the run token
     * @throws IllegalStateException if invalidated
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.cancellation;
    }

    /**
     * Delegates to the run cancellation token while active.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalStateException if invalidated
     */
    @Override
    public void checkCancelled() {
        this.requireValid();
        this.cancellation.checkCancelled();
    }

    /**
     * Returns a declared requirement or seed and rejects absence with an actionable message.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the visible non-null artifact
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if invalidated or the artifact is not visible
     */
    @NotNull
    @Override
    public <T> T require(@NotNull final ArtifactKey<T> key) {
        Objects.requireNonNull(key, "key");
        this.requireValid();
        final T value = this.findVisible(key);
        if (value == null) {
            throw new IllegalStateException(unavailable(this.phaseName, key));
        }
        return value;
    }

    /**
     * Finds a declared requirement or seed.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the visible artifact, or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if invalidated
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final ArtifactKey<T> key) {
        Objects.requireNonNull(key, "key");
        this.requireValid();
        return this.findVisible(key);
    }

    /**
     * Publishes one declared product exactly once.
     *
     * @param <T> artifact type
     * @param key the declared product identity
     * @param value the non-null artifact
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalStateException if invalidated, the key is undeclared, or it was already produced by this phase
     */
    @Override
    public <T> void produce(@NotNull final ArtifactKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        this.requireValid();
        if (!this.declared.contains(key)) {
            throw new IllegalStateException("phase \"" + this.phaseName + "\" may not produce artifact \""
                    + key.name() + "\": declare it with produces(...)");
        }
        if (!this.producedHere.add(key)) {
            throw new IllegalStateException("phase \"" + this.phaseName + "\" already produced artifact \""
                    + key.name() + "\"");
        }
        this.sink.put(key, value);
    }

    /**
     * Returns product identities in successful produce-call order for runner validation.
     *
     * @return the mutable set confined to the run thread
     */
    @NotNull
    @Contract(pure = true)
    Set<ArtifactKey<?>> producedHere() {
        return this.producedHere;
    }

    /**
     * Closes access to mutable run services after the action ends.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Formats the shared missing-input message used by whole-input and per-unit graph phases.
     *
     * @param phaseName the active phase name
     * @param key the unavailable key
     * @return the actionable message
     */
    @NotNull
    static String unavailable(@NotNull final String phaseName, @NotNull final ArtifactKey<?> key) {
        return "artifact \"" + key.name() + "\" is not available to phase \"" + phaseName
                + "\": declare it with requires(...) or supply it as a seed";
    }

    /**
     * Reads a value whose type is coupled to its key at every supported write boundary.
     *
     * @param <T> artifact type
     * @param key the shared key identity
     * @return the typed value, or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked") // Graph construction and run seeds bind key and value types.
    private <T> T findVisible(@NotNull final ArtifactKey<T> key) {
        return (T) this.artifacts.find(key);
    }

    /**
     * Rejects an escaped context before it can touch a finished collector or completed run map.
     *
     * @throws IllegalStateException if the invocation has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("the phase context of " + this.phaseName + " is no longer valid");
        }
    }
}
