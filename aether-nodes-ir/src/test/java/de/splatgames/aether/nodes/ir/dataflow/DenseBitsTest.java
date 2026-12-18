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

package de.splatgames.aether.nodes.ir.dataflow;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable dense bit-vector values and their canonical representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DenseBitsTest {

    @Test
    @DisplayName("empty values use one canonical instance and expose empty queries")
    void emptyIsCanonical() {
        final DenseBits empty = DenseBits.empty();

        assertAll(
                () -> assertThat(DenseBits.empty()).isSameAs(empty),
                () -> assertThat(DenseBits.of()).isSameAs(empty),
                () -> assertThat(empty.isEmpty()).isTrue(),
                () -> assertThat(empty.cardinality()).isZero(),
                () -> assertThat(empty.get(0)).isFalse(),
                () -> assertThat(empty.nextSetBit(0)).isEqualTo(-1),
                () -> assertThat(empty.toString()).isEqualTo("DenseBits[cardinality=0, bits={}]")
        );
    }

    @Test
    @DisplayName("factory ignores order and duplicate bit indices")
    void factoryCanonicalizesMembership() {
        final DenseBits bits = DenseBits.of(3, 1, 3);
        final ArrayList<Integer> visited = new ArrayList<>();
        bits.forEach(visited::add);

        assertAll(
                () -> assertThat(bits).isEqualTo(DenseBits.of(1, 3)),
                () -> assertThat(bits.cardinality()).isEqualTo(2),
                () -> assertThat(visited).containsExactly(1, 3));
    }

    @Test
    @DisplayName("queries cross word boundaries without shift masking")
    void queriesAcrossWords() {
        final DenseBits bits = DenseBits.of(0, 63, 64, 4095);
        final ArrayList<Integer> visited = new ArrayList<>();
        bits.forEach(visited::add);

        assertAll(
                () -> assertThat(bits.get(0)).isTrue(),
                () -> assertThat(bits.get(63)).isTrue(),
                () -> assertThat(bits.get(64)).isTrue(),
                () -> assertThat(bits.get(4095)).isTrue(),
                () -> assertThat(bits.get(1)).isFalse(),
                () -> assertThat(bits.get(65)).isFalse(),
                () -> assertThat(bits.get(4096)).isFalse(),
                () -> assertThat(bits.nextSetBit(1)).isEqualTo(63),
                () -> assertThat(bits.nextSetBit(4096)).isEqualTo(-1),
                () -> assertThat(visited).containsExactly(0, 63, 64, 4095),
                () -> assertThat(DenseBits.of(64).get(0)).isFalse());
    }

    @Test
    @DisplayName("negative indices and required null arguments are rejected")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DenseBits.of(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DenseBits.empty().get(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DenseBits.empty().with(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DenseBits.empty().without(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DenseBits.empty().nextSetBit(-1))
                        .withMessageContaining("-1"),
                () -> assertThatNullPointerException().isThrownBy(() -> DenseBits.of((int[]) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> DenseBits.empty().union(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> DenseBits.empty().intersection(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> DenseBits.empty().minus(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> DenseBits.empty().forEach(null)));
    }

    @Test
    @DisplayName("unchanged operations reuse the documented operand identities")
    void reusesOperandsWhenUnchanged() {
        final DenseBits subset = DenseBits.of(1, 3);
        final DenseBits superset = DenseBits.of(1, 3, 70);

        assertAll(
                () -> assertThat(subset.with(1)).isSameAs(subset),
                () -> assertThat(subset.without(2)).isSameAs(subset),
                () -> assertThat(superset.union(subset)).isSameAs(superset),
                () -> assertThat(subset.union(superset)).isSameAs(superset),
                () -> assertThat(subset.minus(DenseBits.of(7))).isSameAs(subset),
                () -> assertThat(subset.intersection(superset)).isSameAs(subset));
    }

    @Test
    @DisplayName("operations trim cleared high words and preserve their receivers")
    void operationsRemainCanonicalAndImmutable() {
        final DenseBits high = DenseBits.of(200);
        final DenseBits mixed = DenseBits.of(0, 100);
        final DenseBits intersected = mixed.intersection(DenseBits.of(0));
        final DenseBits reduced = mixed.minus(DenseBits.of(100));

        assertAll(
                () -> assertThat(high.without(200)).isSameAs(DenseBits.empty()),
                () -> assertThat(intersected).isEqualTo(DenseBits.of(0)),
                () -> assertThat(intersected.hashCode()).isEqualTo(DenseBits.of(0).hashCode()),
                () -> assertThat(reduced).isEqualTo(DenseBits.of(0)),
                () -> assertThat(reduced.hashCode()).isEqualTo(DenseBits.of(0).hashCode()),
                () -> assertThat(high).isEqualTo(DenseBits.of(200)),
                () -> assertThat(mixed).isEqualTo(DenseBits.of(0, 100)));
    }

    @Test
    @DisplayName("text output lists at most the first thirty-two members")
    void textIsBounded() {
        DenseBits hundred = DenseBits.empty();
        for (int bit = 0; bit < 100; bit++) {
            hundred = hundred.with(bit);
        }
        final DenseBits captured = hundred;

        assertAll(
                () -> assertThat(DenseBits.of(0, 3, 7).toString())
                        .isEqualTo("DenseBits[cardinality=3, bits={0, 3, 7}]"),
                () -> assertThat(captured.toString()).isEqualTo(
                        "DenseBits[cardinality=100, bits={0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, "
                                + "14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, "
                                + "... and 68 more}]")
        );
    }

    @Test
    @DisplayName("equality is structural and excludes null and unrelated values")
    @SuppressWarnings({"EqualsIncompatibleType", "SelfAssertion"})
    void equalityIsStructural() {
        final DenseBits first = DenseBits.of(2, 70);
        final DenseBits equal = DenseBits.of(70, 2);

        assertAll(
                () -> assertThat(first).isEqualTo(first),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(equal).isEqualTo(first),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(DenseBits.of(2)),
                () -> assertThat(first.equals(null)).isFalse(),
                () -> assertThat(first.equals("bits")).isFalse());
    }

    @Test
    @DisplayName("hashes spread across single-bit and adjacent-bit values")
    void hashesSpreadAcrossSingleWords() {
        final Set<Integer> singles = new HashSet<>();
        final Set<Integer> pairs = new HashSet<>();
        for (int bit = 0; bit < 4_096; bit++) {
            singles.add(DenseBits.of(bit).hashCode());
        }
        for (int bit = 0; bit < 2_048; bit++) {
            pairs.add(DenseBits.of(bit, bit + 1).hashCode());
        }

        assertAll(
                () -> assertThat(singles).hasSize(4_096),
                () -> assertThat(pairs).hasSize(2_048),
                () -> assertThat(DenseBits.of(0).hashCode()).isNotEqualTo(DenseBits.of(32).hashCode()),
                () -> assertThat(DenseBits.of(64).hashCode()).isNotEqualTo(DenseBits.of(96).hashCode()));
    }

    @Test
    @DisplayName("forEach propagates action failures without changing membership")
    void forEachPropagatesFailure() {
        final DenseBits bits = DenseBits.of(1, 2);

        assertThatThrownBy(() -> bits.forEach(value -> {
            throw new IllegalStateException(Integer.toString(value));
        })).isInstanceOf(IllegalStateException.class).hasMessage("1");
        assertThat(bits).isEqualTo(DenseBits.of(1, 2));
    }
}
