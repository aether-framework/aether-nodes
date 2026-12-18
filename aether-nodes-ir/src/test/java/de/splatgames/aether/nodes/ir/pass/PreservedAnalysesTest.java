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

package de.splatgames.aether.nodes.ir.pass;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity claims, conjunction-style set coverage and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreservedAnalysesTest {

    @Test
    @DisplayName("all and none expose their exact preservation semantics")
    void exposesSingletonSemantics() {
        final Analysis<Object, Integer> analysis = new NamedAnalysis("a", Set.of());

        assertAll(
                () -> assertThat(PreservedAnalyses.all().preservesAll()).isTrue(),
                () -> assertThat(PreservedAnalyses.all().preserves(analysis)).isTrue(),
                () -> assertThat(PreservedAnalyses.none().preservesAll()).isFalse(),
                () -> assertThat(PreservedAnalyses.none().preserves(analysis)).isFalse(),
                () -> assertThat(PreservedAnalyses.of()).isSameAs(PreservedAnalyses.none()),
                () -> assertThat(PreservedAnalyses.ofSets()).isSameAs(PreservedAnalyses.none()),
                () -> assertThat(PreservedAnalyses.all().and(PreservedAnalyses.none()))
                        .isSameAs(PreservedAnalyses.all()));
    }

    @Test
    @DisplayName("explicit analysis membership uses identity and collapses repeated instances")
    void usesIdentityMembership() {
        final NamedAnalysis first = new NamedAnalysis("same", Set.of());
        final NamedAnalysis equalCopy = new NamedAnalysis("same", Set.of());
        final PreservedAnalyses preserved = PreservedAnalyses.of(first, first);

        assertAll(
                () -> assertThat(first).isEqualTo(equalCopy),
                () -> assertThat(preserved.preserves(first)).isTrue(),
                () -> assertThat(preserved.preserves(equalCopy)).isFalse(),
                () -> assertThat(preserved.toString())
                        .isEqualTo("PreservedAnalyses[analyses=[same], sets=[]]"));
    }

    @Test
    @DisplayName("set claims require every declared set and reject an empty declaration")
    void requiresEveryNonEmptySet() {
        final AnalysisSet first = AnalysisSet.named("first");
        final AnalysisSet second = AnalysisSet.named("second");
        final NamedAnalysis empty = new NamedAnalysis("empty", Set.of());
        final NamedAnalysis both = new NamedAnalysis("both", Set.of(first, second));

        assertAll(
                () -> assertThat(PreservedAnalyses.ofSets(first).preserves(empty)).isFalse(),
                () -> assertThat(PreservedAnalyses.ofSets(first).preserves(both)).isFalse(),
                () -> assertThat(PreservedAnalyses.ofSets(first, second).preserves(both)).isTrue(),
                () -> assertThat(PreservedAnalyses.ofSets(first)
                        .and(PreservedAnalyses.ofSets(second)).preserves(both)).isTrue());
    }

    @Test
    @DisplayName("and unions explicit analyses with explicit and set-based claims")
    void unionsAllClaimKinds() {
        final AnalysisSet set = AnalysisSet.named("s");
        final NamedAnalysis first = new NamedAnalysis("first", Set.of());
        final NamedAnalysis second = new NamedAnalysis("second", Set.of());
        final NamedAnalysis setAnalysis = new NamedAnalysis("set-analysis", Set.of(set));
        final PreservedAnalyses analyses = PreservedAnalyses.of(first).and(PreservedAnalyses.of(second));
        final PreservedAnalyses analysesThenSets = PreservedAnalyses.of(first).and(PreservedAnalyses.ofSets(set));
        final PreservedAnalyses setsThenAnalyses = PreservedAnalyses.ofSets(set).and(PreservedAnalyses.of(first));

        assertAll(
                () -> assertThat(analyses.preserves(first)).isTrue(),
                () -> assertThat(analyses.preserves(second)).isTrue(),
                () -> assertThat(analysesThenSets.preserves(first)).isTrue(),
                () -> assertThat(analysesThenSets.preserves(setAnalysis)).isTrue(),
                () -> assertThat(setsThenAnalyses.preserves(first)).isTrue(),
                () -> assertThat(setsThenAnalyses.preserves(setAnalysis)).isTrue(),
                () -> assertThat(analysesThenSets.toString())
                        .isEqualTo("PreservedAnalyses[analyses=[first], sets=[s]]"));
    }

    @Test
    @DisplayName("factory null checks identify the array or exact element index")
    void rejectsNullFactoryInputs() {
        final Analysis<Object, Integer> analysis = new NamedAnalysis("a", Set.of());
        final AnalysisSet set = AnalysisSet.named("s");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreservedAnalyses.of((Analysis<?, ?>[]) null))
                        .withMessage("analyses"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreservedAnalyses.of(analysis, null))
                        .withMessage("analyses[1] is null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreservedAnalyses.ofSets((AnalysisSet[]) null))
                        .withMessage("sets"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreservedAnalyses.ofSets(set, null))
                        .withMessage("sets[1] is null"));
    }

    @Test
    @DisplayName("invalid set declarations identify null collections and elements")
    void rejectsInvalidSetDeclarations() {
        final LinkedHashSet<AnalysisSet> withNull = new LinkedHashSet<>();
        withNull.add(AnalysisSet.named("valid"));
        withNull.add(null);
        final Analysis<Object, Integer> nullSets = analysisWithSets("null-sets", null);
        final Analysis<Object, Integer> nullElement = analysisWithSets("null-element", withNull);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> PreservedAnalyses.ofSets(AnalysisSet.named("valid"))
                                .preserves(nullSets))
                        .withMessage("analysis null-sets returned null from sets()"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> PreservedAnalyses.none().preserves(nullElement))
                        .withMessage("analysis null-element returned null at sets()[1]"));
    }

    @Test
    @DisplayName("toString renders exact singleton shapes and truncates after eight analyses")
    void rendersBoundedClaims() {
        final Analysis<?, ?>[] analyses = new Analysis<?, ?>[9];
        for (int index = 0; index < analyses.length; index++) {
            analyses[index] = new NamedAnalysis("a" + index, Set.of());
        }

        assertAll(
                () -> assertThat(PreservedAnalyses.all().toString()).isEqualTo("PreservedAnalyses[all]"),
                () -> assertThat(PreservedAnalyses.none().toString()).isEqualTo("PreservedAnalyses[none]"),
                () -> assertThat(PreservedAnalyses.of(analyses).toString()).isEqualTo(
                        "PreservedAnalyses[analyses=[a0, a1, a2, a3, a4, a5, a6, a7, ...], sets=[]]"));
    }

    /**
     * Creates a deliberately contract-breaking analysis for declaration validation.
     *
     * @param name stable test name
     * @param sets returned set, including {@code null}
     * @return the test analysis
     */
    @NotNull
    private static Analysis<Object, Integer> analysisWithSets(@NotNull final String name,
            @Nullable final Set<AnalysisSet> sets) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return name;
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<Object> context,
                    @NotNull final Object unit) {
                return 1;
            }

            @Nullable
            @SuppressWarnings("NullAway")
            @Override
            public Set<AnalysisSet> sets() {
                return sets;
            }
        };
    }

    /**
     * Supplies a record-shaped analysis whose value equality differs from cache identity.
     *
     * @param name stable name
     * @param sets determining sets
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NamedAnalysis(@NotNull String name,
            @NotNull @Unmodifiable Set<AnalysisSet> sets) implements Analysis<Object, Integer> {

        /**
         * Computes one fixed result for claim-only tests.
         *
         * @param context active context
         * @param unit ignored unit
         * @return one
         */
        @NotNull
        @Override
        public Integer compute(@NotNull final AnalysisContext<Object> context,
                @NotNull final Object unit) {
            return 1;
        }
    }
}
