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

package de.splatgames.aether.nodes.analysis.scope;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Visibility;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.IDENTITY;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.TYPE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lazy, filtered and deterministic missing-name suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeSuggestionsTest {

    @Test
    @DisplayName("suggestions include only declarations eligible for the same lookup")
    void filtersSuggestionCandidates() {
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final ScopeFixtures.Sym left = symbol("left", VALUE, "left");
        final ScopeFixtures.Sym wrongNamespace = symbol("length", TYPE, "type length");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(length);
        scope.declare(left);
        scope.declare(wrongNamespace);
        scope.freeze();

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("lenght"), VALUE);

        assertThat(result).isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of(length)));
    }

    @Test
    @DisplayName("parent suggestions survive denied local declarations and local ordinal restrictions")
    void keepsEligibleParentSuggestions() {
        final ScopeFixtures.Sym parentLength = symbol("length", VALUE, "parent length");
        final Scope<ScopeFixtures.Sym> parent = Scope.root();
        parent.declare(parentLength);
        parent.freeze();
        final ScopeFixtures.Sym deniedChildLength = symbol("length", VALUE, "denied child length");
        final Scope<ScopeFixtures.Sym> child = parent.child();
        child.declare(deniedChildLength);
        child.freeze();
        final Visibility<ScopeFixtures.Sym> denyChild =
                candidate -> candidate.equals(deniedChildLength) ? "it is private" : null;

        final Resolution<ScopeFixtures.Sym> deniedResult = child.resolve(
                Name.of("lenght"), VALUE, 0, denyChild);
        final Resolution<ScopeFixtures.Sym> beforeResult = child.resolveBefore(
                Name.of("lenght"), VALUE, 0, 0);

        assertAll(
                () -> assertThat(deniedResult)
                        .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of(parentLength))),
                () -> assertThat(beforeResult)
                        .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of(parentLength))));
    }

    @Test
    @DisplayName("denied declarations and declarations after an ordinal bound are not suggested")
    void respectsVisibilityAndOrdinalRestriction() {
        final ScopeFixtures.Sym deniedLength = symbol("length", VALUE, "denied");
        final ScopeFixtures.Sym left = symbol("left", VALUE, "left");
        final Scope<ScopeFixtures.Sym> visibilityScope = Scope.root();
        visibilityScope.declare(deniedLength);
        visibilityScope.declare(left);
        visibilityScope.freeze();
        final Visibility<ScopeFixtures.Sym> visibility =
                candidate -> candidate == deniedLength ? "it is private" : null;

        final Resolution<ScopeFixtures.Sym> deniedResult = visibilityScope.resolve(
                Name.of("lenght"), VALUE, 0, visibility);

        final Scope<ScopeFixtures.Sym> ordinalScope = Scope.root();
        ordinalScope.declare(symbol("before", TYPE, "before"));
        ordinalScope.declare(symbol("alsoBefore", TYPE, "also before"));
        ordinalScope.declare(deniedLength);
        ordinalScope.freeze();
        final Resolution<ScopeFixtures.Sym> ordinalResult = ordinalScope.resolveBefore(
                Name.of("lenght"), VALUE, 0, 2);

        assertAll(
                () -> assertThat(deniedResult)
                        .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of())),
                () -> assertThat(ordinalResult)
                        .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of())));
    }

    @Test
    @DisplayName("suggestions exclude declarations in another normalized context")
    void respectsNormalizedContext() {
        final ScopeFixtures.Sym root = symbol("length", VALUE, 0, "root");
        final ScopeFixtures.Sym generated = symbol("length", VALUE, 7, "generated");
        final Scope<ScopeFixtures.Sym> scope = Scope.root(IDENTITY);
        scope.declare(root);
        scope.declare(generated);
        scope.freeze();

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("lenght"), VALUE, 3);

        assertThat(result).isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of()));
    }

    @Test
    @DisplayName("visibility is not called for a miss until suggestions are observed")
    void computesSuggestionsLazilyOnce() {
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final ScopeFixtures.Sym left = symbol("left", VALUE, "left");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(length);
        scope.declare(left);
        scope.freeze();
        final AtomicInteger calls = new AtomicInteger();
        final Visibility<ScopeFixtures.Sym> visibility = candidate -> {
            calls.incrementAndGet();
            return null;
        };

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("lenght"), VALUE, 0, visibility);
        final Resolution.NotFound<ScopeFixtures.Sym> missing = (Resolution.NotFound<ScopeFixtures.Sym>) result;

        assertThat(calls).hasValue(0);
        assertThat(missing.suggestions()).containsExactly(length);
        assertThat(calls).hasValue(2);
        assertThat(missing.suggestions()).containsExactly(length);
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("missing-result equality hashing and text force lazy suggestions")
    void structuralOperationsForceSuggestions() {
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(length);
        scope.freeze();
        final AtomicInteger equalityCalls = new AtomicInteger();
        final AtomicInteger hashCalls = new AtomicInteger();
        final AtomicInteger textCalls = new AtomicInteger();
        final Resolution.NotFound<ScopeFixtures.Sym> expected =
                new Resolution.NotFound<>(Name.of("lenght"), List.of(length));

        final Resolution<ScopeFixtures.Sym> equalityResult = scope.resolve(
                Name.of("lenght"), VALUE, 0, candidate -> count(equalityCalls));
        final Resolution<ScopeFixtures.Sym> hashResult = scope.resolve(
                Name.of("lenght"), VALUE, 0, candidate -> count(hashCalls));
        final Resolution<ScopeFixtures.Sym> textResult = scope.resolve(
                Name.of("lenght"), VALUE, 0, candidate -> count(textCalls));

        assertAll(
                () -> assertThat(equalityResult).isEqualTo(expected),
                () -> assertThat(equalityCalls).hasValue(1),
                () -> assertThat(hashResult.hashCode()).isEqualTo(expected.hashCode()),
                () -> assertThat(hashCalls).hasValue(1),
                () -> assertThat(textResult.toString()).contains("length"),
                () -> assertThat(textCalls).hasValue(1));
    }

    @Test
    @DisplayName("all declaration permutations produce the same ranked suggestions")
    void ignoresDeclarationOrderAcrossDistinctNames() {
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final ScopeFixtures.Sym lent = symbol("lent", VALUE, "lent");
        final ScopeFixtures.Sym lengh = symbol("lengh", VALUE, "lengh");
        final ScopeFixtures.Sym lenghts = symbol("lenghts", VALUE, "lenghts");
        final List<ScopeFixtures.Sym> candidates = List.of(length, lent, lengh, lenghts);
        final List<ScopeFixtures.Sym> expected = List.of(lengh, lenghts, length);
        int permutations = 0;
        for (int first = 0; first < candidates.size(); first++) {
            for (int second = 0; second < candidates.size(); second++) {
                for (int third = 0; third < candidates.size(); third++) {
                    for (int fourth = 0; fourth < candidates.size(); fourth++) {
                        if (distinct(first, second, third, fourth)) {
                            final Scope<ScopeFixtures.Sym> scope = Scope.root();
                            scope.declare(candidates.get(first));
                            scope.declare(candidates.get(second));
                            scope.declare(candidates.get(third));
                            scope.declare(candidates.get(fourth));
                            scope.freeze();
                            final Resolution.NotFound<ScopeFixtures.Sym> missing =
                                    (Resolution.NotFound<ScopeFixtures.Sym>) scope.resolve(Name.of("lenght"), VALUE);
                            assertThat(missing.suggestions()).containsExactlyElementsOf(expected);
                            permutations++;
                        }
                    }
                }
            }
        }
        assertThat(permutations).isEqualTo(24);
    }

    /**
     * Increments a counter and returns an accessible visibility decision.
     *
     * @param counter the counter to increment
     * @return {@code null}
     */
    @Nullable
    private static String count(@NotNull final AtomicInteger counter) {
        counter.incrementAndGet();
        return null;
    }

    /**
     * Reports whether four indices are pairwise distinct.
     *
     * @param first first index
     * @param second second index
     * @param third third index
     * @param fourth fourth index
     * @return whether no two indices match
     */
    private static boolean distinct(final int first, final int second, final int third, final int fourth) {
        final List<Integer> indices = new ArrayList<>(List.of(first, second, third, fourth));
        return indices.stream().distinct().count() == 4;
    }
}
