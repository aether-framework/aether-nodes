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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.CommentMarker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Computes per-comment minimum and maximum emissions over independent if-break choices.
 *
 * <p>Ordinary document containers add directly to their current scope. Only if-break branches need a sparse scope,
 * which is merged into the enclosing scope once both branches finish. Completed if-break identities are cached, so a
 * shared if-break DAG does not expand into its occurrence tree while ordinary nesting does not retain duplicate marker
 * summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EmissionCount {

    /**
     * Prevents instantiation of the verification engine.
     *
     * @throws AssertionError always
     */
    private EmissionCount() {
        throw new AssertionError("no instances");
    }

    /**
     * Scans document occurrences and merges counts only through enclosing if-break scopes.
     *
     * @param doc the document root to scan
     * @param indexes identity mapping from this map's comments to output slots
     * @param cadence the already-started cancellation cadence
     * @return minimum and maximum arrays indexed like {@link CommentMap#all()}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Counts scan(@NotNull final Doc doc,
                       @NotNull final IdentityHashMap<PlacedComment, Integer> indexes,
                       @NotNull final CancellationCadence cadence) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(indexes, "indexes");
        Objects.requireNonNull(cadence, "cadence");
        final IdentityHashMap<Doc.IfBreak, Summary> ifBreakSummaries = new IdentityHashMap<>();
        final Summary output = Summary.empty();
        final ArrayDeque<Work> work = new ArrayDeque<>();
        work.push(new Visit(doc, output));

        while (!work.isEmpty()) {
            final Work item = work.pop();
            cadence.step();
            switch (item) {
                case final Visit visit -> visit(visit, indexes, ifBreakSummaries, work, cadence);
                case final CompleteIfBreak complete -> completeIfBreak(complete, ifBreakSummaries, cadence);
            }
        }

        final long[] minimum = new long[indexes.size()];
        final long[] maximum = new long[indexes.size()];
        output.copyTo(minimum, maximum, cadence);
        return new Counts(minimum, maximum);
    }

    /**
     * Visits one document occurrence in its current count scope.
     *
     * @param visit the document occurrence and receiving scope
     * @param indexes identity mapping from comments to output slots
     * @param ifBreakSummaries completed summaries by if-break identity
     * @param work the explicit traversal stack
     * @param cadence the shared cancellation cadence
     */
    private static void visit(@NotNull final Visit visit,
                              @NotNull final IdentityHashMap<PlacedComment, Integer> indexes,
                              @NotNull final IdentityHashMap<Doc.IfBreak, Summary> ifBreakSummaries,
                              @NotNull final ArrayDeque<Work> work,
                              @NotNull final CancellationCadence cadence) {
        final Doc doc = visit.doc();
        final Summary scope = visit.scope();
        switch (doc) {
            case final Doc.Annotated annotated -> {
                if (annotated.annotation() instanceof CommentMarker marker) {
                    final Integer index = indexes.get(marker.comment());
                    if (index != null) {
                        scope.add(index, 1L, 1L);
                    }
                }
                work.push(new Visit(annotated.contents(), scope));
            }
            case final Doc.Concat concat -> scheduleParts(concat.parts(), scope, work);
            case final Doc.Fill fill -> scheduleParts(fill.parts(), scope, work);
            case final Doc.Group group -> work.push(new Visit(group.contents(), scope));
            case final Doc.Indent indent -> work.push(new Visit(indent.contents(), scope));
            case final Doc.Align align -> work.push(new Visit(align.contents(), scope));
            case final Doc.LineSuffix suffix -> work.push(new Visit(suffix.contents(), scope));
            case final Doc.IfBreak ifBreak -> visitIfBreak(ifBreak, scope, ifBreakSummaries, work, cadence);
            case final Doc.Text _, final Doc.Line _, final Doc.LineSuffixBoundary _, final Doc.BreakParent _ -> {
                // Leaves do not emit comment markers.
            }
        }
    }

    /**
     * Schedules each concatenated part in the receiving scope.
     *
     * @param parts ordered document parts
     * @param scope the scope receiving every part's counts
     * @param work the explicit traversal stack
     */
    private static void scheduleParts(@NotNull final Iterable<Doc> parts, @NotNull final Summary scope,
                                      @NotNull final ArrayDeque<Work> work) {
        for (final Doc part : parts) {
            work.push(new Visit(part, scope));
        }
    }

    /**
     * Reuses a completed if-break summary or schedules its two isolated branch scopes.
     *
     * @param ifBreak the conditional document occurrence
     * @param scope the enclosing receiving scope
     * @param ifBreakSummaries completed summaries by if-break identity
     * @param work the explicit traversal stack
     * @param cadence the shared cancellation cadence
     */
    private static void visitIfBreak(@NotNull final Doc.IfBreak ifBreak, @NotNull final Summary scope,
                                     @NotNull final IdentityHashMap<Doc.IfBreak, Summary> ifBreakSummaries,
                                     @NotNull final ArrayDeque<Work> work,
                                     @NotNull final CancellationCadence cadence) {
        final Summary cached = ifBreakSummaries.get(ifBreak);
        if (cached != null) {
            scope.add(cached, cadence);
            return;
        }
        final Summary breakScope = Summary.empty();
        final Summary flatScope = Summary.empty();
        work.push(new CompleteIfBreak(ifBreak, scope, breakScope, flatScope));
        work.push(new Visit(ifBreak.breakContents(), breakScope));
        work.push(new Visit(ifBreak.flatContents(), flatScope));
    }

    /**
     * Chooses the completed branch range, retains it for shared occurrences, and adds it to the enclosing scope.
     *
     * @param complete the pending if-break merge
     * @param ifBreakSummaries completed summaries by if-break identity
     * @param cadence the shared cancellation cadence
     */
    private static void completeIfBreak(@NotNull final CompleteIfBreak complete,
                                        @NotNull final IdentityHashMap<Doc.IfBreak, Summary> ifBreakSummaries,
                                        @NotNull final CancellationCadence cadence) {
        final Summary summary = Summary.choose(complete.breakScope(), complete.flatScope(), cadence);
        ifBreakSummaries.put(complete.doc(), summary);
        complete.scope().add(summary, cadence);
    }

    /**
     * Adds positive counts while saturating at the largest representable value.
     *
     * @param left the accumulated count
     * @param right the added count
     * @return the exact sum or {@link Long#MAX_VALUE} on overflow
     */
    private static long saturatedAdd(final long left, final long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    /**
     * Carries output arrays indexed by placed-comment document order.
     *
     * @param minimum minimum emissions over all independent branch choices
     * @param maximum maximum emissions over all independent branch choices
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Counts(@NotNull long[] minimum, @NotNull long[] maximum) {

        /**
         * Rejects missing count arrays.
         *
         * @throws NullPointerException if either array is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Counts {
            Objects.requireNonNull(minimum, "minimum");
            Objects.requireNonNull(maximum, "maximum");
        }
    }

    /**
     * Marks one pending visit or if-break merge without recursive control flow.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Work permits Visit, CompleteIfBreak {
    }

    /**
     * Visits one document occurrence and adds its counts to one scope.
     *
     * @param doc the document occurrence
     * @param scope the count scope receiving its emissions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Visit(@NotNull Doc doc, @NotNull Summary scope) implements Work {

        /**
         * Rejects missing visit components.
         *
         * @throws NullPointerException if either component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Visit {
            Objects.requireNonNull(doc, "doc");
            Objects.requireNonNull(scope, "scope");
        }
    }

    /**
     * Merges two if-break branch scopes after their visits finish.
     *
     * @param doc the conditional document
     * @param scope the enclosing receiving scope
     * @param breakScope counts for the break branch
     * @param flatScope counts for the flat branch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CompleteIfBreak(@NotNull Doc.IfBreak doc, @NotNull Summary scope, @NotNull Summary breakScope,
                                   @NotNull Summary flatScope) implements Work {

        /**
         * Rejects missing merge components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CompleteIfBreak {
            Objects.requireNonNull(doc, "doc");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(breakScope, "breakScope");
            Objects.requireNonNull(flatScope, "flatScope");
        }
    }

    /**
     * Stores one sparse count scope.
     *
     * <p>A scope exists for the root or one if-break branch. Ordinary containers share their enclosing scope, avoiding
     * a complete copy for every layer of annotation or concatenation nesting.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Summary {

        /**
         * Sparse count pairs by placed-comment index.
         */
        @NotNull
        private final HashMap<Integer, long[]> entries;

        /**
         * Creates an empty mutable count scope.
         */
        private Summary() {
            this.entries = new HashMap<>();
        }

        /**
         * Creates an empty count scope.
         *
         * @return a new mutable sparse scope
         */
        @NotNull
        static Summary empty() {
            return new Summary();
        }

        /**
         * Adds all count pairs from one completed if-break occurrence.
         *
         * @param addition the completed if-break summary
         * @param cadence the shared cancellation cadence
         */
        void add(@NotNull final Summary addition, @NotNull final CancellationCadence cadence) {
            for (final Map.Entry<Integer, long[]> entry : addition.entries.entrySet()) {
                cadence.step();
                final long[] pair = entry.getValue();
                this.add(entry.getKey(), pair[0], pair[1]);
            }
        }

        /**
         * Adds one count range to a comment slot.
         *
         * @param index the placed-comment index
         * @param minimum the minimum count to add
         * @param maximum the maximum count to add
         */
        void add(final int index, final long minimum, final long maximum) {
            final long[] pair = this.entries.computeIfAbsent(index, _ -> new long[2]);
            pair[0] = saturatedAdd(pair[0], minimum);
            pair[1] = saturatedAdd(pair[1], maximum);
        }

        /**
         * Combines independent if-break branches into one count-range summary.
         *
         * @param breakSummary the broken-branch summary
         * @param flatSummary the flat-branch summary
         * @param cadence the shared cancellation cadence
         * @return the independent branch-wise count range
         */
        @NotNull
        static Summary choose(@NotNull final Summary breakSummary, @NotNull final Summary flatSummary,
                              @NotNull final CancellationCadence cadence) {
            final Summary result = empty();
            for (final Map.Entry<Integer, long[]> entry : breakSummary.entries.entrySet()) {
                cadence.step();
                final long[] breakPair = entry.getValue();
                final long[] flatPair = flatSummary.find(entry.getKey());
                result.add(entry.getKey(), Math.min(breakPair[0], minimum(flatPair)),
                        Math.max(breakPair[1], maximum(flatPair)));
            }
            for (final Map.Entry<Integer, long[]> entry : flatSummary.entries.entrySet()) {
                cadence.step();
                if (breakSummary.find(entry.getKey()) == null) {
                    final long[] flatPair = entry.getValue();
                    result.add(entry.getKey(), 0L, flatPair[1]);
                }
            }
            return result;
        }

        /**
         * Returns one sparse pair by comment index.
         *
         * @param index the placed-comment index
         * @return the pair, or {@code null} when the scope does not emit that comment
         */
        @Nullable
        private long[] find(final int index) {
            return this.entries.get(index);
        }

        /**
         * Copies sparse pairs into dense output arrays, leaving absent comments at zero.
         *
         * @param minimum destination minimum array
         * @param maximum destination maximum array
         * @param cadence the shared cancellation cadence
         */
        void copyTo(@NotNull final long[] minimum, @NotNull final long[] maximum,
                    @NotNull final CancellationCadence cadence) {
            for (final Map.Entry<Integer, long[]> entry : this.entries.entrySet()) {
                cadence.step();
                final long[] pair = entry.getValue();
                minimum[entry.getKey()] = pair[0];
                maximum[entry.getKey()] = pair[1];
            }
        }

        /**
         * Returns the minimum component of a sparse pair or the absent-branch zero.
         *
         * @param pair the sparse pair, or {@code null}
         * @return zero or its minimum component
         */
        private static long minimum(@Nullable final long[] pair) {
            return pair == null ? 0L : pair[0];
        }

        /**
         * Returns the maximum component of a sparse pair or the absent-branch zero.
         *
         * @param pair the sparse pair, or {@code null}
         * @return zero or its maximum component
         */
        private static long maximum(@Nullable final long[] pair) {
            return pair == null ? 0L : pair[1];
        }
    }
}
