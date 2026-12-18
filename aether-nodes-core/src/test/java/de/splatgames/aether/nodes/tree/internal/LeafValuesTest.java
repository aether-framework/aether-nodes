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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies shared rendering, equality and hashing rules for record leaf values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LeafValuesTest {

    @Test
    @DisplayName("renders scalar, enum and array values without array identity hashes")
    void rendersLeafKinds() {
        final String escapedInput = "a\"b\n" + Character.toString(7) + "😀" + Character.toString(0xD83D);
        final String escapedExpected = "\"a\\\"b\\n\\u{0007}😀\\u{D83D}\"";

        assertThat(render(null)).isEqualTo("null");
        assertThat(render(escapedInput)).isEqualTo(escapedExpected);
        assertThat(render('\'')).isEqualTo("'\\''");
        assertThat(render('"')).isEqualTo("'\\\"'");
        assertThat(render(Kind.ALPHA)).isEqualTo("ALPHA");
        assertThat(render(new int[]{1, 2, 3})).isEqualTo("[1, 2, 3]");
        assertThat(render(new Object[]{"x", new int[]{4, 5}, null}))
                .isEqualTo("[\"x\", [4, 5], null]");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("fifty thousand nested object arrays render, hash and compare on a small stack")
    void handlesDeepObjectArraysIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            final Object first = nestedArrays(50_000);
            final Object second = nestedArrays(50_000);

            final String text = render(first);
            assertThat(text).startsWith("[[[").endsWith("]]]").contains("7");
            assertThat(LeafValues.hash(first)).isEqualTo(LeafValues.hash(second));
            assertThat(LeafValues.equal(first, second)).isTrue();
        }, "deep-leaf-arrays", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
    }

    @Test
    @DisplayName("deep equality agrees with hashing across supported array and scalar values")
    void equalityImpliesEqualHash() {
        final List<Object> values = List.of(
                "x",
                Integer.valueOf(7),
                Kind.ALPHA,
                new int[]{1, 2},
                new Object[]{"x", new long[]{3L}},
                new Value(9));
        final List<Object> copies = List.of(
                new String("x"),
                Integer.valueOf(7),
                Kind.ALPHA,
                new int[]{1, 2},
                new Object[]{new String("x"), new long[]{3L}},
                new Value(9));

        for (int index = 0; index < values.size(); index++) {
            final Object value = values.get(index);
            final Object copy = copies.get(index);
            assertThat(LeafValues.equal(value, copy)).isTrue();
            assertThat(LeafValues.hash(value)).isEqualTo(LeafValues.hash(copy));
        }
        assertThat(LeafValues.equal(null, null)).isTrue();
        assertThat(LeafValues.hash(null)).isZero();
        assertThat(LeafValues.equal(new double[]{0.0}, new double[]{-0.0})).isFalse();
    }

    @Test
    @DisplayName("rejects a cyclic object-array leaf without consuming the call stack")
    void rejectsCyclicObjectArrays() {
        final Object[] first = new Object[1];
        first[0] = first;
        final Object[] second = new Object[1];
        second[0] = second;

        assertThatIllegalStateException().isThrownBy(() -> render(first)).withMessageContaining("cycle");
        assertThatIllegalStateException().isThrownBy(() -> LeafValues.hash(first)).withMessageContaining("cycle");
        assertThatIllegalStateException()
                .isThrownBy(() -> LeafValues.equal(first, second))
                .withMessageContaining("cycle");
        assertThat(LeafValues.equal(first, first)).isTrue();
    }

    @Test
    @DisplayName("rejects a null rendering destination")
    void rejectsNullDestination() {
        assertThatNullPointerException()
                .isThrownBy(() -> LeafValues.append(null, "x"))
                .withMessage("out");
    }

    /**
     * Wraps a scalar in a requested number of object-array levels without recursive calls.
     *
     * @param depth the number of object-array levels
     * @return the deeply nested value
     */
    @NotNull
    private static Object nestedArrays(final int depth) {
        Object result = Integer.valueOf(7);
        for (int index = 0; index < depth; index++) {
            result = new Object[]{result};
        }
        return result;
    }

    /**
     * Renders one value through the operation under test.
     *
     * @param value the nullable value
     * @return the rendered text
     */
    @NotNull
    private static String render(@Nullable final Object value) {
        final StringBuilder result = new StringBuilder();
        LeafValues.append(result, value);
        return result.toString();
    }

    /**
     * Supplies a stable enum name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Stable fixture constant.
         */
        ALPHA
    }

    /**
     * Supplies a small value-based record leaf.
     *
     * @param number the shallow value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Value(int number) {
    }
}
