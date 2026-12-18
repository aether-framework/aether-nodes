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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered, iterative oracle composition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChainedOracleTest {

    @Test
    @DisplayName("the first present component wins by instance identity")
    void firstPresentWins() {
        final ClassInfo first = ClassInfo.present("sample/Found", ClassKind.CLASS).build();
        final ClassInfo second = ClassInfo.present("sample/Found", ClassKind.INTERFACE).build();
        final ClassOracle oracle = ClassOracle.of(List.of(first)).orElse(ClassOracle.of(List.of(second)));

        assertThat(oracle.lookup("sample/Found")).isSameAs(first);
    }

    @Test
    @DisplayName("absence requires every component to claim absence")
    void aggregatesNonPresentStatuses() {
        final ClassOracle absent = ClassOracle.of(List.of());

        assertAll(
                () -> assertThat(absent.orElse(absent).lookup("sample/Missing").status())
                        .isEqualTo(LookupStatus.ABSENT),
                () -> assertThat(absent.orElse(ClassOracle.none()).lookup("sample/Missing").status())
                        .isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(ClassOracle.none().orElse(absent).lookup("sample/Missing").status())
                        .isEqualTo(LookupStatus.UNKNOWN));
    }

    @Test
    @DisplayName("an unknown component does not stop a later present answer")
    void unknownDoesNotStopSearchForPresent() {
        final ClassInfo present = ClassInfo.present("sample/Found", ClassKind.CLASS).build();
        final ClassOracle oracle = ClassOracle.none().orElse(ClassOracle.of(List.of(present)));

        assertThat(oracle.lookup("sample/Found")).isSameAs(present);
    }

    @Test
    @DisplayName("oracle composition is associative for present, absent, and unknown answers")
    void compositionIsAssociative() {
        final ClassInfo present = ClassInfo.present("sample/Found", ClassKind.CLASS).build();
        final ClassOracle a = ClassOracle.of(List.of());
        final ClassOracle b = ClassOracle.none();
        final ClassOracle c = ClassOracle.of(List.of(present));
        final ClassOracle left = a.orElse(b).orElse(c);
        final ClassOracle right = a.orElse(b.orElse(c));

        assertAll(
                () -> assertThat(left.lookup("sample/Found")).isEqualTo(right.lookup("sample/Found")),
                () -> assertThat(left.lookup("sample/Missing")).isEqualTo(right.lookup("sample/Missing")));
    }

    @Test
    @DisplayName("nested chains flatten to one ordered component list")
    void chainsAreFlattened() {
        final ClassOracle empty = ClassOracle.of(List.of());
        final ClassOracle chain = empty.orElse(empty.orElse(empty));

        assertThat(chain).hasToString("ClassOracle.orElse[ClassOracle.of(0 classes), "
                + "ClassOracle.of(0 classes), ClassOracle.of(0 classes)]");
    }

    @Test
    @DisplayName("a long flattened component list has a bounded rendering")
    void boundsFlattenedComponentRendering() {
        final ClassOracle component = new BrokenOracle("x".repeat(300), null);
        final ClassOracle oracle = component.orElse(component);

        assertThat(oracle.toString()).hasSize(259).endsWith("...");
    }

    @Test
    @DisplayName("lookup stops after the first present answer")
    void lookupConsultsAtMostEachNeededDelegateOnce() {
        final AtomicInteger calls = new AtomicInteger();
        final ClassInfo present = ClassInfo.present("sample/Found", ClassKind.CLASS).build();
        final ClassOracle absent = internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        };
        final ClassOracle found = internalName -> {
            calls.incrementAndGet();
            return present;
        };
        final ClassOracle never = internalName -> {
            calls.incrementAndGet();
            return ClassInfo.unknown(internalName);
        };

        assertAll(
                () -> assertThat(absent.orElse(found).orElse(never).lookup("sample/Found")).isSameAs(present),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("null and wrong-name answers are rejected as broken SPI contracts")
    void rejectsBrokenComponentAnswers() {
        final ClassOracle noAnswer = new BrokenOracle("broken-null", null);
        final ClassOracle wrongName = new BrokenOracle("broken-name", ClassInfo.absent("sample/Other"));

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> noAnswer.orElse(ClassOracle.none()).lookup("sample/Wanted"))
                        .withMessage("oracle broken-null returned no answer for sample/Wanted"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> wrongName.orElse(ClassOracle.none()).lookup("sample/Wanted"))
                        .withMessage("oracle broken-name answered for sample/Other when asked for sample/Wanted"));
    }

    @Test
    @DisplayName("a null following oracle is rejected by parameter name")
    void rejectsNullNext() {
        assertThatNullPointerException()
                .isThrownBy(() -> ClassOracle.none().orElse(null))
                .withMessage("next");
    }

    /**
     * Supplies one intentionally broken answer with stable diagnostic text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BrokenOracle implements ClassOracle {

        /**
         * The stable display label.
         */
        @NotNull
        private final String label;

        /**
         * The intentionally nullable or wrong-name answer.
         */
        @Nullable
        private final ClassInfo answer;

        /**
         * Creates one broken test oracle.
         *
         * @param label the stable display label
         * @param answer the answer returned for every name
         */
        private BrokenOracle(@NotNull final String label, @Nullable final ClassInfo answer) {
            this.label = label;
            this.answer = answer;
        }

        /**
         * Returns the intentionally invalid fixed answer.
         *
         * @param internalName the ignored requested name
         * @return the configured answer, including {@code null}
         */
        @Override
        @Nullable
        public ClassInfo lookup(@NotNull final String internalName) {
            return this.answer;
        }

        /**
         * Returns stable text for exact failure assertions.
         *
         * @return the configured label
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return this.label;
        }
    }
}
