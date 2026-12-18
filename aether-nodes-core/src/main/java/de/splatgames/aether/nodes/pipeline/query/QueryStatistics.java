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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds an immutable snapshot of query-engine counters.
 *
 * <p>Snapshots do not change as their engine continues. During concurrent evaluation, an engine may read the counters
 * one by one, so every value reflects a valid atomic observation but the nine values need not describe one common
 * instant. Equality and hashing compare all nine counters. The internal builder allows another engine implementation
 * to construct the shared read-surface value without exposing a fragile positional constructor.
 *
 * <h2>Thread safety</h2>
 * Published snapshots are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEngine#statistics()
 */
public final class QueryStatistics {

    /**
     * Started provider invocations.
     */
    private final long executions;

    /**
     * Reads served by a published memo.
     */
    private final long memoHits;

    /**
     * Shallow incremental verifications.
     */
    private final long shallowVerifications;

    /**
     * Deep incremental verifications.
     */
    private final long deepVerifications;

    /**
     * Incremental backdates.
     */
    private final long backdates;

    /**
     * Detected dependency cycles.
     */
    private final long cycles;

    /**
     * Executions discarded after observing cancellation on return.
     */
    private final long cancellations;

    /**
     * Published query memos currently retained.
     */
    private final long liveMemos;

    /**
     * Evicted query memos.
     */
    private final long evictions;

    /**
     * Snapshots one internal builder.
     *
     * @param builder the builder to copy
     */
    private QueryStatistics(@NotNull final Builder builder) {
        this.executions = builder.executions;
        this.memoHits = builder.memoHits;
        this.shallowVerifications = builder.shallowVerifications;
        this.deepVerifications = builder.deepVerifications;
        this.backdates = builder.backdates;
        this.cycles = builder.cycles;
        this.cancellations = builder.cancellations;
        this.liveMemos = builder.liveMemos;
        this.evictions = builder.evictions;
    }

    /**
     * Starts an internal reusable counter builder.
     *
     * @return a new builder with every counter set to zero
     */
    @NotNull
    @ApiStatus.Internal
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of provider invocations that started.
     *
     * <p>A failed execution counts, so a failure followed by a retry contributes two. Every provider re-invocation
     * performed by fixpoint iteration also counts.
     *
     * @return the started execution count
     */
    @Contract(pure = true)
    public long executions() {
        return this.executions;
    }

    /**
     * Returns the number of fetches answered from published query memos.
     *
     * @return the memo-hit count
     */
    @Contract(pure = true)
    public long memoHits() {
        return this.memoHits;
    }

    /**
     * Returns the number of shallow incremental verifications.
     *
     * <p>A batch evaluator has no revisions and always reports zero.
     *
     * @return the shallow-verification count
     */
    @Contract(pure = true)
    public long shallowVerifications() {
        return this.shallowVerifications;
    }

    /**
     * Returns the number of deep incremental verifications.
     *
     * <p>A batch evaluator has no revisions and always reports zero.
     *
     * @return the deep-verification count
     */
    @Contract(pure = true)
    public long deepVerifications() {
        return this.deepVerifications;
    }

    /**
     * Returns the number of successful incremental backdates.
     *
     * <p>A batch evaluator has no revisions and always reports zero.
     *
     * @return the backdate count
     */
    @Contract(pure = true)
    public long backdates() {
        return this.backdates;
    }

    /**
     * Returns the number of dependency cycles detected.
     *
     * <p>Failing and fallback cycles count once per detection. A fixpoint cycle counts when its loop is created and
     * when a head first becomes a secondary through re-entry, not once per iteration. Merging a reported loop does not
     * add another count.
     *
     * @return the cycle count
     */
    @Contract(pure = true)
    public long cycles() {
        return this.cycles;
    }

    /**
     * Returns the number of provider results discarded after cancellation became visible.
     *
     * @return the cancellation-discard count
     */
    @Contract(pure = true)
    public long cancellations() {
        return this.cancellations;
    }

    /**
     * Returns the number of published query memos retained by the engine.
     *
     * <p>Input values are not query memos. A batch evaluator never evicts, so the value only grows.
     *
     * @return the live query-memo count
     */
    @Contract(pure = true)
    public long liveMemos() {
        return this.liveMemos;
    }

    /**
     * Returns the number of query memos evicted.
     *
     * <p>A batch evaluator never evicts and always reports zero.
     *
     * @return the eviction count
     */
    @Contract(pure = true)
    public long evictions() {
        return this.evictions;
    }

    /**
     * Compares all counter values.
     *
     * @param other the candidate value
     * @return {@code true} when every counter is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof QueryStatistics that
                && this.executions == that.executions
                && this.memoHits == that.memoHits
                && this.shallowVerifications == that.shallowVerifications
                && this.deepVerifications == that.deepVerifications
                && this.backdates == that.backdates
                && this.cycles == that.cycles
                && this.cancellations == that.cancellations
                && this.liveMemos == that.liveMemos
                && this.evictions == that.evictions);
    }

    /**
     * Hashes all counter values consistently with {@link #equals(Object)}.
     *
     * @return the value hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.executions, this.memoHits, this.shallowVerifications, this.deepVerifications,
                this.backdates, this.cycles, this.cancellations, this.liveMemos, this.evictions);
    }

    /**
     * Returns every counter in accessor order.
     *
     * @return a bounded counter summary
     */
    @NotNull
    @Override
    public String toString() {
        return "QueryStatistics[executions=" + this.executions
                + ", memoHits=" + this.memoHits
                + ", shallowVerifications=" + this.shallowVerifications
                + ", deepVerifications=" + this.deepVerifications
                + ", backdates=" + this.backdates
                + ", cycles=" + this.cycles
                + ", cancellations=" + this.cancellations
                + ", liveMemos=" + this.liveMemos
                + ", evictions=" + this.evictions + "]";
    }

    /**
     * Builds immutable query-statistics snapshots for engine implementations.
     *
     * <p>The builder is reusable and confined to one thread. Setters accept raw snapshots from engine counters; engine
     * implementations maintain their non-negative meaning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public static final class Builder {

        /**
         * Mutable started-execution count.
         */
        private long executions;

        /**
         * Mutable memo-hit count.
         */
        private long memoHits;

        /**
         * Mutable shallow-verification count.
         */
        private long shallowVerifications;

        /**
         * Mutable deep-verification count.
         */
        private long deepVerifications;

        /**
         * Mutable backdate count.
         */
        private long backdates;

        /**
         * Mutable cycle count.
         */
        private long cycles;

        /**
         * Mutable cancellation-discard count.
         */
        private long cancellations;

        /**
         * Mutable live-memo count.
         */
        private long liveMemos;

        /**
         * Mutable eviction count.
         */
        private long evictions;

        /**
         * Creates a builder whose counters are all zero.
         */
        public Builder() {
        }

        /**
         * Sets the started-execution count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder executions(final long value) {
            this.executions = value;
            return this;
        }

        /**
         * Sets the memo-hit count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder memoHits(final long value) {
            this.memoHits = value;
            return this;
        }

        /**
         * Sets the shallow-verification count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder shallowVerifications(final long value) {
            this.shallowVerifications = value;
            return this;
        }

        /**
         * Sets the deep-verification count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder deepVerifications(final long value) {
            this.deepVerifications = value;
            return this;
        }

        /**
         * Sets the backdate count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder backdates(final long value) {
            this.backdates = value;
            return this;
        }

        /**
         * Sets the cycle count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cycles(final long value) {
            this.cycles = value;
            return this;
        }

        /**
         * Sets the cancellation-discard count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cancellations(final long value) {
            this.cancellations = value;
            return this;
        }

        /**
         * Sets the live-memo count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder liveMemos(final long value) {
            this.liveMemos = value;
            return this;
        }

        /**
         * Sets the eviction count.
         *
         * @param value the counter snapshot
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder evictions(final long value) {
            this.evictions = value;
            return this;
        }

        /**
         * Snapshots every current counter.
         *
         * @return a new immutable statistics value
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public QueryStatistics build() {
            return new QueryStatistics(this);
        }
    }
}
