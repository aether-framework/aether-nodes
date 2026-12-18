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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.Bindings;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Replays a winning matcher's shared event tail into immutable coordinate-indexed captures and repetition counts.
 *
 * <p>Static sequence ids distinguish nested repetition sites. Counts are keyed by the outer coordinate prefix,
 * preserving empty inner repetitions and trailing outer iterations even when they produce no capture for a deeper
 * binder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MatchBindings implements Bindings {

    /**
     * Stores names in binder pre-order.
     */
    @NotNull
    private final @Unmodifiable List<String> names;

    /**
     * Stores binder metadata and captures by name.
     */
    @NotNull
    private final Map<String, BinderData> binders;

    /**
     * Stores repetition counts by static sequence id and outer coordinate prefix.
     */
    @NotNull
    private final Map<Integer, Map<CoordinateKey, Integer>> counts;

    /**
     * Captures completed replay state.
     *
     * @param names binder names in pre-order
     * @param binders binder metadata and captures
     * @param counts sequence counts
     */
    private MatchBindings(@NotNull final List<String> names,
            @NotNull final Map<String, BinderData> binders,
            @NotNull final Map<Integer, Map<CoordinateKey, Integer>> counts) {
        this.names = List.copyOf(names);
        this.binders = Map.copyOf(binders);
        final Map<Integer, Map<CoordinateKey, Integer>> frozenCounts = new HashMap<>();
        for (final Map.Entry<Integer, Map<CoordinateKey, Integer>> entry : counts.entrySet()) {
            frozenCounts.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        this.counts = Map.copyOf(frozenCounts);
    }

    /**
     * Replays one winning event tail in chronological order.
     *
     * @param compiled the compiled rule with binder metadata
     * @param tail the reverse chronological event tail, or {@code null}
     * @param tokens the matched token input
     * @return immutable bindings
     * @throws IllegalStateException if the winning event stream disagrees with compiled binder metadata
     */
    @NotNull
    static MatchBindings from(@NotNull final CompiledRule compiled,
            @Nullable final Matcher.Event tail,
            @NotNull final TokenInput tokens) {
        final List<String> names = new ArrayList<>(compiled.binderCount());
        final Map<String, BinderData> binders = new HashMap<>();
        final BinderData[] bindersById = new BinderData[compiled.binderCount()];
        for (int binder = 0; binder < compiled.binderCount(); binder++) {
            final String name = compiled.binderName(binder);
            final int depth = compiled.binderDepth(binder);
            final int[] sequences = new int[depth];
            for (int level = 0; level < depth; level++) {
                sequences[level] = compiled.binderSequence(binder, level);
            }
            final BinderData data = new BinderData(sequences);
            names.add(name);
            binders.put(name, data);
            bindersById[binder] = data;
        }
        final Map<Integer, Map<CoordinateKey, Integer>> counts = new HashMap<>();
        final ArrayDeque<Matcher.Event> chronological = new ArrayDeque<>();
        Matcher.Event event = tail;
        while (event != null) {
            chronological.push(event);
            event = event.previous();
        }
        final ArrayDeque<SequenceFrame> active = new ArrayDeque<>();
        while (!chronological.isEmpty()) {
            final Matcher.Event current = chronological.pop();
            if (current.kind() == Matcher.EVENT_SEQUENCE_START) {
                active.push(new SequenceFrame(current.id()));
            } else if (current.kind() == Matcher.EVENT_SEQUENCE_NEXT) {
                final SequenceFrame frame = requireSequence(active, current.id());
                frame.iteration++;
            } else if (current.kind() == Matcher.EVENT_SEQUENCE_END) {
                final SequenceFrame frame = requireSequence(active, current.id());
                active.pop();
                final CoordinateKey prefix = new CoordinateKey(coordinates(active));
                counts.computeIfAbsent(frame.sequence, _ -> new HashMap<>())
                        .put(prefix, frame.iteration + 1);
            } else {
                final BinderData binder = binderById(bindersById, current.id());
                final int[] coordinate = coordinates(active);
                if (coordinate.length != binder.depth) {
                    throw new IllegalStateException("binding event depth " + coordinate.length
                            + " differs from declared depth " + binder.depth);
                }
                binder.captures.put(
                        new CoordinateKey(coordinate),
                        TokenSlice.of(tokens, current.start(), current.end()));
            }
        }
        if (!active.isEmpty()) {
            throw new IllegalStateException("winning matcher events leave a repetition open");
        }
        return new MatchBindings(names, binders, counts);
    }

    /**
     * Finds binder data by its dense compiled id in constant time.
     *
     * @param binders binder data indexed by compiled id
     * @param id the binder id
     * @return the matching binder data
     * @throws IllegalStateException if metadata is inconsistent
     */
    @NotNull
    private static BinderData binderById(@NotNull final BinderData @NotNull [] binders,
            final int id) {
        if (id < 0 || id >= binders.length || binders[id] == null) {
            throw new IllegalStateException("unknown binding event id " + id);
        }
        return binders[id];
    }

    /**
     * Requires the active innermost repetition to match an event's static sequence id.
     *
     * @param active the active sequence stack
     * @param sequence the expected sequence id
     * @return the active frame
     * @throws IllegalStateException if event nesting is inconsistent
     */
    @NotNull
    private static SequenceFrame requireSequence(@NotNull final ArrayDeque<SequenceFrame> active,
            final int sequence) {
        if (active.isEmpty() || active.peek().sequence != sequence) {
            throw new IllegalStateException("inconsistent repetition event for sequence " + sequence);
        }
        return active.peek();
    }

    /**
     * Snapshots active iteration coordinates from outermost to innermost.
     *
     * @param active the innermost-first frame stack
     * @return a fresh coordinate array
     */
    private static int @NotNull [] coordinates(@NotNull final ArrayDeque<SequenceFrame> active) {
        final int[] result = new int[active.size()];
        int index = 0;
        final java.util.Iterator<SequenceFrame> iterator = active.descendingIterator();
        while (iterator.hasNext()) {
            result[index++] = iterator.next().iteration;
        }
        return result;
    }

    /**
     * Returns names in matcher pre-order.
     *
     * @return the immutable name list
     */
    @NotNull
    @Override
    public @Unmodifiable List<String> names() {
        return this.names;
    }

    /**
     * Returns the repetition depth of a known name.
     *
     * @param name the name to query
     * @return the binder depth, or {@code -1}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Override
    public int depth(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final BinderData binder = this.binders.get(name);
        return binder == null ? -1 : binder.depth;
    }

    /**
     * Returns the repetition count at the next level after a coordinate prefix.
     *
     * @param name the known binder name
     * @param repetition the shorter coordinate prefix
     * @return the next-level count, or {@code 0} for an out-of-range prefix
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is unknown or the prefix length is not less than its depth
     */
    @Override
    public int count(@NotNull final String name, final int @NotNull ... repetition) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(repetition, "repetition");
        final BinderData binder = this.requireBinder(name);
        if (repetition.length >= binder.depth) {
            throw new IllegalArgumentException(
                    "count coordinates for " + name + " need fewer than " + binder.depth + " entries");
        }
        if (!this.validPrefix(binder, repetition)) {
            return 0;
        }
        final int sequence = binder.sequenceAt(repetition.length);
        final Map<CoordinateKey, Integer> sequenceCounts = this.counts.get(sequence);
        if (sequenceCounts == null) {
            return 0;
        }
        return sequenceCounts.getOrDefault(new CoordinateKey(repetition), 0);
    }

    /**
     * Returns one capture at full repetition coordinates.
     *
     * @param name the known binder name
     * @param repetition full outer-to-inner coordinates
     * @return the capture, or {@code null} for an out-of-range coordinate
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is unknown or coordinate arity differs from its depth
     */
    @Nullable
    @Override
    public TokenSlice get(@NotNull final String name, final int @NotNull ... repetition) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(repetition, "repetition");
        final BinderData binder = this.requireBinder(name);
        if (repetition.length != binder.depth) {
            throw new IllegalArgumentException(
                    "capture coordinates for " + name + " need exactly " + binder.depth + " entries");
        }
        if (!this.validPrefix(binder, repetition)) {
            return null;
        }
        return binder.captures.get(new CoordinateKey(repetition));
    }

    /**
     * Validates every supplied coordinate against the corresponding static sequence count.
     *
     * @param binder the binder metadata
     * @param coordinates the coordinate prefix or full coordinates
     * @return {@code true} when every coordinate is in range
     */
    private boolean validPrefix(@NotNull final BinderData binder,
            @NotNull final int @NotNull [] coordinates) {
        for (int level = 0; level < coordinates.length; level++) {
            final int coordinate = coordinates[level];
            if (coordinate < 0) {
                return false;
            }
            final int sequence = binder.sequenceAt(level);
            final Map<CoordinateKey, Integer> sequenceCounts = this.counts.get(sequence);
            final int[] prefix = Arrays.copyOf(coordinates, level);
            final int count = sequenceCounts == null
                    ? 0
                    : sequenceCounts.getOrDefault(new CoordinateKey(prefix), 0);
            if (coordinate >= count) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns binder data or rejects an unknown name.
     *
     * @param name the queried name
     * @return matching binder data
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    private BinderData requireBinder(@NotNull final String name) {
        final BinderData binder = this.binders.get(name);
        if (binder == null) {
            throw new IllegalArgumentException("unknown metavariable " + name);
        }
        return binder;
    }

    /**
     * Returns a bounded binder-count summary.
     *
     * @return the number of binder names
     */
    @NotNull
    @Override
    public String toString() {
        return "Bindings[" + this.names.size() + " names]";
    }

    /**
     * Stores one binder's depth, static sequence path, and coordinate-indexed captures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BinderData {

        /**
         * Stores the repetition depth.
         */
        private final int depth;

        /**
         * Stores the static sequence ids from outermost to innermost.
         */
        private final int @NotNull [] sequences;

        /**
         * Stores captures by complete coordinate.
         */
        @NotNull
        private final Map<CoordinateKey, TokenSlice> captures = new HashMap<>();

        /**
         * Creates binder metadata.
         *
         * @param sequences the static outer-to-inner sequence ids
         */
        private BinderData(@NotNull final int @NotNull [] sequences) {
            this.depth = sequences.length;
            this.sequences = sequences.clone();
        }

        /**
         * Returns one enclosing static sequence id.
         *
         * @param level the outer-to-inner repetition level
         * @return the sequence id
         */
        private int sequenceAt(final int level) {
            return this.sequences[level];
        }
    }

    /**
     * Stores the active iteration of one static repetition site during event replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SequenceFrame {

        /**
         * Stores the static sequence id.
         */
        private final int sequence;

        /**
         * Stores the zero-based active iteration.
         */
        private int iteration;

        /**
         * Starts the first iteration of one sequence occurrence.
         *
         * @param sequence the static sequence id
         */
        private SequenceFrame(final int sequence) {
            this.sequence = sequence;
        }
    }

    /**
     * Provides value equality for an immutable coordinate array used only as a map key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CoordinateKey {

        /**
         * Stores the immutable coordinate values.
         */
        private final int @NotNull [] values;

        /**
         * Stores the precomputed deterministic array hash.
         */
        private final int hash;

        /**
         * Snapshots coordinate values.
         *
         * @param values the coordinates
         */
        private CoordinateKey(@NotNull final int @NotNull [] values) {
            this.values = values.clone();
            this.hash = Arrays.hashCode(this.values);
        }

        /**
         * Compares coordinate values.
         *
         * @param other the candidate key
         * @return {@code true} when both arrays contain equal coordinates
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || other instanceof CoordinateKey that
                    && Arrays.equals(this.values, that.values);
        }

        /**
         * Returns the precomputed coordinate hash.
         *
         * @return the deterministic array hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
    }
}
