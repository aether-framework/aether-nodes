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

package de.splatgames.aether.nodes.diagnostic.report;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tracks whether one lazily minted proof still leads to an error accepted by its root collector.
 *
 * <p>Nested speculation scopes delegate outward when committed. Resolution follows at most 1,024 links iteratively and
 * compresses the calling scope to the terminal scope, so repeated checks are constant-time without retaining a
 * collector.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProofScope {

    /**
     * Maximum delegate links followed by one validity check.
     */
    private static final int MAX_LINKS = 1_024;

    /**
     * Root identity used to reject proofs from another collector.
     */
    @NotNull
    private final ProofScope rootScope;

    /**
     * Local state used when no delegate is present.
     */
    @NotNull
    private State state;

    /**
     * Optional outer scope that decides this scope's effective state.
     */
    @Nullable
    private ProofScope delegate;

    /**
     * Unique proof, created eagerly for the cross-thread root and lazily for confined child scopes.
     */
    @Nullable
    private ErrorReported proof;

    /**
     * Creates either a valid root or a pending child scope.
     *
     * @param rootScope the existing root, or {@code null} to create a root
     */
    private ProofScope(@Nullable final ProofScope rootScope) {
        this.rootScope = rootScope == null ? this : rootScope;
        this.state = rootScope == null ? State.VALID : State.PENDING;
        this.proof = rootScope == null ? ErrorReported.create(this) : null;
    }

    /**
     * Creates a valid root proof scope.
     *
     * @return a new root identity
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static ProofScope root() {
        return new ProofScope(null);
    }

    /**
     * Creates a pending child scope associated with one root collector.
     *
     * @param rootScope the root identity
     * @return a new pending scope
     * @throws NullPointerException if {@code rootScope} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ProofScope pending(@NotNull final ProofScope rootScope) {
        return new ProofScope(Objects.requireNonNull(rootScope, "rootScope").rootScope);
    }

    /**
     * Returns the collector-root identity without following delegates.
     *
     * @return the immutable root identity
     */
    @NotNull
    @Contract(pure = true)
    ProofScope rootScope() {
        return this.rootScope;
    }

    /**
     * Returns this scope's unique proof.
     *
     * <p>The shared root proof is constructed before forks can publish the scope to worker threads. Confined child
     * scopes create their proof on first use.
     *
     * @return the same proof on every call
     */
    @NotNull
    ErrorReported proof() {
        if (this.proof == null) {
            this.proof = ErrorReported.create(this);
        }
        return this.proof;
    }

    /**
     * Makes an outer scope decide this pending scope's eventual validity.
     *
     * @param outer the outer scope from the same root
     * @throws NullPointerException if {@code outer} is {@code null}
     * @throws IllegalArgumentException if the scopes belong to different roots or are identical
     * @throws IllegalStateException if this scope is no longer pending or already delegates
     */
    void linkTo(@NotNull final ProofScope outer) {
        Objects.requireNonNull(outer, "outer");
        if (outer == this || outer.rootScope != this.rootScope) {
            throw new IllegalArgumentException("proof scopes must be distinct children of the same root");
        }
        if (this.state != State.PENDING || this.delegate != null) {
            throw new IllegalStateException("only an unlinked pending proof scope can be linked");
        }
        this.delegate = outer;
    }

    /**
     * Marks a non-delegating pending scope as valid after its diagnostics surface.
     */
    void validate() {
        if (this.delegate == null && this.state == State.PENDING) {
            this.state = State.VALID;
        }
    }

    /**
     * Marks a non-delegating pending or valid scope as discarded.
     */
    void discard() {
        this.delegate = null;
        this.state = State.DISCARDED;
    }

    /**
     * Resolves delegate links iteratively and compresses this scope to the terminal node.
     *
     * @return the effective terminal state
     * @throws IllegalStateException if a malformed chain exceeds 1,024 links
     */
    @NotNull
    State effectiveState() {
        ProofScope terminal = this;
        int links = 0;
        while (terminal.delegate != null) {
            terminal = terminal.delegate;
            links++;
            if (links > MAX_LINKS) {
                throw new IllegalStateException("proof-scope delegate chain exceeds " + MAX_LINKS + " links");
            }
        }
        ProofScope current = this;
        while (current.delegate != null && current.delegate != terminal) {
            final ProofScope next = current.delegate;
            current.delegate = terminal;
            current = next;
        }
        return terminal.state;
    }

    /**
     * Describes the three externally meaningful proof-scope states.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum State {

        /**
         * A deferred diagnostic has not been committed or discarded.
         */
        PENDING,

        /**
         * The associated error surfaced or remains guaranteed to surface.
         */
        VALID,

        /**
         * The deferred error was abandoned, stolen or replaced.
         */
        DISCARDED
    }
}
