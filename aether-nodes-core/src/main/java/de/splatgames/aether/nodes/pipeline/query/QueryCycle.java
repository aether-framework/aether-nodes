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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Captures the ordered participants of one detected query dependency cycle.
 *
 * <p>{@link #frames()} starts at the frame re-entered by the dependency and follows the active call chain. A self-cycle
 * contains one frame. {@link #normalized()} rotates the same cycle to a canonical member selected from its
 * diagnostic and definition data, allowing a provider to report one diagnostic even when evaluation first enters a
 * distinguishable member. Indistinguishable members retain their detected order rather than using object identity.
 *
 * <h2>Usage</h2>
 * A caller converts a failed cycle to {@code AN0510} at the source location that requested the query:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryCycleReport :
 * final QueryEvaluator evaluator = QueryEvaluator.create();
 * try {
 *     evaluator.get(CYCLIC, "root");
 * } catch (final QueryCycleException exception) {
 *     final QueryCycle cycle = exception.cycle();
 *     if (cycle.isCanonicalMember(cycle.head().query(), cycle.head().key())) {
 *         final Diagnostic diagnostic = cycle.toDiagnostic(SPAN);
 *         assert diagnostic.code() == PipelineCodes.QUERY_CYCLE;
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Rendering</h2>
 * Rendering lists the first requirement and each transitive requirement, closing by naming the head again. Reports
 * longer than 64 frames retain the first 32 and final 31 frames with one elision line, so output remains bounded.
 *
 * <h2>Thread safety</h2>
 * Cycles and their lists are immutable and thread-safe when frame keys are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryCycleException
 */
public final class QueryCycle {

    /**
     * Largest cycle rendered without an elision.
     */
    private static final int RENDER_LIMIT = 64;

    /**
     * Head-first participant order.
     */
    @NotNull
    private final List<QueryFrame> frames;

    /**
     * Canonical cyclic rotation cached at construction.
     */
    @NotNull
    private final List<QueryFrame> normalized;

    /**
     * Creates an immutable non-empty cycle from active participant frames.
     *
     * @param frames the head-first participant sequence
     * @throws NullPointerException if {@code frames} or an element is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty
     */
    QueryCycle(@NotNull final List<QueryFrame> frames) {
        Objects.requireNonNull(frames, "frames");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("a query cycle must contain at least one frame");
        }
        this.frames = List.copyOf(frames);
        this.normalized = normalize(this.frames);
    }

    /**
     * Creates an immutable cycle from head-first participant frames.
     *
     * <p>Incremental query engines use this factory to report the shared failure types; providers and hosts never call
     * it.
     *
     * @param frames the non-empty head-first participant sequence
     * @return a new immutable query cycle
     * @throws NullPointerException if {@code frames} or an element is {@code null}
     * @throws IllegalArgumentException if {@code frames} is empty
     */
    @NotNull
    @ApiStatus.Internal
    @Contract("_ -> new")
    public static QueryCycle of(@NotNull final List<QueryFrame> frames) {
        return new QueryCycle(frames);
    }

    /**
     * Returns participants from the re-entered head through the active call chain.
     *
     * @return an unmodifiable non-empty head-first list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<QueryFrame> frames() {
        return this.frames;
    }

    /**
     * Returns the frame whose running slot was re-entered.
     *
     * @return the first participant frame
     */
    @NotNull
    @Contract(pure = true)
    public QueryFrame head() {
        return this.frames.getFirst();
    }

    /**
     * Returns the rotation selected by description, query name, complete key text and definition index.
     *
     * <p>Members that remain equal after those comparisons retain their detected order instead of being ordered by
     * object identity.
     *
     * @return an unmodifiable list containing the same frames in canonical cyclic order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<QueryFrame> normalized() {
        return this.normalized;
    }

    /**
     * Reports whether a definition and key identify the canonical cycle member.
     *
     * @param query the identity-addressed definition to test
     * @param key the structural key to test
     * @return {@code true} only for the first frame of {@link #normalized()}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public boolean isCanonicalMember(@NotNull final QueryDef<?, ?> query, @NotNull final Object key) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(key, "key");
        final QueryFrame canonical = this.normalized.getFirst();
        return canonical.query() == query && canonical.key().equals(key);
    }

    /**
     * Renders the bounded human-readable dependency chain.
     *
     * @return lines joined by {@code '\n'} with no trailing newline
     */
    @NotNull
    public String render() {
        final StringBuilder result = new StringBuilder();
        result.append("cycle detected while ").append(this.head().description());
        appendRequirements(result, this.frames, "  which requires ");
        result.append('\n').append("  which again requires ").append(this.head().description());
        return result.toString();
    }

    /**
     * Converts the cycle to an {@code AN0510} error at the requesting source location.
     *
     * @param primary the primary source span that initiated the query
     * @return a new immutable diagnostic with the bounded requirement chain as notes
     * @throws NullPointerException if {@code primary} is {@code null}
     */
    @NotNull
    public Diagnostic toDiagnostic(@NotNull final Span primary) {
        return QueryDiagnostics.cycle(this, Objects.requireNonNull(primary, "primary"));
    }

    /**
     * Returns the same bounded text as {@link #render()}.
     *
     * @return the human-readable cycle report
     */
    @NotNull
    @Override
    public String toString() {
        return this.render();
    }

    /**
     * Rotates a non-empty cycle to its least diagnostic-facing member.
     *
     * @param frames the immutable head-first frame sequence
     * @return an immutable canonical rotation
     */
    @NotNull
    private static List<QueryFrame> normalize(@NotNull final List<QueryFrame> frames) {
        int minimum = 0;
        for (int index = 1; index < frames.size(); index++) {
            final QueryFrame candidate = frames.get(index);
            final QueryFrame current = frames.get(minimum);
            if (compareCanonicalMembers(candidate, current) < 0) {
                minimum = index;
            }
        }
        if (minimum == 0) {
            return frames;
        }
        final ArrayList<QueryFrame> result = new ArrayList<>(frames.size());
        for (int offset = 0; offset < frames.size(); offset++) {
            result.add(frames.get((minimum + offset) % frames.size()));
        }
        return List.copyOf(result);
    }

    /**
     * Compares two candidate starts without relying on object identity.
     *
     * <p>The bounded description and query name are the primary diagnostic-facing order. Complete key text repairs
     * ties introduced by bounded or custom descriptions. The definition index distinguishes distinct definitions.
     * Members that remain indistinguishable retain their supplied order rather than depending on object identity.
     *
     * @param candidate the frame being considered as a canonical start
     * @param current the best start found so far
     * @return a negative value when {@code candidate} precedes {@code current}, zero when indistinguishable, or a
     *         positive value otherwise
     */
    private static int compareCanonicalMembers(@NotNull final QueryFrame candidate,
                                               @NotNull final QueryFrame current) {
        int comparison = candidate.description().compareTo(current.description());
        if (comparison != 0) {
            return comparison;
        }
        comparison = candidate.query().name().compareTo(current.query().name());
        if (comparison != 0) {
            return comparison;
        }
        comparison = completeKeyText(candidate).compareTo(completeKeyText(current));
        if (comparison != 0) {
            return comparison;
        }
        comparison = Integer.compare(candidate.query().index(), current.query().index());
        if (comparison != 0) {
            return comparison;
        }
        return 0;
    }

    /**
     * Returns a null-safe complete rendering for a frame key used only to break diagnostic-order ties.
     *
     * @param frame the frame whose key is rendered
     * @return the complete key text, or {@code "?"} for a non-conforming null rendering
     */
    @NotNull
    private static String completeKeyText(@NotNull final QueryFrame frame) {
        final String text = frame.key().toString();
        return text == null ? "?" : text;
    }

    /**
     * Appends requirement lines using the shared 64-frame elision rule.
     *
     * @param target the target text builder
     * @param frames the non-empty participant list
     * @param prefix the line prefix for each retained requirement
     */
    static void appendRequirements(@NotNull final StringBuilder target,
                                   @NotNull final List<QueryFrame> frames,
                                   @NotNull final String prefix) {
        if (frames.size() <= RENDER_LIMIT) {
            for (int index = 1; index < frames.size(); index++) {
                target.append('\n').append(prefix).append(frames.get(index).description());
            }
            return;
        }
        for (int index = 1; index < 32; index++) {
            target.append('\n').append(prefix).append(frames.get(index).description());
        }
        target.append('\n').append("  ... ").append(frames.size() - 63).append(" more");
        for (int index = frames.size() - 31; index < frames.size(); index++) {
            target.append('\n').append(prefix).append(frames.get(index).description());
        }
    }
}
