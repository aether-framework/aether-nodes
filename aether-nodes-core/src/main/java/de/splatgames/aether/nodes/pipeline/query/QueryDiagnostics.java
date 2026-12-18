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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Builds query diagnostics without coupling public exception types to argument-array details.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QueryDiagnostics {

    /**
     * Maximum cycle length rendered without elision.
     */
    private static final int CYCLE_RENDER_LIMIT = 64;

    /**
     * Prevents construction of the stateless diagnostic factory.
     */
    private QueryDiagnostics() {
    }

    /**
     * Builds {@code AN0510} with one note per retained dependency edge.
     *
     * @param cycle the detected cycle
     * @param primary the requesting source location
     * @return a new immutable diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic cycle(@NotNull final QueryCycle cycle, @NotNull final Span primary) {
        Objects.requireNonNull(cycle, "cycle");
        Objects.requireNonNull(primary, "primary");
        final Diagnostic.Builder builder = Diagnostic.builder(
                PipelineCodes.QUERY_CYCLE,
                PipelineCodes.QUERY_CYCLE.template().bind(
                        Arg.text("description", cycle.head().description())))
                .label(Label.primary(primary));
        final List<QueryFrame> frames = cycle.frames();
        if (frames.size() <= CYCLE_RENDER_LIMIT) {
            for (int index = 1; index < frames.size(); index++) {
                builder.note("which requires " + frames.get(index).description());
            }
        } else {
            for (int index = 1; index < 32; index++) {
                builder.note("which requires " + frames.get(index).description());
            }
            builder.note("... " + (frames.size() - 63) + " more");
            for (int index = frames.size() - 31; index < frames.size(); index++) {
                builder.note("which requires " + frames.get(index).description());
            }
        }
        builder.note("which again requires " + cycle.head().description());
        return builder.build();
    }

    /**
     * Builds {@code AN0511} for a fixpoint iteration limit.
     *
     * @param cycle the non-converging cycle
     * @param iterations the configured positive limit
     * @param primary the requesting source location
     * @return a new immutable diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static Diagnostic fixpointLimit(@NotNull final QueryCycle cycle, final int iterations,
                                    @NotNull final Span primary) {
        Objects.requireNonNull(cycle, "cycle");
        Objects.requireNonNull(primary, "primary");
        return Diagnostic.builder(
                        PipelineCodes.QUERY_FIXPOINT_LIMIT,
                        PipelineCodes.QUERY_FIXPOINT_LIMIT.template().bind(
                                Arg.code("query", cycle.head().query().name()),
                                Arg.number("iterations", iterations)))
                .label(Label.primary(primary))
                .build();
    }

    /**
     * Builds {@code AN0512} with an optional source location.
     *
     * @param frame the innermost retained frame
     * @param limit the configured nesting limit
     * @param primary the requesting source location, or {@code null}
     * @return a new immutable diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic depth(@NotNull final QueryFrame frame, final int limit, @Nullable final Span primary) {
        Objects.requireNonNull(frame, "frame");
        final Diagnostic.Builder builder = Diagnostic.builder(
                PipelineCodes.QUERY_DEPTH_EXCEEDED,
                PipelineCodes.QUERY_DEPTH_EXCEEDED.template().bind(
                        Arg.number("limit", limit),
                        Arg.text("description", frame.description())));
        if (primary != null) {
            builder.label(Label.primary(primary));
        }
        return builder.build();
    }

    /**
     * Builds {@code AN0513} with an optional source location.
     *
     * @param frame the provider invocation that failed
     * @param failure the non-null provider failure
     * @param primary the requesting source location, or {@code null}
     * @return a new immutable diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure,
                             @Nullable final Span primary) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(failure, "failure");
        final Diagnostic.Builder builder = Diagnostic.builder(
                PipelineCodes.QUERY_FAILED,
                PipelineCodes.QUERY_FAILED.template().bind(
                        Arg.code("query", frame.description()),
                        Arg.code("exception", failure.getClass().getName()),
                        Arg.text("message", messageOf(failure))));
        if (primary != null) {
            builder.label(Label.primary(primary));
        }
        return builder.build();
    }

    /**
     * Returns a non-null throwable message for diagnostics and exception text.
     *
     * @param failure the throwable to summarize
     * @return its message, or {@code "no message"} when absent
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String messageOf(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        final String message = failure.getMessage();
        return message == null ? "no message" : message;
    }
}
