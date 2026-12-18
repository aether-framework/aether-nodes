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
 * Reports a provider that threw unexpectedly or violated its non-null result contract.
 *
 * <p>The cause is always non-null. A provider that returns {@code null} receives a synthesized
 * {@link NullPointerException}. Conversion produces {@code AN0513}; a {@code null} source span creates a locationless
 * diagnostic. Failed computations are never memoized.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryFunction
 */
public final class QueryFailedException extends QueryException {

    /**
     * Serialization identity for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates one stackless provider failure.
     *
     * @param frames the non-empty active outermost-first frame snapshot
     * @param cause the non-null provider failure
     */
    private QueryFailedException(@NotNull final List<QueryFrame> frames, @NotNull final Throwable cause) {
        super(message(frames, cause), cause, frames);
    }

    /**
     * Creates a provider failure before its frame unwinds.
     *
     * <p>Incremental query engines use this factory to report the shared failure types; providers and hosts never call
     * it.
     *
     * @param frames the non-empty active frame snapshot
     * @param cause the non-null provider failure
     * @return a stackless provider failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty
     */
    @NotNull
    @ApiStatus.Internal
    public static QueryFailedException of(@NotNull final List<QueryFrame> frames,
                                          @NotNull final Throwable cause) {
        Objects.requireNonNull(frames, "frames");
        Objects.requireNonNull(cause, "cause");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("a query failure requires an active query frame");
        }
        return new QueryFailedException(frames, cause);
    }

    /**
     * Returns the innermost frame whose provider failed.
     *
     * @return the last element of {@link #frames()}
     */
    @NotNull
    @Contract(pure = true)
    public QueryFrame failedFrame() {
        return this.frames().getLast();
    }

    /**
     * Returns the non-null provider failure or synthesized null-result failure.
     *
     * @return the non-null cause supplied at construction
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public synchronized Throwable getCause() {
        return Objects.requireNonNull(super.getCause(), "cause");
    }

    /**
     * Converts the failure to {@code AN0513} at an optional source location.
     *
     * @param primary the requesting source span, or {@code null} for a locationless diagnostic
     * @return a new immutable diagnostic
     */
    @NotNull
    public Diagnostic toDiagnostic(@Nullable final Span primary) {
        return QueryDiagnostics.failed(this.failedFrame(), this.getCause(), primary);
    }

    /**
     * Formats the bounded actionable exception message.
     *
     * @param frames the non-empty active frame snapshot
     * @param cause the non-null provider failure
     * @return the exception message
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty
     */
    @NotNull
    private static String message(@NotNull final List<QueryFrame> frames, @NotNull final Throwable cause) {
        Objects.requireNonNull(frames, "frames");
        Objects.requireNonNull(cause, "cause");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("a query failure requires an active query frame");
        }
        final QueryFrame failed = frames.getLast();
        return "query " + failed.description() + " threw " + cause.getClass().getName()
                + ": " + QueryDiagnostics.messageOf(cause);
    }
}
