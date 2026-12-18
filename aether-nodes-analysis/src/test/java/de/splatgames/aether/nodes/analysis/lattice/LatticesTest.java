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

package de.splatgames.aether.nodes.analysis.lattice;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies collection factories, ordering, validation and semilattice laws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LatticesTest {

    @Test
    @DisplayName("union returns a fresh unmodifiable insertion-ordered set")
    void unionsInOperandOrder() {
        final JoinSemilattice<Set<String>> union = Lattices.union();
        final Set<String> first = orderedSet("b", "a");
        final Set<String> second = orderedSet("a", "c");

        final Set<String> result = union.join(first, second);
        final Set<String> emptyJoin = union.join(Set.of(), first);

        assertAll(
                () -> assertThat(List.copyOf(result)).containsExactly("b", "a", "c"),
                () -> assertThat(result).isEqualTo(Set.of("a", "b", "c")),
                () -> assertThat(emptyJoin).isEqualTo(first).isNotSameAs(first),
                () -> assertThatThrownBy(() -> result.add("d"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(union).hasToString("Lattices.union()"));
    }

    @Test
    @DisplayName("union rejects null operands and null elements")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void unionRejectsNulls() {
        final JoinSemilattice<Set<String>> union = Lattices.union();
        final HashSet<String> withNull = new HashSet<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> union.join(null, Set.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> union.join(Set.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> union.join(withNull, Set.of()))
                        .withMessage("element"),
                () -> assertThatNullPointerException().isThrownBy(() -> union.leq(null, Set.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> union.leq(Set.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> union.leq(Set.of(), withNull))
                        .withMessage("element"));
    }

    @Test
    @DisplayName("power set copies its universe and retains one stable top instance")
    void copiesPowerSetUniverse() {
        final LinkedHashSet<String> universe = new LinkedHashSet<>(List.of("a", "b", "c"));
        final Lattice<Set<String>> lattice = Lattices.powerSet(universe);
        universe.add("later");

        assertAll(
                () -> assertThat(List.copyOf(lattice.top())).containsExactly("a", "b", "c"),
                () -> assertThat(lattice.top()).isSameAs(lattice.top()),
                () -> assertThat(lattice.meet(orderedSet("c", "a"), orderedSet("a", "b")))
                        .containsExactly("a"),
                () -> assertThat(lattice).hasToString("Lattices.powerSet(3 elements)"),
                () -> assertThat(Lattices.powerSet(Set.of()).top())
                        .isEqualTo(Lattices.powerSet(Set.of()).bottom()));
    }

    @Test
    @DisplayName("power set rejects null universes, operands and elements")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void powerSetRejectsNulls() {
        final HashSet<String> nullUniverse = new HashSet<>();
        nullUniverse.add(null);
        final HashSet<String> nullElement = new HashSet<>();
        nullElement.add(null);
        final Lattice<Set<String>> lattice = Lattices.powerSet(Set.of("a"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Lattices.powerSet(null))
                        .withMessage("universe"),
                () -> assertThatNullPointerException().isThrownBy(() -> Lattices.powerSet(nullUniverse))
                        .withMessage("element"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.join(null, Set.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.join(Set.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.meet(null, Set.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.meet(Set.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.leq(null, Set.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.leq(Set.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.join(nullElement, Set.of()))
                        .withMessage("element"));
    }

    @Test
    @DisplayName("power set rejects every operand element outside its universe")
    void powerSetValidatesMembershipForEveryOperation() {
        final Lattice<Set<String>> lattice = Lattices.powerSet(orderedSet("a", "b"));
        final Set<String> outside = orderedSet("x");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> lattice.join(Set.of(), outside))
                        .withMessage("element x is not in the universe"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> lattice.meet(outside, Set.of()))
                        .withMessage("element x is not in the universe"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> lattice.leq(Set.of(), outside))
                        .withMessage("element x is not in the universe"));
    }

    @Test
    @DisplayName("pointwise operations treat explicit component-bottom entries as missing")
    void normalizesExplicitPointwiseBottomEntries() {
        final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
        final Map<String, Flat<Integer>> explicitBottom = Map.of("c", Flat.bottom());

        assertAll(
                () -> assertThat(pointwise.join(explicitBottom, Map.of())).isEqualTo(Map.of()),
                () -> assertThat(pointwise.join(Map.of(), explicitBottom)).isEqualTo(Map.of()),
                () -> assertThat(pointwise.leq(explicitBottom, Map.of())).isTrue(),
                () -> assertThat(pointwise.leq(Map.of(), explicitBottom)).isTrue());
    }

    @Test
    @DisplayName("pointwise join follows key order for canonical finite maps")
    void joinsCanonicalPointwiseMaps() {
        final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
        final LinkedHashMap<String, Flat<Integer>> first = new LinkedHashMap<>();
        first.put("a", Flat.known(1));
        final LinkedHashMap<String, Flat<Integer>> second = new LinkedHashMap<>();
        second.put("a", Flat.known(2));
        second.put("b", Flat.known(3));

        final Map<String, Flat<Integer>> result = pointwise.join(first, second);

        assertAll(
                () -> assertThat(new ArrayList<>(result.keySet())).containsExactly("a", "b"),
                () -> assertThat(result).containsEntry("a", Flat.top()).containsEntry("b", Flat.known(3)),
                () -> assertThat(pointwise.leq(Map.of("a", Flat.known(1)), Map.of())).isFalse(),
                () -> assertThat(pointwise.leq(Map.of(), result)).isTrue(),
                () -> assertThatThrownBy(() -> result.put("x", Flat.top()))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(pointwise).hasToString("Lattices.pointwise"));
    }

    @Test
    @DisplayName("pointwise operations reject null maps, keys and values")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void pointwiseRejectsNulls() {
        final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
        final HashMap<String, Flat<Integer>> nullKey = new HashMap<>();
        nullKey.put(null, Flat.bottom());
        final HashMap<String, Flat<Integer>> nullValue = new HashMap<>();
        nullValue.put("x", null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Lattices.pointwise(null))
                        .withMessage("values"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.join(null, Map.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.join(Map.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.join(nullKey, Map.of()))
                        .withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.leq(null, Map.of()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.leq(Map.of(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> pointwise.leq(Map.of(), nullValue))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("pointwise names null component callback results")
    void pointwiseNamesBrokenCallbacks() {
        final JoinSemilattice<Map<String, Integer>> nullBottom = Lattices.pointwise(
                new NullSemilattice(true, false));
        final JoinSemilattice<Map<String, Integer>> nullJoin = Lattices.pointwise(
                new NullSemilattice(false, true));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> nullBottom.join(Map.of(), Map.of("x", 1)))
                        .withMessage("values.bottom returned null"),
                () -> assertThatNullPointerException().isThrownBy(() -> nullBottom.leq(Map.of(), Map.of()))
                        .withMessage("values.bottom returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> nullJoin.join(Map.of("x", 1), Map.of("x", 2)))
                        .withMessage("values.join returned null"));
    }

    @Test
    @DisplayName("union and power-set operations satisfy their finite carrier laws")
    void collectionLatticesSatisfyLaws() {
        final List<Set<String>> subsets = subsets();
        assertJoinLaws(Lattices.union(), subsets);
        assertLatticeLaws(Lattices.powerSet(orderedSet("a", "b", "c")), subsets);
    }

    @Test
    @DisplayName("pointwise flat operations satisfy semilattice laws on two keys")
    void pointwiseSatisfiesLaws() {
        final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
        final List<Map<String, Flat<Integer>>> values = List.of(
                Map.of(),
                Map.of("x", Flat.known(1)),
                Map.of("x", Flat.known(2)),
                Map.of("x", Flat.top()),
                Map.of("y", Flat.known(1)),
                Map.of("y", Flat.known(2)),
                Map.of("y", Flat.top()),
                Map.of("x", Flat.known(1), "y", Flat.known(1)),
                Map.of("x", Flat.known(1), "y", Flat.known(2)),
                Map.of("x", Flat.known(1), "y", Flat.top()),
                Map.of("x", Flat.known(2), "y", Flat.known(1)),
                Map.of("x", Flat.known(2), "y", Flat.known(2)),
                Map.of("x", Flat.known(2), "y", Flat.top()),
                Map.of("x", Flat.top(), "y", Flat.known(1)),
                Map.of("x", Flat.top(), "y", Flat.known(2)),
                Map.of("x", Flat.top(), "y", Flat.top()));

        assertJoinLaws(pointwise, values);
    }

    /**
     * Creates an insertion-ordered mutable set for order-sensitive fixtures.
     *
     * @param values the elements in desired order
     * @param <E> the element type
     * @return a linked set containing the values
     */
    @SafeVarargs
    @NotNull
    private static <E> Set<E> orderedSet(@NotNull final E... values) {
        return new LinkedHashSet<>(List.of(values));
    }

    /**
     * Enumerates all subsets of three ordered elements.
     *
     * @return eight insertion-ordered subsets
     */
    @NotNull
    private static List<Set<String>> subsets() {
        return List.of(
                Set.of(),
                orderedSet("a"),
                orderedSet("b"),
                orderedSet("c"),
                orderedSet("a", "b"),
                orderedSet("a", "c"),
                orderedSet("b", "c"),
                orderedSet("a", "b", "c"));
    }

    /**
     * Checks join, order and bottom laws over a finite sample.
     *
     * @param lattice the semilattice under test
     * @param values the sample carrier
     * @param <T> the element type
     */
    private static <T> void assertJoinLaws(@NotNull final JoinSemilattice<T> lattice,
                                           @NotNull final List<T> values) {
        for (final T a : values) {
            assertThat(lattice.join(lattice.bottom(), a)).isEqualTo(a);
            assertThat(lattice.join(a, a)).isEqualTo(a);
            for (final T b : values) {
                assertThat(lattice.join(a, b)).isEqualTo(lattice.join(b, a));
                assertThat(lattice.leq(a, b)).isEqualTo(lattice.join(a, b).equals(b));
                for (final T c : values) {
                    assertThat(lattice.join(lattice.join(a, b), c))
                            .isEqualTo(lattice.join(a, lattice.join(b, c)));
                }
            }
        }
    }

    /**
     * Checks meet and absorption in addition to all join laws.
     *
     * @param lattice the lattice under test
     * @param values the sample carrier
     * @param <T> the element type
     */
    private static <T> void assertLatticeLaws(@NotNull final Lattice<T> lattice,
                                              @NotNull final List<T> values) {
        assertJoinLaws(lattice, values);
        for (final T a : values) {
            assertThat(lattice.meet(lattice.top(), a)).isEqualTo(a);
            assertThat(lattice.meet(a, a)).isEqualTo(a);
            for (final T b : values) {
                assertThat(lattice.meet(a, b)).isEqualTo(lattice.meet(b, a));
                assertThat(lattice.join(a, lattice.meet(a, b))).isEqualTo(a);
                assertThat(lattice.meet(a, lattice.join(a, b))).isEqualTo(a);
                for (final T c : values) {
                    assertThat(lattice.meet(lattice.meet(a, b), c))
                            .isEqualTo(lattice.meet(a, lattice.meet(b, c)));
                }
            }
        }
    }

    /**
     * Deliberately violates one component callback contract for validation tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings({"NullAway", "ReturnMissingNullable"})
    private static final class NullSemilattice implements JoinSemilattice<Integer> {

        /**
         * Whether bottom returns null.
         */
        private final boolean nullBottom;

        /**
         * Whether join returns null.
         */
        private final boolean nullJoin;

        /**
         * Selects the callback contract to violate.
         *
         * @param nullBottom whether bottom returns null
         * @param nullJoin whether join returns null
         */
        NullSemilattice(final boolean nullBottom, final boolean nullJoin) {
            this.nullBottom = nullBottom;
            this.nullJoin = nullJoin;
        }

        /**
         * Returns zero or deliberately returns null.
         *
         * @return zero, or null for the contract test
         */
        @NotNull
        @Override
        public Integer bottom() {
            return this.nullBottom ? null : 0;
        }

        /**
         * Returns the maximum or deliberately returns null.
         *
         * @param a the first value
         * @param b the second value
         * @return their maximum, or null for the contract test
         */
        @NotNull
        @Override
        public Integer join(@NotNull final Integer a, @NotNull final Integer b) {
            return this.nullJoin ? null : Math.max(a, b);
        }

        /**
         * Compares integer values.
         *
         * @param a the possible lower value
         * @param b the possible upper value
         * @return whether {@code a <= b}
         */
        @Override
        public boolean leq(@NotNull final Integer a, @NotNull final Integer b) {
            return a <= b;
        }
    }
}
