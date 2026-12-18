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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies query-definition identity, defaults and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryDefTest {

    @Test
    @DisplayName("factory defaults to failure, structural equivalence and backdating")
    void factoryDefaults() {
        final QueryDef<Integer, Integer> definition = QueryDef.of("sizeOf", QueryDefTest::identity);

        assertAll(
                () -> assertThat(definition.name()).isEqualTo("sizeOf"),
                () -> assertThat(definition.cycleStrategy()).isInstanceOf(CycleStrategy.Fail.class),
                () -> assertThat(definition.backdates()).isTrue(),
                () -> assertThat(definition.equivalent(7, 7)).isTrue(),
                () -> assertThat(definition.equivalent(7, 8)).isFalse(),
                () -> assertThat(definition.describe(7)).isEqualTo("sizeOf(7)"),
                () -> assertThat(definition.toString()).isEqualTo("QueryDef[sizeOf]"));
    }

    @Test
    @DisplayName("definitions with the same name retain identity and distinct monotonic indices")
    void identityAndIndices() {
        final QueryDef<Integer, Integer> first = QueryDef.of("same", QueryDefTest::identity);
        final QueryDef<Integer, Integer> second = QueryDef.of("same", QueryDefTest::identity);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(second.index()).isGreaterThan(first.index()));
    }

    @Test
    @DisplayName("noBackdate overrides a configured equivalence relation")
    void noBackdateWins() {
        final QueryDef<Integer, Integer> definition = QueryDef
                .<Integer, Integer>builder("q", QueryDefTest::identity)
                .equivalence((previous, next) -> true)
                .noBackdate()
                .build();

        assertAll(
                () -> assertThat(definition.backdates()).isFalse(),
                () -> assertThat(definition.equivalent(1, 1)).isFalse());
    }

    @Test
    @DisplayName("fixpoint equivalence uses the configured relation even when backdating is disabled")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies package-private null rejection.
    void fixpointEquivalenceIgnoresBackdating() {
        final QueryDef<Integer, Integer> definition = QueryDef
                .<Integer, Integer>builder("q", QueryDefTest::identity)
                .equivalence((assumed, next) -> Math.abs(assumed - next) <= 1)
                .noBackdate()
                .build();

        assertAll(
                () -> assertThat(definition.fixpointEquivalent(3, 4)).isTrue(),
                () -> assertThat(definition.fixpointEquivalent(3, 5)).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> definition.fixpointEquivalent(null, 1))
                        .withMessage("assumed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> definition.fixpointEquivalent(1, null))
                        .withMessage("next"));
    }

    @Test
    @DisplayName("default descriptions bound key text and preserve surrogate pairs")
    void defaultDescriptionIsBounded() {
        final QueryDef<Object, Object> definition = QueryDef.of("q", QueryDefTest::same);
        final String longText = "x".repeat(10_000);
        final String boundary = "x".repeat(199) + "😀" + "tail";
        final Object nullText = new NullText();

        assertAll(
                () -> assertThat(definition.describe(longText))
                        .isEqualTo("q(" + "x".repeat(200) + "...)"),
                () -> assertThat(definition.describe(boundary))
                        .isEqualTo("q(" + "x".repeat(199) + "...)"),
                () -> assertThat(definition.describe(nullText)).isEqualTo("q(?)"));
    }

    @Test
    @DisplayName("configured descriptions are bounded and reject null results")
    void configuredDescriptionIsValidated() {
        final QueryDef<Integer, Integer> bounded = QueryDef
                .<Integer, Integer>builder("q", QueryDefTest::identity)
                .describe(key -> "y".repeat(10_000))
                .build();
        final QueryDef<Integer, Integer> broken = QueryDef
                .<Integer, Integer>builder("q", QueryDefTest::identity)
                .describe(key -> null)
                .build();

        assertAll(
                () -> assertThat(bounded.describe(1)).isEqualTo("y".repeat(512) + "..."),
                () -> assertThatThrownBy(() -> broken.describe(1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the description function of query \"q\" returned null"));
    }

    @Test
    @DisplayName("factory and builder reject invalid arguments")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryDef.of(null, QueryDefTest::identity))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryDef.of("q", null))
                        .withMessage("function"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryDef.of(" \t", QueryDefTest::identity))
                        .withMessage("a query name must not be blank"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryDef.builder("q", QueryDefTest::identity).cycleStrategy(null))
                        .withMessage("strategy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryDef.builder("q", QueryDefTest::identity).equivalence(null))
                        .withMessage("equivalence"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryDef.builder("q", QueryDefTest::identity).describe(null))
                        .withMessage("description"));
    }

    /**
     * Returns an integer provider key unchanged.
     *
     * @param context the active context
     * @param value the integer key
     * @return the key
     */
    @NotNull
    private static Integer identity(@NotNull final QueryContext context, @NotNull final Integer value) {
        return value;
    }

    /**
     * Returns an object provider key unchanged.
     *
     * @param context the active context
     * @param value the object key
     * @return the key
     */
    @NotNull
    private static Object same(@NotNull final QueryContext context, @NotNull final Object value) {
        return value;
    }

    /**
     * Supplies a deliberately broken string conversion for description fallback coverage.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullText {

        /**
         * Creates one broken key.
         */
        private NullText() {
        }

        /**
         * Returns a forbidden null string to exercise defensive fallback.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        @SuppressWarnings("ToStringReturnsNull") // Deliberately exercises defensive handling of a broken key.
        public String toString() {
            return null;
        }
    }
}
