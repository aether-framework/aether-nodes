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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies registry-bound immutable bitset membership, algebra, equality and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindSetTest {

    @Test
    @DisplayName("empty creates a registry-bound canonical empty set")
    void createsEmptySet() {
        final KindRegistry registry = KindRegistry.create();
        final KindSet first = KindSet.empty(registry);
        final KindSet equal = KindSet.empty(registry);
        final KindSet isolated = KindSet.empty(KindRegistry.create());

        assertAll(
                () -> assertThat(first.registry()).isSameAs(registry),
                () -> assertThat(first.isEmpty()).isTrue(),
                () -> assertThat(first.size()).isZero(),
                () -> assertThat(first.toList()).isEmpty(),
                () -> assertThat(first).hasToString("{}"),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(isolated),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("{}"));
    }

    @Test
    @DisplayName("hashes spread across single-kind and adjacent-kind sets")
    void hashesSpreadAcrossSingleWords() {
        final KindRegistry registry = KindRegistry.create();
        final List<SyntaxKind> kinds = new ArrayList<>(4_096);
        for (int id = 0; id < 4_096; id++) {
            kinds.add(registry.register("hash", "K" + id, KindSpec.token()));
        }
        final Set<Integer> singles = new HashSet<>();
        final Set<Integer> pairs = new HashSet<>();
        for (int id = 0; id < 4_096; id++) {
            singles.add(KindSet.of(kinds.get(id)).hashCode());
        }
        for (int id = 0; id < 2_048; id++) {
            pairs.add(KindSet.of(kinds.get(id), kinds.get(id + 1)).hashCode());
        }

        assertAll(
                () -> assertThat(singles).hasSize(4_096),
                () -> assertThat(pairs).hasSize(2_048),
                () -> assertThat(KindSet.of(kinds.get(0)).hashCode())
                        .isNotEqualTo(KindSet.of(kinds.get(32)).hashCode()),
                () -> assertThat(KindSet.of(kinds.get(64)).hashCode())
                        .isNotEqualTo(KindSet.of(kinds.get(96)).hashCode()));
    }

    @Test
    @DisplayName("of removes duplicates and lists members by ascending id")
    void createsSetFromKinds() {
        final KindSet set = CalcKind.KINDS.setOf(CalcKind.STAR, CalcKind.PLUS, CalcKind.STAR);

        assertAll(
                () -> assertThat(set.size()).isEqualTo(2),
                () -> assertThat(set.isEmpty()).isFalse(),
                () -> assertThat(set.toList()).containsExactly(
                        CalcKind.KINDS.kind(CalcKind.PLUS),
                        CalcKind.KINDS.kind(CalcKind.STAR)),
                () -> assertThat(set).hasToString("{PLUS, STAR}"),
                () -> assertThat(set.contains(CalcKind.KINDS.kind(CalcKind.PLUS))).isTrue(),
                () -> assertThat(set.contains(CalcKind.KINDS.kind(CalcKind.MINUS))).isFalse());
    }

    @Test
    @DisplayName("copyOf traverses a linked collection once and retains ascending id order")
    void copiesCollection() {
        final LinkedHashSet<SyntaxKind> input = new LinkedHashSet<>();
        input.add(CalcKind.KINDS.kind(CalcKind.STAR));
        input.add(CalcKind.KINDS.kind(CalcKind.PLUS));

        final KindSet set = KindSet.copyOf(input);

        assertThat(set.toList()).containsExactly(
                CalcKind.KINDS.kind(CalcKind.PLUS),
                CalcKind.KINDS.kind(CalcKind.STAR));
    }

    @Test
    @DisplayName("containsId is false for negative and unrepresented ids without a registry check")
    void checksRawIdsWithoutThrowing() {
        final KindSet set = KindSet.of(CalcKind.KINDS.kind(CalcKind.PLUS));

        assertAll(
                () -> assertThat(set.containsId(5)).isTrue(),
                () -> assertThat(set.containsId(-1)).isFalse(),
                () -> assertThat(set.containsId(Integer.MIN_VALUE)).isFalse(),
                () -> assertThat(set.containsId(64)).isFalse(),
                () -> assertThat(set.containsId(99_999)).isFalse(),
                () -> assertThat(set.containsId(Integer.MAX_VALUE)).isFalse());
    }

    @Test
    @DisplayName("ids 63 and 64 occupy adjacent words without aliasing")
    void handlesWordBoundary() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind[] kinds = registerKinds(registry, 65);
        final KindSet set = KindSet.of(kinds[63], kinds[64]);

        assertAll(
                () -> assertThat(set.containsId(62)).isFalse(),
                () -> assertThat(set.containsId(63)).isTrue(),
                () -> assertThat(set.containsId(64)).isTrue(),
                () -> assertThat(set.words()).hasSize(2));
    }

    @Test
    @DisplayName("the highest registry id occupies the 1024th bitset word")
    void handlesMaximumId() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind[] kinds = registerKinds(registry, KindRegistry.MAX_KINDS);
        final KindSet set = KindSet.of(kinds[65_534]);

        assertAll(
                () -> assertThat(set.containsId(65_534)).isTrue(),
                () -> assertThat(set.containsId(65_533)).isFalse(),
                () -> assertThat(set.words()).hasSize(1_024),
                () -> assertThat(set.toList()).containsExactly(kinds[65_534]));
    }

    @Test
    @DisplayName("with without and union return new values without mutating operands")
    void performsImmutableSetAlgebra() {
        final SyntaxKind plus = CalcKind.KINDS.kind(CalcKind.PLUS);
        final SyntaxKind minus = CalcKind.KINDS.kind(CalcKind.MINUS);
        final SyntaxKind star = CalcKind.KINDS.kind(CalcKind.STAR);
        final KindSet left = KindSet.of(plus);
        final KindSet right = KindSet.of(star);
        final KindSet withMinus = left.with(minus);
        final KindSet withoutMinus = withMinus.without(minus);
        final KindSet union = left.union(right);

        assertAll(
                () -> assertThat(left.toList()).containsExactly(plus),
                () -> assertThat(right.toList()).containsExactly(star),
                () -> assertThat(withMinus.toList()).containsExactly(plus, minus),
                () -> assertThat(withoutMinus).isEqualTo(left),
                () -> assertThat(withoutMinus.hashCode()).isEqualTo(left.hashCode()),
                () -> assertThat(union.toList()).containsExactly(plus, star),
                () -> assertThat(left.with(plus)).isNotSameAs(left),
                () -> assertThat(left.without(star)).isNotSameAs(left),
                () -> assertThat(left.union(KindSet.empty(left.registry()))).isNotSameAs(left));
    }

    @Test
    @DisplayName("trailing zero words are removed after clearing the highest member")
    void canonicalizesTrailingZeroWords() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind[] kinds = registerKinds(registry, 65);
        final KindSet original = KindSet.of(kinds[0], kinds[64]);
        final KindSet cleared = original.without(kinds[64]);
        final KindSet expected = KindSet.of(kinds[0]);

        assertAll(
                () -> assertThat(cleared.words()).hasSize(1),
                () -> assertThat(cleared).isEqualTo(expected),
                () -> assertThat(cleared.hashCode()).isEqualTo(expected.hashCode()));
    }

    @Test
    @DisplayName("kinds registered after construction are not members")
    void doesNotIncludeLateKinds() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind first = registry.register("x", "A", KindSpec.token());
        final KindSet set = KindSet.of(first);
        final SyntaxKind late = registry.register("x", "B", KindSpec.token());

        assertAll(
                () -> assertThat(set.contains(late)).isFalse(),
                () -> assertThat(set.containsId(late.id())).isFalse());
    }

    @Test
    @DisplayName("mixing registry identities reports the stable offending-kind and set messages")
    void rejectsMixedRegistries() {
        final SyntaxKind first = KindRegistry.create().register("one", "A", KindSpec.token());
        final SyntaxKind foreign = KindRegistry.create().register("two", "B", KindSpec.token());
        final KindSet set = KindSet.of(first);
        final KindSet foreignSet = KindSet.of(foreign);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KindSet.of(first, foreign))
                        .withMessage("kind two:B belongs to a different registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> set.contains(foreign))
                        .withMessage("kind two:B belongs to a different registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> set.with(foreign))
                        .withMessage("kind two:B belongs to a different registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> set.without(foreign))
                        .withMessage("kind two:B belongs to a different registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> set.union(foreignSet))
                        .withMessage("kind sets belong to different registries"));
    }

    @Test
    @DisplayName("copyOf rejects an empty collection and names a null element")
    void validatesCopiedCollection() {
        final SyntaxKind first = CalcKind.KINDS.kind(CalcKind.PLUS);
        final List<SyntaxKind> withNull = new ArrayList<>();
        withNull.add(first);
        withNull.add(null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KindSet.copyOf(List.of()))
                        .withMessage("cannot infer the registry of an empty collection; "
                                + "use KindSet.empty(registry)"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.copyOf(withNull))
                        .withMessage("kinds"));
    }

    @Test
    @DisplayName("member lists are immutable")
    void returnsUnmodifiableMemberList() {
        final KindSet set = CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.STAR);
        final List<SyntaxKind> members = set.toList();

        assertThatThrownBy(() -> members.add(CalcKind.KINDS.kind(CalcKind.MINUS)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("summaries include at most 32 names and report the omitted count")
    void boundsLargeSummary() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind[] kinds = registerKinds(registry, 40);
        final KindSet set = KindSet.copyOf(Arrays.asList(kinds));

        assertThat(set).hasToString("{K0, K1, K2, K3, K4, K5, K6, K7, K8, K9, K10, K11, K12, K13, "
                + "K14, K15, K16, K17, K18, K19, K20, K21, K22, K23, K24, K25, K26, K27, K28, K29, K30, K31, "
                + "... and 8 more}");
    }

    @Test
    @DisplayName("all public reference parameters reject null with parameter names")
    void rejectsNullParameters() {
        final SyntaxKind plus = CalcKind.KINDS.kind(CalcKind.PLUS);
        final KindSet set = KindSet.of(plus);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.empty(null))
                        .withMessage("registry"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.of(null))
                        .withMessage("first"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.of(plus, (SyntaxKind[]) null))
                        .withMessage("rest"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.of(plus, CalcKind.KINDS.kind(CalcKind.MINUS), null))
                        .withMessage("rest"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSet.copyOf(null))
                        .withMessage("kinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> set.contains(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> set.union(null))
                        .withMessage("other"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> set.with(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> set.without(null))
                        .withMessage("kind"));
    }

    /**
     * Registers ordinary token kinds with names {@code K0} through {@code K(count - 1)}.
     *
     * @param registry the registry to populate
     * @param count the number of kinds to register
     * @return the kinds in registration order
     */
    @NotNull
    private static SyntaxKind[] registerKinds(@NotNull final KindRegistry registry, final int count) {
        final SyntaxKind[] result = new SyntaxKind[count];
        for (int index = 0; index < count; index++) {
            result[index] = registry.register("set", "K" + index, KindSpec.token());
        }
        return result;
    }
}
