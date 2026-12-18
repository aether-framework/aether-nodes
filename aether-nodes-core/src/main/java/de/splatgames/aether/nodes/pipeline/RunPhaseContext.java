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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Enforces the lifetime, seed-read and artifact-write contract of one linear or per-unit invocation.
 *
 * <p>The runner invalidates an instance on every normal or abrupt return. Name and unit metadata remain readable so
 * delayed debugging can identify an escaped context without reopening mutable services. A unit context shares an
 * immutable artifact view with its siblings but has its own diagnostics fork.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RunPhaseContext implements PhaseContext {

    /**
     * Name retained for diagnostics and post-invalidation inspection.
     */
    @NotNull
    private final String phaseName;

    /**
     * Whole-input sentinel or zero-based unit index.
     */
    private final int unitIndex;

    /**
     * Run collector or unit fork exposed only while the context remains valid.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Run or fan-out cancellation token exposed only while the context remains valid.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Immutable requirements-and-seeds view shared safely with worker threads.
     */
    @NotNull
    private final ArtifactView artifacts;

    /**
     * Whether mutable run services may still be accessed.
     */
    private boolean valid = true;

    /**
     * Creates a seedless whole-input context for package-local direct use.
     *
     * @param phaseName the phase name
     * @param diagnostics the resolved run collector
     * @param cancellation the resolved run token
     * @throws NullPointerException if an argument is {@code null}
     */
    RunPhaseContext(@NotNull final String phaseName,
                    @NotNull final Diagnostics diagnostics,
                    @NotNull final Cancellation cancellation) {
        this(phaseName, -1, diagnostics, cancellation, ArtifactView.of(java.util.Map.of()));
    }

    /**
     * Creates a context for one whole-input or per-unit phase call.
     *
     * @param phaseName the phase name
     * @param unitIndex {@code -1} for whole-input work, otherwise the zero-based unit index
     * @param diagnostics the resolved run collector or unit fork
     * @param cancellation the resolved run or fan-out token
     * @param artifacts the immutable readable artifact view
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code unitIndex} is below {@code -1}
     */
    RunPhaseContext(@NotNull final String phaseName,
                    @Range(from = -1, to = Integer.MAX_VALUE) final int unitIndex,
                    @NotNull final Diagnostics diagnostics,
                    @NotNull final Cancellation cancellation,
                    @NotNull final ArtifactView artifacts) {
        if (unitIndex < -1) {
            throw new IllegalArgumentException("unitIndex must be -1 or non-negative: " + unitIndex);
        }
        this.phaseName = Objects.requireNonNull(phaseName, "phaseName");
        this.unitIndex = unitIndex;
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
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
     * Returns whole-input or unit metadata without consulting lifecycle state.
     *
     * @return {@code -1} for whole-input work, otherwise the zero-based unit index
     */
    @Override
    public @Range(from = -1, to = Integer.MAX_VALUE) int unitIndex() {
        return this.unitIndex;
    }

    /**
     * Returns the assigned collector while the invocation is active.
     *
     * @return the run collector or unit fork
     * @throws IllegalStateException if invalidated
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireValid();
        return this.diagnostics;
    }

    /**
     * Returns the assigned cancellation token while the invocation is active.
     *
     * @return the run or fan-out cancellation token
     * @throws IllegalStateException if invalidated
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.cancellation;
    }

    /**
     * Delegates to the assigned cancellation token while active.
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
     * Returns a required artifact visible to the invocation.
     *
     * @param <T> artifact type
     * @param key the requested key
     * @return the associated seed
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if invalidated or no seed is associated with the key
     */
    @NotNull
    @Override
    public <T> T require(@NotNull final ArtifactKey<T> key) {
        Objects.requireNonNull(key, "key");
        this.requireValid();
        final T value = this.findVisible(key);
        if (value == null) {
            throw new IllegalStateException("artifact \"" + key.name()
                    + "\" is not available: no seed with that key was supplied");
        }
        return value;
    }

    /**
     * Finds an artifact visible to the invocation.
     *
     * @param <T> artifact type
     * @param key the requested key
     * @return the associated seed, or {@code null}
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
     * Rejects keyed writes from both whole-input linear phases and per-unit functions.
     *
     * @param <T> artifact type
     * @param key the target key
     * @param value the artifact value
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalStateException if invalidated or after arguments are validated
     */
    @Override
    public <T> void produce(@NotNull final ArtifactKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        this.requireValid();
        if (this.unitIndex >= 0) {
            throw new IllegalStateException("a unit of phase \"" + this.phaseName + "\" cannot produce artifacts");
        }
        throw new IllegalStateException("phase \"" + this.phaseName + "\" cannot produce artifact \"" + key.name()
                + "\": a linear pipeline produces no artifacts");
    }

    /**
     * Closes access to mutable run services after the phase call ends.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Reads one value whose type is coupled to the key at every write boundary.
     *
     * @param <T> artifact type
     * @param key the shared key identity
     * @return the typed value, or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked") // RunOptions.withSeed binds key and value types before the view is built.
    private <T> T findVisible(@NotNull final ArtifactKey<T> key) {
        return (T) this.artifacts.find(key);
    }

    /**
     * Rejects an escaped context before it can touch a finished or joined collector.
     *
     * @throws IllegalStateException if the invocation has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("the phase context of " + this.phaseName + " is no longer valid");
        }
    }
}
