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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Aborts a query operation at an API or provider-contract boundary.
 *
 * <p>Subtypes carry the active query frames in outermost-first order and convert to structured diagnostics at the
 * caller-selected source location. They are stackless and have suppression disabled; actionable query frames replace a
 * Java stack trace. Providers must not catch or wrap them around context reads.
 *
 * <h2>Thread safety</h2>
 * Instances and their frame lists are immutable and may cross thread boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEngine#get(QueryDef, Object)
 */
public abstract sealed class QueryException extends RuntimeException
        permits QueryCycleException, QueryDepthException, QueryFailedException {

    /**
     * Serialization identity for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Active frames captured before execution state unwound.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final List<QueryFrame> frames;

    /**
     * Creates a stackless immutable query exception.
     *
     * @param message the actionable bounded message
     * @param cause the optional underlying failure
     * @param frames the outermost-first active frame snapshot
     * @throws NullPointerException if {@code message}, {@code frames} or an element is {@code null}
     */
    protected QueryException(@NotNull final String message, @Nullable final Throwable cause,
                             @NotNull final List<QueryFrame> frames) {
        super(Objects.requireNonNull(message, "message"), cause, false, false);
        this.frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
    }

    /**
     * Returns active frames captured before slots were reverted.
     *
     * @return an unmodifiable outermost-first frame list
     */
    @NotNull
    public final @Unmodifiable List<QueryFrame> frames() {
        return this.frames;
    }
}
