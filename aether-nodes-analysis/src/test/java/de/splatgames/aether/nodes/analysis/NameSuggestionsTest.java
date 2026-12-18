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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic bounded name-suggestion ranking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSuggestionsTest {

    @Test
    @DisplayName("a transposition ranks length ahead of unrelated names in either caller order")
    void ranksSimpleTranspositionIndependentlyOfOrder() {
        final TestSymbol length = symbol("length");
        final TestSymbol left = symbol("left");

        assertAll(
                () -> assertThat(NameSuggestions.rank(Name.of("lenght"), List.of(length, left)))
                        .containsExactly(length),
                () -> assertThat(NameSuggestions.rank(Name.of("lenght"), List.of(left, length)))
                        .containsExactly(length));
    }

    @Test
    @DisplayName("the two-argument form applies the default limit of three")
    void usesDefaultLimit() {
        final List<TestSymbol> result = NameSuggestions.rank(
                Name.of("foo"), List.of(symbol("fob"), symbol("fox"), symbol("foa"), symbol("fo")));

        assertThat(result).extracting(candidate -> candidate.name().text())
                .containsExactly("fo", "foa", "fob");
    }

    @Test
    @DisplayName("limit validation happens before candidate iteration")
    void validatesLimitBeforeIteration() {
        final Iterable<TestSymbol> failing = () -> {
            throw new AssertionError("candidates must not be iterated");
        };

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameSuggestions.rank(Name.of("x"), failing, -1))
                        .withMessage("suggestion limit must be in 0..64: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameSuggestions.rank(Name.of("x"), failing, 65))
                        .withMessage("suggestion limit must be in 0..64: 65"),
                () -> assertThat(NameSuggestions.rank(Name.of("x"), List.of(symbol("y")), 0)).isEmpty());
    }

    @Test
    @DisplayName("null public inputs and null candidate elements are rejected by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullInputs() {
        final List<TestSymbol> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameSuggestions.rank(null, List.of()))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameSuggestions.rank(Name.of("x"), null))
                        .withMessage("candidates"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameSuggestions.rank(Name.of("x"), withNull))
                        .withMessage("candidate"));
    }

    @Test
    @DisplayName("ranking reads each candidate name exactly once")
    void readsCandidateNamesOnce() {
        final AtomicInteger calls = new AtomicInteger();
        final CountingSymbol candidate = new CountingSymbol(Name.of("value"), calls);

        assertAll(
                () -> assertThat(NameSuggestions.rank(Name.of("valu"), List.of(candidate)))
                        .containsExactly(candidate),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("a symbol returning a null name identifies its implementation in the failure")
    void rejectsBrokenSymbolNameContract() {
        assertThatThrownBy(() -> NameSuggestions.rank(Name.of("x"), List.of(new NullNameSymbol())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NullNameSymbol.class.getName() + " returned null from name()");
    }

    @Test
    @DisplayName("long names skip distance but retain sorted-word fallback")
    void handlesNamesLongerThanDistanceLimit() {
        final Name target = Name.of("a".repeat(257));
        final TestSymbol exact = symbol("a".repeat(257));

        assertAll(
                () -> assertThat(NameSuggestions.rank(
                        target, List.of(symbol("a"), symbol("aa"), symbol("b")))).isEmpty(),
                () -> assertThat(NameSuggestions.rank(target, List.of(exact))).containsExactly(exact));
    }

    @Test
    @DisplayName("supplementary characters participate as their UTF-16 units")
    void ranksNamesContainingSupplementaryCharacters() {
        final TestSymbol close = symbol("😀y");
        final TestSymbol unrelated = symbol("xx");

        assertThat(NameSuggestions.rank(Name.of("😀x"), List.of(unrelated, close))).containsExactly(close);
    }

    @Test
    @DisplayName("all permutations of distinct names produce the same ranking")
    void rankingIsIndependentOfDistinctCandidateOrder() {
        final TestSymbol valeu = symbol("valeu");
        final TestSymbol vale = symbol("vale");
        final TestSymbol values = symbol("values");
        final TestSymbol vaule = symbol("vaule");
        final List<List<TestSymbol>> permutations = List.of(
                List.of(valeu, vale, values, vaule),
                List.of(valeu, vale, vaule, values),
                List.of(valeu, values, vale, vaule),
                List.of(valeu, values, vaule, vale),
                List.of(valeu, vaule, vale, values),
                List.of(valeu, vaule, values, vale),
                List.of(vale, valeu, values, vaule),
                List.of(vale, valeu, vaule, values),
                List.of(vale, values, valeu, vaule),
                List.of(vale, values, vaule, valeu),
                List.of(vale, vaule, valeu, values),
                List.of(vale, vaule, values, valeu),
                List.of(values, valeu, vale, vaule),
                List.of(values, valeu, vaule, vale),
                List.of(values, vale, valeu, vaule),
                List.of(values, vale, vaule, valeu),
                List.of(values, vaule, valeu, vale),
                List.of(values, vaule, vale, valeu),
                List.of(vaule, valeu, vale, values),
                List.of(vaule, valeu, values, vale),
                List.of(vaule, vale, valeu, values),
                List.of(vaule, vale, values, valeu),
                List.of(vaule, values, valeu, vale),
                List.of(vaule, values, vale, valeu));

        for (final List<TestSymbol> permutation : permutations) {
            assertThat(NameSuggestions.rank(Name.of("value"), permutation))
                    .extracting(candidate -> candidate.name().text())
                    .containsExactly("vale", "valeu", "values");
        }
    }

    @Test
    @DisplayName("larger limits expose the complete stable ranking")
    void appliesRequestedLimit() {
        final List<TestSymbol> candidates = List.of(
                symbol("count"), symbol("counted"), symbol("countr"), symbol("Counter"), symbol("center"));

        assertAll(
                () -> assertThat(NameSuggestions.rank(Name.of("counter"), candidates, 3))
                        .extracting(candidate -> candidate.name().text())
                        .containsExactly("Counter", "counted", "countr"),
                () -> assertThat(NameSuggestions.rank(Name.of("counter"), candidates, 64))
                        .extracting(candidate -> candidate.name().text())
                        .containsExactly("Counter", "counted", "countr", "center", "count"));
    }

    @Test
    @DisplayName("equal names retain the first symbol from caller order")
    void deduplicatesEqualNamesStably() {
        final TestSymbol valueSymbol = new TestSymbol(Name.of("value"), TestNamespace.VALUE, 0);
        final TestSymbol functionSymbol = new TestSymbol(Name.of("value"), TestNamespace.FUNCTION, 0);

        assertAll(
                () -> assertThat(NameSuggestions.rank(Name.of("valu"), List.of(valueSymbol, functionSymbol)))
                        .containsExactly(valueSymbol),
                () -> assertThat(NameSuggestions.rank(Name.of("valu"), List.of(functionSymbol, valueSymbol)))
                        .containsExactly(functionSymbol));
    }

    @Test
    @DisplayName("the returned ranking is unmodifiable")
    void returnsUnmodifiableList() {
        final List<TestSymbol> result = NameSuggestions.rank(Name.of("valu"), List.of(symbol("value")));

        assertThatThrownBy(() -> result.add(symbol("other")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * Creates a value-namespace symbol with root syntax context.
     *
     * @param text the exact name text
     * @return the new test symbol
     */
    @NotNull
    private static TestSymbol symbol(@NotNull final String text) {
        return new TestSymbol(Name.of(text), TestNamespace.VALUE, 0);
    }

    /**
     * Counts name reads while returning a stable symbol name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSymbol implements Symbol {

        /**
         * Stable declaration name returned by the fixture.
         */
        @NotNull
        private final Name name;

        /**
         * Number of name accessor invocations.
         */
        @NotNull
        private final AtomicInteger calls;

        /**
         * Creates a counting symbol.
         *
         * @param name the stable symbol name
         * @param calls the invocation counter
         */
        private CountingSymbol(@NotNull final Name name, @NotNull final AtomicInteger calls) {
            this.name = name;
            this.calls = calls;
        }

        /**
         * Counts and returns the stable name.
         *
         * @return the configured name
         */
        @NotNull
        @Override
        public Name name() {
            this.calls.incrementAndGet();
            return this.name;
        }

        /**
         * Returns the value namespace.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return TestNamespace.VALUE;
        }
    }

    /**
     * Violates the symbol name contract so the adapter's SPI defence can be tested.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullNameSymbol implements Symbol {

        /**
         * Returns an invalid null despite the declared contract.
         *
         * @return {@code null}
         */
        @NotNull
        @Override
        public Name name() {
            return null;
        }

        /**
         * Returns a valid namespace so only the name contract is broken.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return TestNamespace.VALUE;
        }
    }
}
