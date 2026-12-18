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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractSequentialList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Set;

import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.A;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.B;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.NAMED_IMPORT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.PARENT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.STAR_IMPORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies policy validation, matching, flattened tiers and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolutionPolicyTest {

    @Test
    @DisplayName("policy construction rejects each null argument by parameter name")
    void rejectsNulls() {
        final PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(TestLabels.Ab.class).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResolutionPolicy.of(null, pattern, order))
                        .withMessage("labels"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResolutionPolicy.of(TestLabels.Ab.class, null, order))
                        .withMessage("wellFormed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResolutionPolicy.of(TestLabels.Ab.class, pattern, null))
                        .withMessage("order"));
    }

    @Test
    @DisplayName("policy construction rejects a constant-specific class")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsNonEnumClass() {
        final Class constantClass = TestLabels.Bodied.X.getClass();
        final PathPattern pattern = PathPattern.label(TestLabels.Bodied.X);
        final LabelOrder order = LabelOrder.builder(TestLabels.Bodied.class).build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ResolutionPolicy.of(constantClass, pattern, order))
                .withMessageContaining("not an enum")
                .withMessageContaining(constantClass.getName());
    }

    @Test
    @DisplayName("a policy rejects an enum with 65 constants before compilation")
    void rejectsSixtyFiveLabels() {
        final PathPattern<TestLabels.L65> pattern = PathPattern.label(TestLabels.L65.L00);
        final LabelOrder<TestLabels.L65> order = LabelOrder.builder(TestLabels.L65.class).build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ResolutionPolicy.of(TestLabels.L65.class, pattern, order))
                .withMessage("at most 64 labels, " + TestLabels.L65.class.getName() + " has 65");
    }

    @Test
    @DisplayName("a policy accepts an enum with exactly 64 constants")
    void acceptsSixtyFourLabels() {
        final ResolutionPolicy<TestLabels.L64> policy = ResolutionPolicy.of(
                TestLabels.L64.class,
                PathPattern.label(TestLabels.L64.L63),
                LabelOrder.builder(TestLabels.L64.class).build());

        assertAll(
                () -> assertThat(policy.labelCount()).isEqualTo(64),
                () -> assertThat(policy.accepts(List.of(TestLabels.L64.L63))).isTrue());
    }

    @Test
    @DisplayName("a policy rejects a label order for another enum")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsOrderOfAnotherEnum() {
        final PathPattern pattern = PathPattern.label(A);
        final LabelOrder order = LabelOrder.builder(TestLabels.Label.class).build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ResolutionPolicy.of(TestLabels.Ab.class, pattern, order))
                .withMessageContaining(TestLabels.Label.class.getName())
                .withMessageContaining(TestLabels.Ab.class.getName());
    }

    @Test
    @DisplayName("a policy rejects a path pattern for another enum without a class-cast failure")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsPatternOfAnotherEnum() {
        final PathPattern pattern = PathPattern.label(PARENT);
        final LabelOrder order = LabelOrder.builder(TestLabels.Ab.class).build();
        final Class<TestLabels.Ab> pollutedClass = (Class) TestLabels.Label.class;
        final LabelOrder<TestLabels.Ab> pollutedOrder = (LabelOrder) LabelOrder.builder(TestLabels.Label.class).build();
        final PathPattern<TestLabels.Ab> pollutedPattern = (PathPattern) PathPattern.label(A);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResolutionPolicy.of(TestLabels.Ab.class, pattern, order))
                        .withMessageContaining(TestLabels.Label.class.getName())
                        .withMessageContaining(TestLabels.Ab.class.getName()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResolutionPolicy.of(pollutedClass, pollutedPattern, pollutedOrder))
                        .withMessageContaining(TestLabels.Ab.class.getName())
                        .withMessageContaining(TestLabels.Label.class.getName()));
    }

    @Test
    @DisplayName("an empty enum and empty pattern produce one accepting state")
    void emptyEnumPolicy() {
        final LabelOrder<TestLabels.None> order = LabelOrder.builder(TestLabels.None.class).build();
        final ResolutionPolicy<TestLabels.None> policy = ResolutionPolicy.of(
                TestLabels.None.class,
                PathPattern.empty(),
                order);

        assertAll(
                () -> assertThat(policy.stateCount()).isEqualTo(1),
                () -> assertThat(policy.accepts(List.of())).isTrue(),
                () -> assertThat(policy.automatonTable()).isEqualTo("0*:\n"));
    }

    @Test
    @DisplayName("accepts follows parent-star and optional-import language exactly")
    void acceptsFollowsThePattern() {
        final ResolutionPolicy<TestLabels.Label> policy = lexicalPolicy();

        assertAll(
                () -> assertThat(policy.accepts(List.of())).isTrue(),
                () -> assertThat(policy.accepts(List.of(PARENT))).isTrue(),
                () -> assertThat(policy.accepts(List.of(PARENT, PARENT, NAMED_IMPORT))).isTrue(),
                () -> assertThat(policy.accepts(List.of(STAR_IMPORT))).isTrue(),
                () -> assertThat(policy.accepts(List.of(NAMED_IMPORT, PARENT))).isFalse(),
                () -> assertThat(policy.accepts(List.of(NAMED_IMPORT, STAR_IMPORT))).isFalse());
    }

    @Test
    @DisplayName("accepts consumes sequential lists without indexed reads")
    void acceptsIteratesWithoutIndexedReads() {
        final List<TestLabels.Label> path = new IterationOnlyList<>(List.of(PARENT, PARENT, NAMED_IMPORT));

        assertThat(lexicalPolicy().accepts(path)).isTrue();
    }

    @Test
    @DisplayName("accepts rejects a null path element when the automaton reaches it")
    void acceptsRejectsNullElement() {
        final List<TestLabels.Label> path = Arrays.asList(PARENT, null);

        assertThatNullPointerException()
                .isThrownBy(() -> lexicalPolicy().accepts(path))
                .withMessage("path element");
    }

    @Test
    @DisplayName("accepts rejects a foreign label before a dead transition")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void acceptsRejectsForeignElementBeforeDeadStep() {
        final ResolutionPolicy policy = lexicalPolicy();
        final List path = List.of(A);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> policy.accepts(path))
                .withMessageContaining(TestLabels.Ab.class.getName())
                .withMessageContaining(TestLabels.Label.class.getName());
    }

    @Test
    @DisplayName("accepts returns at the dead state without inspecting later elements")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void acceptsStopsAtDeadState() {
        final ResolutionPolicy policy = lexicalPolicy();
        final List path = List.of(NAMED_IMPORT, PARENT, A);

        assertThat(policy.accepts(path)).isFalse();
    }

    @Test
    @DisplayName("the flattened tier arrays preserve ordinal ordering and declarations position")
    void tiersFlattened() {
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .tier(NAMED_IMPORT)
                .declarationsWith()
                .tier(STAR_IMPORT)
                .tier(PARENT)
                .build();
        final ResolutionPolicy<TestLabels.Label> policy = ResolutionPolicy.of(
                TestLabels.Label.class,
                PathPattern.empty(),
                order);

        assertAll(
                () -> assertThat(policy.tierCount()).isEqualTo(4),
                () -> assertThat(policy.declarationsTier()).isEqualTo(1),
                () -> assertThat(policy.tierOfOrdinal(PARENT.ordinal())).isEqualTo(3),
                () -> assertThat(policy.tierOfOrdinal(NAMED_IMPORT.ordinal())).isZero(),
                () -> assertThat(policy.tierOfOrdinal(STAR_IMPORT.ordinal())).isEqualTo(2),
                () -> assertThat(policy.tierSize(0)).isEqualTo(1),
                () -> assertThat(policy.tierLabelOrdinal(0, 0)).isEqualTo(NAMED_IMPORT.ordinal()),
                () -> assertThat(policy.tierSize(1)).isZero(),
                () -> assertThat(policy.tierLabelOrdinal(2, 0)).isEqualTo(STAR_IMPORT.ordinal()),
                () -> assertThat(policy.tierLabelOrdinal(3, 0)).isEqualTo(PARENT.ordinal()));
    }

    @Test
    @DisplayName("policy accessors return the exact source values")
    void accessorsReturnInputs() {
        final PathPattern<TestLabels.Ab> pattern = PathPattern.label(A).star();
        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(TestLabels.Ab.class).declarationsWith().build();
        final ResolutionPolicy<TestLabels.Ab> policy = ResolutionPolicy.of(TestLabels.Ab.class, pattern, order);

        assertAll(
                () -> assertThat(policy.labels()).isSameAs(TestLabels.Ab.class),
                () -> assertThat(policy.pattern()).isSameAs(pattern),
                () -> assertThat(policy.order()).isSameAs(order));
    }

    @Test
    @DisplayName("policies compare structurally and hash apart across distinct source patterns")
    void equalityIsStructural() {
        final PathPattern<TestLabels.Ab> firstPattern = PathPattern.label(A).star()
                .then(PathPattern.label(B).optional());
        final PathPattern<TestLabels.Ab> equalPattern = PathPattern.label(A).star()
                .then(PathPattern.label(B).optional());
        final LabelOrder<TestLabels.Ab> firstOrder = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith()
                .tier(A)
                .tier(B)
                .build();
        final LabelOrder<TestLabels.Ab> equalOrder = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith()
                .tier(A)
                .tier(B)
                .build();
        final ResolutionPolicy<TestLabels.Ab> first = ResolutionPolicy.of(
                TestLabels.Ab.class, firstPattern, firstOrder);
        final ResolutionPolicy<TestLabels.Ab> equal = ResolutionPolicy.of(
                TestLabels.Ab.class, equalPattern, equalOrder);
        final ResolutionPolicy<TestLabels.Ab> differentOrder = ResolutionPolicy.of(
                TestLabels.Ab.class,
                equalPattern,
                LabelOrder.builder(TestLabels.Ab.class).tier(A).declarationsWith().tier(B).build());
        final List<PathPattern<TestLabels.Ab>> patterns = List.of(
                PathPattern.empty(),
                PathPattern.label(A),
                PathPattern.label(B),
                PathPattern.anyOf(A, B),
                PathPattern.label(A).star(),
                PathPattern.label(B).plus(),
                PathPattern.label(A).then(PathPattern.label(B)),
                PathPattern.label(A).or(PathPattern.label(B)));
        final Set<Integer> hashes = new HashSet<>();
        for (final PathPattern<TestLabels.Ab> pattern : patterns) {
            hashes.add(ResolutionPolicy.of(TestLabels.Ab.class, pattern, firstOrder).hashCode());
        }

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()).isEqualTo(-1_106_259_981),
                () -> assertThat(first).isNotEqualTo(differentOrder).isNotEqualTo("policy").isNotEqualTo(null),
                () -> assertThat(hashes).hasSameSizeAs(patterns));
    }

    @Test
    @DisplayName("policy rendering contains the literal lexical pattern and tier order")
    void toStringIsBounded() {
        assertThat(lexicalPolicy()).hasToString(
                "ResolutionPolicy[labels=Label, states=3, pattern=PARENT* (NAMED_IMPORT | STAR_IMPORT)?, "
                        + "order=LabelOrder[{declarations} < {NAMED_IMPORT} < {STAR_IMPORT} < {PARENT}]]");
    }

    @Test
    @DisplayName("accepts rejects a null path before automaton traversal")
    void acceptsRejectsNullPath() {
        assertThatNullPointerException()
                .isThrownBy(() -> lexicalPolicy().accepts(null))
                .withMessage("path");
    }

    /**
     * Creates the lexical policy used throughout matching and tier tests.
     *
     * @return a compiled parent-star and optional-import policy
     */
    @NotNull
    private static ResolutionPolicy<TestLabels.Label> lexicalPolicy() {
        final PathPattern<TestLabels.Label> pattern = PathPattern.label(PARENT).star()
                .then(PathPattern.anyOf(NAMED_IMPORT, STAR_IMPORT).optional());
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .declarationsWith()
                .tier(NAMED_IMPORT)
                .tier(STAR_IMPORT)
                .tier(PARENT)
                .build();
        return ResolutionPolicy.of(TestLabels.Label.class, pattern, order);
    }

    /**
     * Wraps a list whose iterator works but whose indexed accessor fails.
     *
     * @param <E> the element type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IterationOnlyList<E> extends AbstractSequentialList<E> {

        /**
         * Delegate providing sequential iteration.
         */
        @NotNull
        private final List<E> delegate;

        /**
         * Creates an iteration-only wrapper.
         *
         * @param delegate the immutable delegate
         */
        private IterationOnlyList(@NotNull final List<E> delegate) {
            this.delegate = List.copyOf(delegate);
        }

        /**
         * Returns the delegate size.
         *
         * @return the number of elements
         */
        @Override
        public int size() {
            return this.delegate.size();
        }

        /**
         * Returns a sequential iterator from the requested position.
         *
         * @param index the starting position
         * @return the delegate iterator
         */
        @NotNull
        @Override
        public ListIterator<E> listIterator(final int index) {
            return this.delegate.listIterator(index);
        }

        /**
         * Rejects indexed access so a tested operation must use iteration.
         *
         * @param index the forbidden index
         * @return never returns normally
         * @throws AssertionError on every call
         */
        @NotNull
        @Override
        public E get(final int index) {
            throw new AssertionError("indexed list access at " + index);
        }
    }
}
