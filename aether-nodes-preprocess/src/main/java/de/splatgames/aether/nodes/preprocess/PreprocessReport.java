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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Summarizes metadata and resource use observed during one preprocessing run.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=preprocessReport :
 * final PreprocessReport report = PreprocessReport.builder()
 *         .addInactiveRange(Span.of(0, 10, 12))
 *         .addInactiveRange(Span.of(0, 2, 4))
 *         .addInclude(new IncludeEdge(
 *                 Span.of(0, 0, 1),
 *                 "common.conf",
 *                 ResourceId.parse("mem:/common.conf"),
 *                 SourceId.of(1),
 *                 IncludeEdgeKind.ENTERED))
 *         .build();
 * return report.inactiveRanges().toString();
 * }
 * <!-- @formatter:on -->
 *
 * Engines populate a report through {@link #builder()}. Tooling reads inactive ranges to grey out skipped source,
 * inspects directives in processing order, and presents include edges in processing order. Inactive ranges are sorted
 * stably by source-unit index, start, and end; {@link #inactiveRanges(SourceId)} locates one unit's contiguous slice in
 * logarithmic time.
 *
 * <h2>Contract</h2>
 * A budget-exhausted report always carries an error proof. Steps and output size are non-negative. Output size means
 * tokens for token preprocessing and UTF-16 characters for text preprocessing. Returned collections are immutable.
 * Equality is structural; two non-null error proofs compare equal under the proof type's contract.
 *
 * <h2>Thread safety</h2>
 * Reports are immutable and thread-safe. Builders are mutable, reusable, and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 */
public final class PreprocessReport {

    /**
     * Stores source ranges sorted by unit index, start, and end.
     */
    @NotNull
    private final List<Span> inactiveRanges;

    /**
     * Stores recognized directives in processing order.
     */
    @NotNull
    private final List<DirectiveOccurrence> directives;

    /**
     * Stores observed include outcomes in processing order.
     */
    @NotNull
    private final List<IncludeEdge> includes;

    /**
     * Records whether preprocessing stopped because a finite budget was exhausted.
     */
    private final boolean budgetExhausted;

    /**
     * Stores the optional proof that at least one error was reported.
     */
    @Nullable
    private final ErrorReported errorProof;

    /**
     * Stores the charged preprocessing-step count.
     */
    private final long steps;

    /**
     * Stores the final token or character count.
     */
    private final long outputSize;

    /**
     * Creates an immutable report from already-copied builder state.
     *
     * @param inactiveRanges ranges sorted by source unit and offsets
     * @param directives directives in insertion order
     * @param includes include edges in insertion order
     * @param budgetExhausted whether a budget was exhausted
     * @param errorProof the optional reported-error proof
     * @param steps the non-negative charged step count
     * @param outputSize the non-negative final output count
     */
    private PreprocessReport(@NotNull final List<Span> inactiveRanges,
            @NotNull final List<DirectiveOccurrence> directives,
            @NotNull final List<IncludeEdge> includes,
            final boolean budgetExhausted,
            @Nullable final ErrorReported errorProof,
            final long steps,
            final long outputSize) {
        this.inactiveRanges = inactiveRanges;
        this.directives = directives;
        this.includes = includes;
        this.budgetExhausted = budgetExhausted;
        this.errorProof = errorProof;
        this.steps = steps;
        this.outputSize = outputSize;
    }

    /**
     * Creates an empty reusable report builder.
     *
     * @return a new builder with empty collections, zero counts, no error proof, and no budget exhaustion
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns all inactive ranges in stable source order.
     *
     * @return the immutable ranges sorted by unit index, start, and end
     */
    @NotNull
    public @Unmodifiable List<Span> inactiveRanges() {
        return this.inactiveRanges;
    }

    /**
     * Returns the inactive ranges belonging to one source unit.
     *
     * <p>The returned order is by start and then end. An unknown or absent id yields an empty immutable list. Lookup
     * uses two binary searches over the sorted ranges and therefore takes logarithmic time before creating the
     * immutable sub-list view.
     *
     * @param unit the lineage-local source-unit id
     * @return the immutable ranges for {@code unit}, or an empty list when none exist
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<Span> inactiveRanges(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        final int index = unit.index();
        final int first = lowerBound(this.inactiveRanges, index);
        if (first == this.inactiveRanges.size()
                || this.inactiveRanges.get(first).unit().index() != index) {
            return List.of();
        }
        final int last = upperBound(this.inactiveRanges, index);
        return this.inactiveRanges.subList(first, last);
    }

    /**
     * Returns recognized directives in processing order.
     *
     * @return an immutable insertion-ordered list
     */
    @NotNull
    public @Unmodifiable List<DirectiveOccurrence> directives() {
        return this.directives;
    }

    /**
     * Returns include outcomes in processing order.
     *
     * @return an immutable insertion-ordered list
     */
    @NotNull
    public @Unmodifiable List<IncludeEdge> includes() {
        return this.includes;
    }

    /**
     * Reports whether preprocessing exhausted a finite budget.
     *
     * @return {@code true} when budget exhaustion terminated the run
     */
    public boolean budgetExhausted() {
        return this.budgetExhausted;
    }

    /**
     * Returns proof that this run reported an error.
     *
     * @return the first available error proof, or {@code null} when the run reported no effective error
     */
    @Nullable
    public ErrorReported errorProof() {
        return this.errorProof;
    }

    /**
     * Returns the charged preprocessing-step count.
     *
     * @return the non-negative number of charged steps
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long steps() {
        return this.steps;
    }

    /**
     * Returns final output size in the active engine's unit.
     *
     * @return token count for token preprocessing or UTF-16 character count for text preprocessing
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long outputSize() {
        return this.outputSize;
    }

    /**
     * Compares all immutable report values structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all ranges, events, flags, proof presence, and counts are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (!(other instanceof PreprocessReport report)) {
            return false;
        }
        return this.budgetExhausted == report.budgetExhausted
                && this.steps == report.steps
                && this.outputSize == report.outputSize
                && this.inactiveRanges.equals(report.inactiveRanges)
                && this.directives.equals(report.directives)
                && this.includes.equals(report.includes)
                && Objects.equals(this.errorProof, report.errorProof);
    }

    /**
     * Hashes all structural values while reducing proof identity to proof presence.
     *
     * @return a deterministic hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.inactiveRanges, this.directives, this.includes, this.budgetExhausted,
                this.errorProof != null, this.steps, this.outputSize);
    }

    /**
     * Returns a bounded count summary without dumping report contents.
     *
     * @return the stable count and state summary
     */
    @NotNull
    @Override
    public String toString() {
        return "PreprocessReport[inactiveRanges=" + this.inactiveRanges.size()
                + ", directives=" + this.directives.size()
                + ", includes=" + this.includes.size()
                + ", steps=" + this.steps
                + ", outputSize=" + this.outputSize
                + ", budgetExhausted=" + this.budgetExhausted
                + ", failed=" + (this.errorProof != null) + ']';
    }

    /**
     * Finds the first range whose unit index is at least the requested index.
     *
     * @param ranges the sorted range list
     * @param unitIndex the sought unit index
     * @return the first possible matching position
     */
    private static int lowerBound(@NotNull final List<Span> ranges, final int unitIndex) {
        int low = 0;
        int high = ranges.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (ranges.get(middle).unit().index() < unitIndex) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Finds the first range whose unit index is greater than the requested index.
     *
     * @param ranges the sorted range list
     * @param unitIndex the sought unit index
     * @return the first position after all matching ranges
     */
    private static int upperBound(@NotNull final List<Span> ranges, final int unitIndex) {
        int low = 0;
        int high = ranges.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (ranges.get(middle).unit().index() <= unitIndex) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Orders ranges by source-unit index, start, and end.
     *
     * @param left the first range
     * @param right the second range
     * @return a negative, zero, or positive comparison value
     */
    private static int compareRanges(@NotNull final Span left, @NotNull final Span right) {
        final int byUnit = Integer.compare(left.unit().index(), right.unit().index());
        if (byUnit != 0) {
            return byUnit;
        }
        final int byStart = Integer.compare(left.start(), right.start());
        return byStart != 0 ? byStart : Integer.compare(left.end(), right.end());
    }

    /**
     * Accumulates metadata for independent immutable preprocessing reports.
     *
     * <p>The builder is mutable, reusable after {@link #build()}, and confined to one thread. Every build copies all
     * collections, so later builder changes do not affect an earlier report.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Accumulates inactive ranges before stable sorting.
         */
        @NotNull
        private final List<Span> inactiveRanges = new ArrayList<>();

        /**
         * Accumulates directive events in processing order.
         */
        @NotNull
        private final List<DirectiveOccurrence> directives = new ArrayList<>();

        /**
         * Accumulates include edges in processing order.
         */
        @NotNull
        private final List<IncludeEdge> includes = new ArrayList<>();

        /**
         * Records requested budget-exhaustion state.
         */
        private boolean budgetExhausted;

        /**
         * Stores the optional effective-error proof.
         */
        @Nullable
        private ErrorReported errorProof;

        /**
         * Stores the non-negative charged step count.
         */
        private long steps;

        /**
         * Stores the non-negative output count.
         */
        private long outputSize;

        /**
         * Creates an empty builder through {@link PreprocessReport#builder()}.
         */
        private Builder() {
        }

        /**
         * Adds one inactive source range.
         *
         * @param range the range to sort into the final report
         * @return this builder
         * @throws NullPointerException if {@code range} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder addInactiveRange(@NotNull final Span range) {
            this.inactiveRanges.add(Objects.requireNonNull(range, "range"));
            return this;
        }

        /**
         * Adds one recognized directive in processing order.
         *
         * @param directive the occurrence to append
         * @return this builder
         * @throws NullPointerException if {@code directive} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder addDirective(@NotNull final DirectiveOccurrence directive) {
            this.directives.add(Objects.requireNonNull(directive, "directive"));
            return this;
        }

        /**
         * Adds one include outcome in processing order.
         *
         * @param edge the include edge to append
         * @return this builder
         * @throws NullPointerException if {@code edge} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder addInclude(@NotNull final IncludeEdge edge) {
            this.includes.add(Objects.requireNonNull(edge, "edge"));
            return this;
        }

        /**
         * Sets whether a finite preprocessing budget was exhausted.
         *
         * @param exhausted whether budget exhaustion terminated the run
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder budgetExhausted(final boolean exhausted) {
            this.budgetExhausted = exhausted;
            return this;
        }

        /**
         * Sets the optional proof that the run reported an effective error.
         *
         * @param proof an error proof, or {@code null} for no reported error
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder errorProof(@Nullable final ErrorReported proof) {
            this.errorProof = proof;
            return this;
        }

        /**
         * Sets the charged preprocessing-step count.
         *
         * @param value the non-negative charged step count
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is negative
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder steps(@Range(from = 0, to = Long.MAX_VALUE) final long value) {
            if (value < 0L) {
                throw new IllegalArgumentException("steps must be non-negative, got " + value);
            }
            this.steps = value;
            return this;
        }

        /**
         * Sets final output size in the active engine's unit.
         *
         * @param value the non-negative token or UTF-16 character count
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is negative
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder outputSize(@Range(from = 0, to = Long.MAX_VALUE) final long value) {
            if (value < 0L) {
                throw new IllegalArgumentException("outputSize must be non-negative, got " + value);
            }
            this.outputSize = value;
            return this;
        }

        /**
         * Copies the accumulated values into an independent immutable report.
         *
         * @return a new report snapshot
         * @throws IllegalStateException if budget exhaustion is set without an error proof
         */
        @NotNull
        @CheckReturnValue
        public PreprocessReport build() {
            if (this.budgetExhausted && this.errorProof == null) {
                throw new IllegalStateException("a budget-exhausted report requires an error proof");
            }
            final List<Span> ranges = new ArrayList<>(this.inactiveRanges);
            ranges.sort(PreprocessReport::compareRanges);
            return new PreprocessReport(
                    List.copyOf(ranges),
                    List.copyOf(this.directives),
                    List.copyOf(this.includes),
                    this.budgetExhausted,
                    this.errorProof,
                    this.steps,
                    this.outputSize);
        }
    }
}
