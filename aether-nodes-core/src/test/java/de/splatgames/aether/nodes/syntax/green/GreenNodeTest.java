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

package de.splatgames.aether.nodes.syntax.green;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BAD;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.ERROR_NODE;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.PLUS;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable node construction, offsets, copies, error propagation and overflow checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenNodeTest {

    @Test
    @DisplayName("a three-child node concatenates text and exposes relative child starts")
    void exposesChildrenAndText() {
        final GreenToken one = GreenFixtures.token("1");
        final GreenToken plus = GreenToken.of(
                PLUS, "+", List.of(new GreenTrivia(WHITESPACE, " ")),
                List.of(new GreenTrivia(WHITESPACE, " ")));
        final GreenToken two = GreenFixtures.token("2");
        final GreenNode node = GreenNode.of(BINARY, List.of(one, plus, two));

        assertAll(
                () -> assertThat(node.kind()).isSameAs(BINARY),
                () -> assertThat(node.textLength()).isEqualTo(5),
                () -> assertThat(node.text()).isEqualTo("1 + 2"),
                () -> assertThat(node.childCount()).isEqualTo(3),
                () -> assertThat(node.child(0)).isSameAs(one),
                () -> assertThat(node.child(1)).isSameAs(plus),
                () -> assertThat(node.child(2)).isSameAs(two),
                () -> assertThat(node.children()).containsExactly(one, plus, two),
                () -> assertThat(node.childOffset(0)).isZero(),
                () -> assertThat(node.childOffset(1)).isEqualTo(1),
                () -> assertThat(node.childOffset(2)).isEqualTo(4),
                () -> assertThat(node).hasToString("BINARY len=5 children=3"));
    }

    @Test
    @DisplayName("the child list is an unmodifiable structural view")
    void exposesUnmodifiableChildView() {
        final GreenToken one = GreenFixtures.token("1");
        final GreenToken two = GreenFixtures.token("2");
        final GreenNode node = GreenNode.of(LIST, List.of(one, two));
        final List<GreenElement> children = node.children();

        assertAll(
                () -> assertThat(children).isEqualTo(List.of(one, two)),
                () -> assertThatThrownBy(() -> children.add(one))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> children.set(0, two))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(children::clear)
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("narrow and wide nodes accumulate child lengths at the storage threshold")
    void computesOffsetsOnBothStoragePaths() {
        final GreenNode narrow = GreenNode.of(LIST, tokens(7));
        final GreenNode wide = GreenNode.of(LIST, tokens(8));

        assertAll(
                () -> assertThat(offsets(narrow)).containsExactly(0, 1, 3, 6, 10, 15, 21),
                () -> assertThat(offsets(wide)).containsExactly(0, 1, 3, 6, 10, 15, 21, 28));
    }

    @Test
    @DisplayName("invalid kind and null inputs are rejected with stable messages")
    void rejectsInvalidInputs() {
        final List<GreenElement> withNull = Arrays.asList(GreenFixtures.token("1"), null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenNode.of(NUMBER, List.of()))
                        .withMessage("node kind required, got calc:NUMBER"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenNode.of(null, List.of()))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenNode.of(BINARY, null))
                        .withMessage("children"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenNode.of(BINARY, withNull))
                        .withMessage("children[1]"));
    }

    @Test
    @DisplayName("an empty node has zero length and empty text")
    void acceptsEmptyChildren() {
        final GreenNode node = GreenNode.of(ERROR_NODE, List.of());

        assertAll(
                () -> assertThat(node.childCount()).isZero(),
                () -> assertThat(node.textLength()).isZero(),
                () -> assertThat(node.text()).isEmpty(),
                () -> assertThat(node.children()).isEmpty(),
                () -> assertThat(node.containsError()).isTrue());
    }

    @Test
    @DisplayName("error flags propagate through arbitrary parent depth")
    void propagatesErrorFlags() {
        final GreenNode clean = GreenNode.of(BINARY, List.of(GreenToken.of(NUMBER, "1")));
        final GreenNode bad = GreenNode.of(BINARY, List.of(GreenToken.of(BAD, "?")));
        final GreenNode parent = GreenNode.of(LIST, List.of(clean, bad));

        assertAll(
                () -> assertThat(clean.containsError()).isFalse(),
                () -> assertThat(bad.containsError()).isTrue(),
                () -> assertThat(parent.containsError()).isTrue());
    }

    @Test
    @DisplayName("withChild always creates a non-interned node with one replacement")
    void replacesOneChild() {
        final GreenToken one = GreenFixtures.token("1");
        final GreenToken two = GreenFixtures.token("2");
        final GreenNode node = GreenNode.of(BINARY, List.of(one));
        final GreenNode changed = node.withChild(0, two);
        final GreenNode unchanged = node.withChild(0, one);

        assertAll(
                () -> assertThat(changed.text()).isEqualTo("2"),
                () -> assertThat(changed.kind()).isSameAs(BINARY),
                () -> assertThat(unchanged).isNotSameAs(node),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> node.withChild(0, null))
                        .withMessage("replacement"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> node.withChild(1, two))
                        .withMessage("Index 1 out of bounds for length 1"));
    }

    @Test
    @DisplayName("withChildren supports replacement insertion deletion and append")
    void splicesChildRanges() {
        final GreenToken one = GreenFixtures.token("1");
        final GreenToken two = GreenFixtures.token("2");
        final GreenToken three = GreenFixtures.token("3");
        final GreenNode node = GreenNode.of(LIST, List.of(one, two));

        assertAll(
                () -> assertThat(node.withChildren(0, 1, List.of(three)).text()).isEqualTo("32"),
                () -> assertThat(node.withChildren(1, 1, List.of(three)).text()).isEqualTo("132"),
                () -> assertThat(node.withChildren(0, 1, List.of()).text()).isEqualTo("2"),
                () -> assertThat(node.withChildren(2, 2, List.of(three)).text()).isEqualTo("123"),
                () -> assertThat(node.withChildren(1, 1, List.of())).isNotSameAs(node));
    }

    @Test
    @DisplayName("child and splice bounds use JDK range messages")
    void rejectsInvalidIndices() {
        final GreenNode node = GreenNode.of(LIST, List.of(GreenFixtures.token("1"), GreenFixtures.token("2")));

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> node.child(2))
                        .withMessage("Index 2 out of bounds for length 2"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> node.childOffset(2))
                        .withMessage("Index 2 out of bounds for length 2"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> node.withChildren(2, 1, List.of()))
                        .withMessage("Range [2, 1) out of bounds for length 2"));
    }

    @Test
    @DisplayName("node construction rejects text length overflow before integer wraparound")
    void rejectsTextLengthOverflow() {
        GreenNode current = GreenNode.of(LIST, List.of(GreenToken.of(NUMBER, "x".repeat(1_000))));
        for (int level = 0; level < 10; level++) {
            current = GreenNode.of(LIST, List.of(current, current, current, current));
        }
        final GreenNode atLimit = current;

        assertAll(
                () -> assertThat(atLimit.textLength()).isEqualTo(1_048_576_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenNode.of(
                                LIST, List.of(atLimit, atLimit, atLimit, atLimit)))
                        .withMessage("green text length exceeds Integer.MAX_VALUE"));
    }

    @Test
    @DisplayName("factory takes a defensive child-list copy")
    void defensivelyCopiesChildren() {
        final ArrayList<GreenElement> children = new ArrayList<>();
        children.add(GreenFixtures.token("1"));
        final GreenNode node = GreenNode.of(LIST, children);

        children.clear();

        assertAll(
                () -> assertThat(node.childCount()).isEqualTo(1),
                () -> assertThat(node.text()).isEqualTo("1"));
    }

    /**
     * Creates tokens with successively increasing UTF-16 lengths for an offset table test.
     *
     * @param count number of tokens
     * @return immutable tokens in order
     */
    @NotNull
    private static List<GreenToken> tokens(final int count) {
        final ArrayList<GreenToken> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(GreenFixtures.token("x".repeat(index + 1)));
        }
        return List.copyOf(result);
    }

    /**
     * Reads every relative child start into a primitive array.
     *
     * @param node the node to inspect
     * @return offsets in child order
     */
    @NotNull
    private static int[] offsets(@NotNull final GreenNode node) {
        final int[] result = new int[node.childCount()];
        for (int index = 0; index < result.length; index++) {
            result[index] = node.childOffset(index);
        }
        return result;
    }
}
