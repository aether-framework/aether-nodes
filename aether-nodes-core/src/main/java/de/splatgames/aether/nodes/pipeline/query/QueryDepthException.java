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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports a query dependency chain that reached the configured nesting limit.
 *
 * <p>Conversion produces {@code AN0512}; a {@code null} source span creates a locationless diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator.Builder#maxDepth(int)
 */
public final class QueryDepthException extends QueryException {

    /**
     * Serialization identity for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Configured nesting limit.
     */
    private final int limit;

    /**
     * Creates one stackless depth exception from a non-empty active stack.
     *
     * @param frames the active outermost-first frame snapshot
     * @param limit the positive configured limit
     */
    private QueryDepthException(@NotNull final List<QueryFrame> frames, final int limit) {
        super(message(frames, limit), null, frames);
        this.limit = limit;
    }

    /**
     * Creates a depth exception from the task's active frames.
     *
     * <p>Incremental query engines use this factory to report the shared failure types; providers and hosts never call
     * it.
     *
     * @param frames the non-empty active frame snapshot
     * @param limit the positive configured limit
     * @return a stackless depth exception
     * @throws NullPointerException if {@code frames} is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty or {@code limit} is not positive
     */
    @NotNull
    @ApiStatus.Internal
    public static QueryDepthException of(@NotNull final List<QueryFrame> frames, final int limit) {
        Objects.requireNonNull(frames, "frames");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("a depth failure requires an active query frame");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        return new QueryDepthException(frames, limit);
    }

    /**
     * Returns the maximum number of simultaneously active query frames.
     *
     * @return the positive configured limit
     */
    @Contract(pure = true)
    public int limit() {
        return this.limit;
    }

    /**
     * Converts the failure to {@code AN0512} at an optional source location.
     *
     * @param primary the requesting source span, or {@code null} for a locationless diagnostic
     * @return a new immutable diagnostic
     */
    @NotNull
    public Diagnostic toDiagnostic(@Nullable final Span primary) {
        return QueryDiagnostics.depth(this.frames().getLast(), this.limit, primary);
    }

    /**
     * Formats the bounded actionable exception message.
     *
     * @param frames the non-empty active frame snapshot
     * @param limit the configured limit
     * @return the exception message
     * @throws NullPointerException if {@code frames} is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty
     */
    @NotNull
    private static String message(@NotNull final List<QueryFrame> frames, final int limit) {
        Objects.requireNonNull(frames, "frames");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("a depth failure requires an active query frame");
        }
        return "query nesting exceeded the limit of " + limit + " while " + frames.getLast().description();
    }
}
