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
 * Verifies every frozen symbol-resolution outcome.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolutionTest {

    /**
     * First candidate used in ordered result lists.
     */
    @NotNull
    private static final TestSymbol FIRST = symbol("first");

    /**
     * Second candidate used in ordered result lists.
     */
    @NotNull
    private static final TestSymbol SECOND = symbol("second");

    @Test
    @DisplayName("found resolutions require and retain one symbol")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesFoundResolution() {
        final Resolution.Found<TestSymbol> found = new Resolution.Found<>(FIRST);

        assertAll(
                () -> assertThat(found.symbol()).isSameAs(FIRST),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Found<TestSymbol>(null))
                        .withMessage("symbol"));
    }

    @Test
    @DisplayName("overload sets require at least two candidates")
    void validatesOverloadCardinality() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Resolution.Overloaded<TestSymbol>(List.of()))
                        .withMessage("overloaded resolution needs at least two candidates: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Resolution.Overloaded<>(List.of(FIRST)))
                        .withMessage("overloaded resolution needs at least two candidates: 1"),
                () -> assertThat(new Resolution.Overloaded<>(List.of(FIRST, FIRST)).candidates())
                        .containsExactly(FIRST, FIRST));
    }

    @Test
    @DisplayName("ambiguous sets require at least two candidates")
    void validatesAmbiguousCardinality() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Resolution.Ambiguous<TestSymbol>(List.of()))
                        .withMessage("ambiguous resolution needs at least two candidates: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Resolution.Ambiguous<>(List.of(FIRST)))
                        .withMessage("ambiguous resolution needs at least two candidates: 1"),
                () -> assertThat(new Resolution.Ambiguous<>(List.of(FIRST, FIRST)).candidates())
                        .containsExactly(FIRST, FIRST));
    }

    @Test
    @DisplayName("multi-candidate results copy their input and expose unmodifiable lists")
    void copiesMultiCandidateLists() {
        final List<TestSymbol> source = new ArrayList<>(List.of(FIRST, SECOND));
        final Resolution.Overloaded<TestSymbol> overloaded = new Resolution.Overloaded<>(source);
        final Resolution.Ambiguous<TestSymbol> ambiguous = new Resolution.Ambiguous<>(source);
        source.clear();

        assertAll(
                () -> assertThat(overloaded.candidates()).containsExactly(FIRST, SECOND),
                () -> assertThat(ambiguous.candidates()).containsExactly(FIRST, SECOND),
                () -> assertThatThrownBy(() -> overloaded.candidates().add(FIRST))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> ambiguous.candidates().add(FIRST))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("multi-candidate results reject null lists and elements")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullMultiCandidateInputs() {
        final List<TestSymbol> withNull = new ArrayList<>();
        withNull.add(FIRST);
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Overloaded<TestSymbol>(null))
                        .withMessage("candidates"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Ambiguous<TestSymbol>(null))
                        .withMessage("candidates"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Overloaded<>(withNull)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Ambiguous<>(withNull)));
    }

    @Test
    @DisplayName("inaccessible resolutions require a symbol and a non-empty reason")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesInaccessibleResolution() {
        final Resolution.Inaccessible<TestSymbol> inaccessible =
                new Resolution.Inaccessible<>(FIRST, "it is private");

        assertAll(
                () -> assertThat(inaccessible.reason()).isEqualTo("it is private"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Inaccessible<TestSymbol>(null, "it is private"))
                        .withMessage("symbol"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.Inaccessible<>(FIRST, null))
                        .withMessage("reason"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Resolution.Inaccessible<>(FIRST, ""))
                        .withMessage("inaccessible reason must not be empty"));
    }

    @Test
    @DisplayName("eager missing resolutions copy their suggestion list")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void copiesEagerSuggestions() {
        final List<TestSymbol> source = new ArrayList<>(List.of(FIRST));
        final List<TestSymbol> withNull = new ArrayList<>();
        withNull.add(null);
        final Resolution.NotFound<TestSymbol> missing = new Resolution.NotFound<>(Name.of("missing"), source);
        source.clear();

        assertAll(
                () -> assertThat(missing.suggestions()).containsExactly(FIRST),
                () -> assertThatThrownBy(() -> missing.suggestions().add(SECOND))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.NotFound<TestSymbol>(null, List.of()))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.NotFound<TestSymbol>(Name.of("x"), null))
                        .withMessage("suggestions"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Resolution.NotFound<>(Name.of("x"), withNull)));
    }

    @Test
    @DisplayName("the lazy missing-result factory rejects null inputs")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullLazyInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Resolution.NotFound.<TestSymbol>lazy(null, List::of))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Resolution.NotFound.<TestSymbol>lazy(Name.of("x"), null))
                        .withMessage("suggestions"));
    }

    @Test
    @DisplayName("lazy and eager missing resolutions have structural equality and text")
    void comparesLazyAndEagerSuggestionsStructurally() {
        final Name name = Name.of("missing");
        final Resolution.NotFound<TestSymbol> lazy = Resolution.NotFound.lazy(name, () -> List.of(FIRST));
        final Resolution.NotFound<TestSymbol> eager = new Resolution.NotFound<>(name, List.of(FIRST));
        final String expected = "NotFound[name=missing, suggestions=[TestSymbol[name=first, namespace=VALUE, "
                + "syntaxContext=0]]]";

        assertAll(
                () -> assertThat(lazy).isEqualTo(eager),
                () -> assertThat(eager).isEqualTo(lazy),
                () -> assertThat(lazy.hashCode()).isEqualTo(eager.hashCode()),
                () -> assertThat(lazy.toString()).isEqualTo(expected),
                () -> assertThat(eager.toString()).isEqualTo(expected));
    }

    @Test
    @DisplayName("a missing result preserves a lazy list without forcing it")
    void preservesLazySuggestionsAcrossConstruction() {
        final AtomicInteger calls = new AtomicInteger();
        final Resolution.NotFound<TestSymbol> original = Resolution.NotFound.lazy(Name.of("x"), () -> {
            calls.incrementAndGet();
            return List.of(FIRST);
        });
        final Resolution.NotFound<TestSymbol> copied =
                new Resolution.NotFound<>(Name.of("x"), original.suggestions());

        assertAll(
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(copied.suggestions()).isSameAs(original.suggestions()),
                () -> assertThatThrownBy(() -> copied.suggestions().add(SECOND))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("the resolution hierarchy has its frozen permitted set")
    void hasFrozenPermittedSet() {
        assertThat(Resolution.class.getPermittedSubclasses()).containsExactly(
                Resolution.Found.class,
                Resolution.Overloaded.class,
                Resolution.Ambiguous.class,
                Resolution.NotFound.class,
                Resolution.Inaccessible.class);
    }

    @Test
    @DisplayName("all resolution outcomes deconstruct in an exhaustive pattern switch")
    void supportsExhaustiveSwitchingAndRecordPatterns() {
        final List<Resolution<TestSymbol>> outcomes = List.of(
                new Resolution.Found<>(FIRST),
                new Resolution.Overloaded<>(List.of(FIRST, SECOND)),
                new Resolution.Ambiguous<>(List.of(FIRST, SECOND)),
                new Resolution.NotFound<>(Name.of("missing"), List.of(FIRST)),
                new Resolution.Inaccessible<>(FIRST, "it is private"));
        final List<String> rendered = new ArrayList<>();
        for (final Resolution<TestSymbol> outcome : outcomes) {
            final String text = switch (outcome) {
                case Resolution.Found<TestSymbol>(final TestSymbol symbol) -> "found " + symbol.name();
                case Resolution.Overloaded<TestSymbol>(final List<TestSymbol> candidates) ->
                        "overloaded " + candidates.size();
                case Resolution.Ambiguous<TestSymbol>(final List<TestSymbol> candidates) ->
                        "ambiguous " + candidates.size();
                case Resolution.NotFound<TestSymbol>(final Name name, final List<TestSymbol> suggestions) ->
                        "missing " + name + " " + suggestions.size();
                case Resolution.Inaccessible<TestSymbol>(final TestSymbol symbol, final String reason) ->
                        "denied " + symbol.name() + " " + reason;
            };
            rendered.add(text);
        }

        assertThat(rendered).containsExactly(
                "found first", "overloaded 2", "ambiguous 2", "missing missing 1", "denied first it is private");
    }

    /**
     * Creates a value-namespace test symbol.
     *
     * @param text the symbol name text
     * @return a test symbol in the value namespace and root syntax context
     */
    @NotNull
    private static TestSymbol symbol(@NotNull final String text) {
        return new TestSymbol(Name.of(text), TestNamespace.VALUE, 0);
    }
}
