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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies flat values, operations, ordering and lattice laws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlatTest {

    @Test
    @DisplayName("flat join and meet preserve equal known operands and collapse unequal ones")
    void joinsAndMeetsKnownValues() {
        final Lattice<Flat<Integer>> lattice = Flat.lattice();
        final Flat<Integer> one = Flat.known(1);
        final Flat<Integer> otherOne = Flat.known(1);
        final Flat<Integer> two = Flat.known(2);

        assertAll(
                () -> assertThat(lattice.join(one, otherOne)).isSameAs(one),
                () -> assertThat(lattice.join(one, two)).isEqualTo(Flat.top()),
                () -> assertThat(lattice.meet(one, two)).isEqualTo(Flat.bottom()),
                () -> assertThat(lattice.join(Flat.bottom(), one)).isSameAs(one),
                () -> assertThat(lattice.meet(Flat.top(), one)).isSameAs(one));
    }

    @Test
    @DisplayName("known equality follows boxed Double equality exactly")
    void usesValueEqualityExactly() {
        final Lattice<Flat<Double>> lattice = Flat.lattice();

        assertAll(
                () -> assertThat(lattice.join(Flat.known(0.0), Flat.known(-0.0))).isEqualTo(Flat.top()),
                () -> assertThat(lattice.join(Flat.known(Double.NaN), Flat.known(Double.NaN)))
                        .isEqualTo(Flat.known(Double.NaN)));
    }

    @Test
    @DisplayName("bottom and top compare across generic arguments and hash apart deterministically")
    void comparesAndHashesNullaryVariants() {
        final Flat.Bottom<String> stringBottom = new Flat.Bottom<>();
        final Flat.Bottom<Integer> integerBottom = new Flat.Bottom<>();
        final Flat.Top<String> stringTop = new Flat.Top<>();
        final Flat.Top<Integer> integerTop = new Flat.Top<>();

        assertAll(
                () -> assertThat(stringBottom).isEqualTo(integerBottom),
                () -> assertThat(stringTop).isEqualTo(integerTop),
                () -> assertThat(stringBottom.hashCode()).isEqualTo(0x0B07_7031),
                () -> assertThat(stringTop.hashCode()).isEqualTo(0x7090_0070),
                () -> assertThat(stringBottom.hashCode()).isNotEqualTo(stringTop.hashCode()),
                () -> assertThat(Flat.lattice()).hasToString("Flat.lattice()"));
    }

    @Test
    @DisplayName("known values and lattice operations reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        final Lattice<Flat<Integer>> lattice = Flat.lattice();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Flat.known(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Flat.Known<>(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.join(null, Flat.bottom()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.join(Flat.bottom(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.meet(null, Flat.top()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.meet(Flat.top(), null))
                        .withMessage("b"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.leq(null, Flat.top()))
                        .withMessage("a"),
                () -> assertThatNullPointerException().isThrownBy(() -> lattice.leq(Flat.bottom(), null))
                        .withMessage("b"));
    }

    @Test
    @DisplayName("the flat lattice satisfies join, meet, order and absorption laws")
    void satisfiesLatticeLaws() {
        final Lattice<Flat<Integer>> lattice = Flat.lattice();
        final List<Flat<Integer>> values = List.of(Flat.bottom(), Flat.known(1), Flat.known(2), Flat.top());

        assertLatticeLaws(lattice, values);
    }

    /**
     * Checks all lattice laws over an enumerated finite sample.
     *
     * @param lattice the lattice under test
     * @param values the complete sample carrier
     * @param <T> the element type
     */
    private static <T> void assertLatticeLaws(@NotNull final Lattice<T> lattice,
                                               @NotNull final List<T> values) {
        for (final T a : values) {
            assertThat(lattice.join(lattice.bottom(), a)).isEqualTo(a);
            assertThat(lattice.meet(lattice.top(), a)).isEqualTo(a);
            assertThat(lattice.join(a, a)).isEqualTo(a);
            assertThat(lattice.meet(a, a)).isEqualTo(a);
            for (final T b : values) {
                assertThat(lattice.join(a, b)).isEqualTo(lattice.join(b, a));
                assertThat(lattice.meet(a, b)).isEqualTo(lattice.meet(b, a));
                assertThat(lattice.leq(a, b)).isEqualTo(lattice.join(a, b).equals(b));
                assertThat(lattice.join(a, lattice.meet(a, b))).isEqualTo(a);
                assertThat(lattice.meet(a, lattice.join(a, b))).isEqualTo(a);
                for (final T c : values) {
                    assertThat(lattice.join(lattice.join(a, b), c))
                            .isEqualTo(lattice.join(a, lattice.join(b, c)));
                    assertThat(lattice.meet(lattice.meet(a, b), c))
                            .isEqualTo(lattice.meet(a, lattice.meet(b, c)));
                }
            }
        }
    }
}
