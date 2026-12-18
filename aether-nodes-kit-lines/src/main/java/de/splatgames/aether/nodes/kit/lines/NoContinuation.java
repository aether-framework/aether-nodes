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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the allocation-free no-continuation singleton behind {@link Continuation#none()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoContinuation implements Continuation {

    /**
     * Shared stateless strategy instance.
     */
    @NotNull
    static final NoContinuation INSTANCE = new NoContinuation();

    /**
     * Prevents additional instances of the stateless strategy.
     */
    private NoContinuation() {
    }

    /**
     * Prevents marker and following-line callbacks for every head.
     *
     * @param head the candidate physical head
     * @return always {@code false}
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @Override
    public boolean canStart(@NotNull final PhysicalLine head) {
        Objects.requireNonNull(head, "head");
        return false;
    }

    /**
     * Reports no marker when called directly.
     *
     * @param line the physical line
     * @return {@link Continuation#NO_MARKER}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Override
    public int markerStart(@NotNull final PhysicalLine line) {
        Objects.requireNonNull(line, "line");
        return NO_MARKER;
    }

    /**
     * Ends before every following line when called directly.
     *
     * @param state the current assembly state
     * @param next the following physical line
     * @return {@link Verdict#END}
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @NotNull
    @Override
    public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        return Verdict.END;
    }

    /**
     * Returns the empty joiner, which is never observed by a multi-piece line.
     *
     * @return the empty string
     */
    @NotNull
    @Override
    public String joiner() {
        return "";
    }

    /**
     * Returns the stable factory-style representation.
     *
     * @return {@code Continuation.none()}
     */
    @NotNull
    @Override
    public String toString() {
        return "Continuation.none()";
    }
}
