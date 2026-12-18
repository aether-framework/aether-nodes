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

package de.splatgames.aether.nodes.preprocess.pattern;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the total outcome of matching an invocation against ordered pattern rules.
 *
 * <p>Rule and position values are zero-based. Positions are raw indices in the matched token input, with the exclusive
 * input end representing EOF. A no-match result contains exactly one failure per attempted rule in rule order. An
 * ambiguity or state-limit result stops rule selection immediately. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatternMacro#match(de.splatgames.aether.nodes.lex.TokenInput, int, int)
 */
@ApiStatus.Experimental
public sealed interface MatchResult permits MatchResult.Matched, MatchResult.NoMatch, MatchResult.Ambiguous,
        MatchResult.TooManyStates {

    /**
     * Carries the bindings produced by one uniquely matching rule.
     *
     * @param rule the non-negative zero-based rule index
     * @param bindings the immutable captured bindings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Matched(int rule, @NotNull Bindings bindings) implements MatchResult {

        /**
         * Validates the rule index and bindings.
         *
         * @throws NullPointerException if {@code bindings} is {@code null}
         * @throws IllegalArgumentException if {@code rule} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Matched {
            Objects.requireNonNull(bindings, "bindings");
            requireRule(rule);
        }

        /**
         * Returns a shallow rule and binding-count summary.
         *
         * @return the selected rule and number of binder names
         */
        @NotNull
        @Override
        public String toString() {
            return "Matched[rule=" + this.rule + ", " + this.bindings.names().size() + " bindings]";
        }
    }

    /**
     * Carries the furthest deterministic failure from every rule.
     *
     * @param failures the non-empty failures in rule order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record NoMatch(@NotNull @Unmodifiable List<RuleFailure> failures) implements MatchResult {

        /**
         * Snapshots and validates the failure sequence.
         *
         * @throws NullPointerException if {@code failures} or one of its elements is {@code null}
         * @throws IllegalArgumentException if {@code failures} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public NoMatch {
            failures = List.copyOf(Objects.requireNonNull(failures, "failures"));
            if (failures.isEmpty()) {
                throw new IllegalArgumentException("no-match failures must not be empty");
            }
        }

        /**
         * Returns a shallow failure-count summary.
         *
         * @return the number of failed rules
         */
        @NotNull
        @Override
        public String toString() {
            return "NoMatch[" + this.failures.size() + " failures]";
        }
    }

    /**
     * Carries the competing local parse options for one rule and input position.
     *
     * @param rule the non-negative zero-based rule index
     * @param position the non-negative raw input index
     * @param options the non-empty deterministic option descriptions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Ambiguous(int rule,
            int position,
            @NotNull @Unmodifiable List<String> options) implements MatchResult {

        /**
         * Validates indices and snapshots the option sequence.
         *
         * @throws NullPointerException if {@code options} or one of its elements is {@code null}
         * @throws IllegalArgumentException if an index is negative or {@code options} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ambiguous {
            requireRule(rule);
            requirePosition(position);
            options = List.copyOf(Objects.requireNonNull(options, "options"));
            if (options.isEmpty()) {
                throw new IllegalArgumentException("ambiguity options must not be empty");
            }
        }

        /**
         * Returns a shallow ambiguity summary without rendering every option.
         *
         * @return the rule, position, and option count
         */
        @NotNull
        @Override
        public String toString() {
            return "Ambiguous[rule=" + this.rule + ", position=" + this.position + ", "
                    + this.options.size() + " options]";
        }
    }

    /**
     * Reports that one input position needed more matcher states than configured.
     *
     * @param rule the non-negative zero-based rule index
     * @param position the non-negative raw input index
     * @param limit the configured state limit, at least 16
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record TooManyStates(int rule, int position, int limit) implements MatchResult {

        /**
         * Validates indices and the supported minimum limit.
         *
         * @throws IllegalArgumentException if an index is negative or {@code limit < 16}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TooManyStates {
            requireRule(rule);
            requirePosition(position);
            if (limit < 16) {
                throw new IllegalArgumentException("match state limit must be at least 16: " + limit);
            }
        }

        /**
         * Returns the bounded state-limit result.
         *
         * @return the rule, position, and configured limit
         */
        @NotNull
        @Override
        public String toString() {
            return "TooManyStates[rule=" + this.rule + ", position=" + this.position + ", limit=" + this.limit + ']';
        }
    }

    /**
     * Records one rule's furthest failure and deterministic expectation text.
     *
     * @param rule the non-negative zero-based rule index
     * @param position the non-negative raw input index
     * @param expected the non-empty expected-item description
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record RuleFailure(int rule, int position, @NotNull String expected) {

        /**
         * Validates indices and expectation text.
         *
         * @throws NullPointerException if {@code expected} is {@code null}
         * @throws IllegalArgumentException if an index is negative or {@code expected} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RuleFailure {
            requireRule(rule);
            requirePosition(position);
            Objects.requireNonNull(expected, "expected");
            if (expected.isEmpty()) {
                throw new IllegalArgumentException("rule failure expectation must not be empty");
            }
        }

        /**
         * Returns a bounded failure description.
         *
         * @return the rule, position, and bounded expectation
         */
        @NotNull
        @Override
        public String toString() {
            return "RuleFailure[rule=" + this.rule + ", position=" + this.position
                    + ", expected=" + bounded(this.expected) + ']';
        }
    }

    /**
     * Validates a zero-based rule index.
     *
     * @param rule the candidate rule index
     * @throws IllegalArgumentException if {@code rule} is negative
     */
    private static void requireRule(final int rule) {
        if (rule < 0) {
            throw new IllegalArgumentException("rule index must be non-negative: " + rule);
        }
    }

    /**
     * Validates a raw token-input position.
     *
     * @param position the candidate position
     * @throws IllegalArgumentException if {@code position} is negative
     */
    private static void requirePosition(final int position) {
        if (position < 0) {
            throw new IllegalArgumentException("match position must be non-negative: " + position);
        }
    }

    /**
     * Bounds one expectation without splitting a surrogate pair.
     *
     * @param value the complete expectation text
     * @return the original text or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "…";
    }
}
