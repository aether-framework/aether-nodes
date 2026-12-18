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

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.A;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.B;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.NAMED_IMPORT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.PARENT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.STAR_IMPORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies label-order construction, snapshots, validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LabelOrderTest {

    @Test
    @DisplayName("the default order puts declarations first and unmentioned labels last")
    void defaultPutsDeclarationsFirst() {
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .tier(NAMED_IMPORT)
                .build();

        assertAll(
                () -> assertThat(order.labels()).isSameAs(TestLabels.Label.class),
                () -> assertThat(order.tierCount()).isEqualTo(3),
                () -> assertThat(order.declarationsTier()).isZero(),
                () -> assertThat(order.tier(0)).isEmpty(),
                () -> assertThat(order.tier(1)).containsExactly(NAMED_IMPORT),
                () -> assertThat(order.tier(2)).containsExactly(PARENT, STAR_IMPORT),
                () -> assertThat(order.tierOf(STAR_IMPORT)).isEqualTo(2),
                () -> assertThat(order)
                        .hasToString("LabelOrder[{declarations} < {NAMED_IMPORT} < {PARENT, STAR_IMPORT}]"));
    }

    @Test
    @DisplayName("declarations-with places the declarations tier at its call position")
    void declarationsWithPlacesTierAtCallPosition() {
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .tier(NAMED_IMPORT)
                .declarationsWith(STAR_IMPORT)
                .build();

        assertAll(
                () -> assertThat(order.declarationsTier()).isEqualTo(1),
                () -> assertThat(order.tier(0)).containsExactly(NAMED_IMPORT),
                () -> assertThat(order.tier(1)).containsExactly(STAR_IMPORT),
                () -> assertThat(order.tier(2)).containsExactly(PARENT),
                () -> assertThat(order)
                        .hasToString("LabelOrder[{NAMED_IMPORT} < {declarations, STAR_IMPORT} < {PARENT}]"));
    }

    @Test
    @DisplayName("an order with every label mentioned adds no empty final tier")
    void noFinalTierWhenAllMentioned() {
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .tier(NAMED_IMPORT)
                .declarationsWith()
                .tier(STAR_IMPORT)
                .tier(PARENT)
                .build();

        assertAll(
                () -> assertThat(order.tierCount()).isEqualTo(4),
                () -> assertThat(order.declarationsTier()).isEqualTo(1),
                () -> assertThat(order.tier(3)).containsExactly(PARENT));
    }

    @Test
    @DisplayName("a duplicate label is rejected by the call that repeats it without a finished-tier index")
    void rejectsDuplicateLabelAtTheCall() {
        final LabelOrder.Builder<TestLabels.Ab> acrossTiers = LabelOrder.builder(TestLabels.Ab.class).tier(A);
        final LabelOrder.Builder<TestLabels.Ab> afterDeclarations = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith(A);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LabelOrder.builder(TestLabels.Ab.class).tier(A, A))
                        .withMessage("label A is already assigned to builder tier 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> acrossTiers.tier(A))
                        .withMessage("label A is already assigned to builder tier 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> afterDeclarations.tier(A))
                        .withMessage("label A is already assigned to builder tier 0"));
    }

    @Test
    @DisplayName("a failed tier call leaves the builder unchanged")
    void failedCallLeavesBuilderUnchanged() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class).tier(A);
        assertThatIllegalArgumentException().isThrownBy(() -> builder.tier(A, B));

        final LabelOrder<TestLabels.Ab> order = builder.tier(B).build();

        assertAll(
                () -> assertThat(order.tierCount()).isEqualTo(3),
                () -> assertThat(order.tier(1)).containsExactly(A),
                () -> assertThat(order.tier(2)).containsExactly(B));
    }

    @Test
    @DisplayName("a failed declarations-with call leaves its slot available")
    void failedDeclarationsWithCallLeavesBuilderUnchanged() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class).tier(A);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.declarationsWith(A))
                .withMessage("label A is already assigned to builder tier 0");

        final LabelOrder<TestLabels.Ab> order = builder.declarationsWith(B).build();

        assertAll(
                () -> assertThat(order.declarationsTier()).isEqualTo(1),
                () -> assertThat(order.tier(0)).containsExactly(A),
                () -> assertThat(order.tier(1)).containsExactly(B));
    }

    @Test
    @DisplayName("declarations-with rejects a duplicate in one call without defining its slot")
    void declarationsWithRejectsDuplicateLabelAtTheCall() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.declarationsWith(A, A))
                .withMessage("label A is already assigned to builder tier 0");

        final LabelOrder<TestLabels.Ab> order = builder.declarationsWith(B).build();

        assertAll(
                () -> assertThat(order.declarationsTier()).isZero(),
                () -> assertThat(order.tier(0)).containsExactly(B),
                () -> assertThat(order.tier(1)).containsExactly(A));
    }

    @Test
    @DisplayName("declarations-with reports a null element before defining its slot")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void declarationsWithRejectsNullElement() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class);

        assertThatNullPointerException()
                .isThrownBy(() -> builder.declarationsWith(A, null))
                .withMessage("labels[1]");

        final LabelOrder<TestLabels.Ab> order = builder.declarationsWith(B).build();

        assertAll(
                () -> assertThat(order.declarationsTier()).isZero(),
                () -> assertThat(order.tier(0)).containsExactly(B),
                () -> assertThat(order.tier(1)).containsExactly(A));
    }

    @Test
    @DisplayName("the declarations tier can be defined only once")
    void rejectsSecondDeclarationsTier() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith();

        assertThatIllegalStateException()
                .isThrownBy(builder::declarationsWith)
                .withMessage("the declarations tier is already defined");
    }

    @Test
    @DisplayName("ordinary tiers reject emptiness while declarations-with permits it")
    void rejectsEmptyTierAndAllowsEmptyDeclarationsWith() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(LabelOrder.builder(TestLabels.Ab.class)::tier)
                        .withMessage("a label tier needs at least one label"),
                () -> assertThat(LabelOrder.builder(TestLabels.Ab.class).declarationsWith().build().tierCount())
                        .isEqualTo(2));
    }

    @Test
    @DisplayName("builder rejects a constant-specific class because it is not an enum declaration")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsNonEnumClass() {
        final Class constantClass = TestLabels.Bodied.X.getClass();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> LabelOrder.builder(constantClass))
                .withMessageContaining("not an enum")
                .withMessageContaining(constantClass.getName());
    }

    @Test
    @DisplayName("a polluted generic enum token is read without a generic-array class cast")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void readsPollutedEnumClassThroughWildcardMetadata() {
        final Class<TestLabels.Ab> polluted = (Class) TestLabels.Label.class;

        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(polluted).build();

        assertAll(
                () -> assertThat(order.labels()).isSameAs((Class) TestLabels.Label.class),
                () -> assertThat(order.tierCount()).isEqualTo(2),
                () -> assertThat(order.tier(1)).hasSize(3));
    }

    @Test
    @DisplayName("builder methods and completed orders reject null arguments with stable parameter messages")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class);
        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(TestLabels.Ab.class).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LabelOrder.builder(null))
                        .withMessage("labels"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.tier((TestLabels.Ab[]) null))
                        .withMessage("labels"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.tier(A, null))
                        .withMessage("labels[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.declarationsWith((TestLabels.Ab[]) null))
                        .withMessage("labels"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> order.tierOf((TestLabels.Ab) null))
                        .withMessage("label"));
    }

    @Test
    @DisplayName("builder and order reject labels from another enum through raw calls")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsForeignLabel() {
        final LabelOrder.Builder builder = LabelOrder.builder(TestLabels.Ab.class);
        final LabelOrder order = LabelOrder.builder(TestLabels.Ab.class).build();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.tier(PARENT))
                        .withMessageContaining(TestLabels.Label.class.getName())
                        .withMessageContaining(TestLabels.Ab.class.getName()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> order.tierOf(PARENT))
                        .withMessageContaining(TestLabels.Label.class.getName())
                        .withMessageContaining(TestLabels.Ab.class.getName()));
    }

    @Test
    @DisplayName("a builder remains reusable after each immutable snapshot")
    void builderStaysUsableAfterBuild() {
        final LabelOrder.Builder<TestLabels.Ab> builder = LabelOrder.builder(TestLabels.Ab.class);
        final LabelOrder<TestLabels.Ab> before = builder.build();
        builder.tier(A);
        final LabelOrder<TestLabels.Ab> after = builder.build();
        final LabelOrder<TestLabels.Ab> repeated = builder.build();

        assertAll(
                () -> assertThat(before.tierCount()).isEqualTo(2),
                () -> assertThat(before.tier(1)).containsExactly(A, B),
                () -> assertThat(after.tierCount()).isEqualTo(3),
                () -> assertThat(after.tier(1)).containsExactly(A),
                () -> assertThat(after.tier(2)).containsExactly(B),
                () -> assertThat(repeated).isEqualTo(after).isNotSameAs(after));
    }

    @Test
    @DisplayName("tier access rejects indexes outside the complete tier range")
    void tierAccessorBounds() {
        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(TestLabels.Ab.class).build();

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> order.tier(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> order.tier(order.tierCount())));
    }

    @Test
    @DisplayName("tier lists are immutable snapshots")
    void tierListsAreUnmodifiable() {
        final LabelOrder<TestLabels.Ab> order = LabelOrder.builder(TestLabels.Ab.class).build();

        assertThatThrownBy(() -> order.tier(1).add(A))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("an empty enum has exactly one declarations-only tier")
    void emptyEnumHasOnlyDeclarationsTier() {
        final LabelOrder<TestLabels.None> order = LabelOrder.builder(TestLabels.None.class).build();

        assertAll(
                () -> assertThat(order.tierCount()).isEqualTo(1),
                () -> assertThat(order.declarationsTier()).isZero(),
                () -> assertThat(order.tier(0)).isEmpty(),
                () -> assertThat(order).hasToString("LabelOrder[{declarations}]"));
    }

    @Test
    @DisplayName("label orders accept enums above the policy label-count limit")
    void sixtyFiveLabelsAreAllowedHere() {
        final LabelOrder<TestLabels.L65> order = LabelOrder.builder(TestLabels.L65.class).build();

        assertAll(
                () -> assertThat(order.tierCount()).isEqualTo(2),
                () -> assertThat(order.tier(1)).hasSize(65),
                () -> assertThat(order.toString()).hasSizeLessThanOrEqualTo(259).endsWith("..."));
    }

    @Test
    @DisplayName("label orders compare structurally and hash from stable ordinal data")
    void equalityAndHash() {
        final LabelOrder<TestLabels.Ab> first = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith()
                .tier(B, A)
                .build();
        final LabelOrder<TestLabels.Ab> equal = LabelOrder.builder(TestLabels.Ab.class)
                .declarationsWith()
                .tier(A, B)
                .build();
        final LabelOrder<TestLabels.Ab> different = LabelOrder.builder(TestLabels.Ab.class)
                .tier(A, B)
                .declarationsWith()
                .build();
        final List<LabelOrder<TestLabels.Ab>> allOrders = allOrders();
        final Set<Integer> hashes = new HashSet<>();
        for (final LabelOrder<TestLabels.Ab> order : allOrders) {
            hashes.add(order.hashCode());
        }

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()).isEqualTo(202_478_624),
                () -> assertThat(first).isNotEqualTo(different).isNotEqualTo("order").isNotEqualTo(null),
                () -> assertThat(allOrders).hasSize(13),
                () -> assertThat(hashes).hasSize(13));
    }

    /**
     * Enumerates every ordered partition of declarations, A and B into non-empty tiers.
     *
     * @return all thirteen distinct orders
     */
    @NotNull
    private static List<LabelOrder<TestLabels.Ab>> allOrders() {
        return List.of(
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith(A, B).build(),
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith().tier(A, B).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(A).declarationsWith(B).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(B).declarationsWith(A).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(A, B).declarationsWith().build(),
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith(B).tier(A).build(),
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith(A).tier(B).build(),
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith().tier(A).tier(B).build(),
                LabelOrder.builder(TestLabels.Ab.class).declarationsWith().tier(B).tier(A).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(A).declarationsWith().tier(B).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(A).tier(B).declarationsWith().build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(B).declarationsWith().tier(A).build(),
                LabelOrder.builder(TestLabels.Ab.class).tier(B).tier(A).declarationsWith().build());
    }
}
