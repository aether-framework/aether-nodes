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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies persistent mode-stack validation, structure and deep iterative behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModeStackTest {

    @Test
    @DisplayName("base push pop and replacement preserve persistent stack structure")
    void operatesPersistently() {
        final ModeStack base = ModeStack.of(new Mode("base", 0));
        final ModeStack nested = base.push(new Mode("string", 1));
        final ModeStack replaced = nested.replaceTop(new Mode("comment", 2));

        assertAll(
                () -> assertThat(base.depth()).isEqualTo(1),
                () -> assertThat(base.isBase()).isTrue(),
                () -> assertThat(nested.depth()).isEqualTo(2),
                () -> assertThat(nested.isBase()).isFalse(),
                () -> assertThat(nested.pop()).isSameAs(base),
                () -> assertThat(replaced.depth()).isEqualTo(2),
                () -> assertThat(replaced.frames()).containsExactly(new Mode("base", 0), new Mode("comment", 2)),
                () -> assertThat(base.replaceTop(new Mode("other", 3)).depth()).isEqualTo(1));
    }

    @Test
    @DisplayName("frames are unmodifiable and ordered bottom to top")
    void materializesFramesBottomToTop() {
        final ModeStack stack = ModeStack.of(new Mode("base", 0))
                .push(new Mode("middle", 1))
                .push(new Mode("top", 2));
        final List<LexMode> frames = stack.frames();

        assertAll(
                () -> assertThat(frames).containsExactly(
                        new Mode("base", 0), new Mode("middle", 1), new Mode("top", 2)),
                () -> assertThat(frames).isUnmodifiable());
    }

    @Test
    @DisplayName("non-record null and base-pop operations are rejected at their cause")
    void rejectsInvalidOperations() {
        final ModeStack base = ModeStack.of(new Mode("base", 0));
        final LexMode anonymous = new LexMode() { };
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ModeStack.of(null)).withMessage("base"),
                () -> assertThatNullPointerException().isThrownBy(() -> base.push(null)).withMessage("mode"),
                () -> assertThatNullPointerException().isThrownBy(() -> base.replaceTop(null)).withMessage("mode"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ModeStack.of(new PlainMode()))
                        .withMessageContaining(PlainMode.class.getName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> base.push(EnumMode.WITH_BODY))
                        .withMessageContaining(EnumMode.WITH_BODY.getClass().getName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> base.push(anonymous))
                        .withMessageContaining(anonymous.getClass().getName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> base.push(new PlainMode()))
                        .withMessageContaining(PlainMode.class.getName()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> base.replaceTop(new PlainMode()))
                        .withMessageContaining(PlainMode.class.getName()),
                () -> assertThatIllegalStateException().isThrownBy(base::pop)
                        .withMessage("cannot pop the base mode"));
    }

    @Test
    @DisplayName("equal frame sequences from independent pushes share equality and hash")
    void comparesStructurally() {
        final ModeStack first = ModeStack.of(new Mode("base", 0)).push(new Mode("nested", 1));
        final ModeStack second = ModeStack.of(new Mode("base", 0)).push(new Mode("nested", 1));
        final ModeStack different = ModeStack.of(new Mode("base", 0)).push(new Mode("nested", 2));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("mode"));
    }

    @Test
    @DisplayName("ten-thousand-deep stacks compare materialize and render without recursion")
    void handlesDeepStacksIteratively() {
        ModeStack first = ModeStack.of(new Mode("base", 0));
        ModeStack second = ModeStack.of(new Mode("base", 0));
        for (int index = 1; index < 10_000; index++) {
            first = first.push(new Mode("nested", index));
            second = second.push(new Mode("nested", index));
        }

        final ModeStack completedFirst = first;
        final ModeStack completedSecond = second;
        final String rendered = completedFirst.toString();
        assertAll(
                () -> assertThat(completedFirst).isEqualTo(completedSecond),
                () -> assertThat(completedFirst.hashCode()).isEqualTo(completedSecond.hashCode()),
                () -> assertThat(completedFirst.frames()).hasSize(10_000),
                () -> assertThat(rendered).hasSizeLessThanOrEqualTo(512).contains("... (+9984 more)"));
    }

    @Test
    @DisplayName("summary truncation observes its length cap and surrogate boundaries")
    void capsLongSummariesWithoutSplittingSurrogates() {
        final String capped = ModeStack.of(new Mode("a".repeat(600), 0)).toString();
        final String surrogateSafe = ModeStack.of(new Mode(
                "a".repeat(497) + Character.toString(0x1F600) + "b".repeat(100), 0)).toString();

        assertAll(
                () -> assertThat(capped).hasSize(512).endsWith("..."),
                () -> assertThat(surrogateSafe).hasSize(511).endsWith("..."),
                () -> assertThat(Character.isHighSurrogate(
                        surrogateSafe.charAt(surrogateSafe.length() - 4))).isFalse());
    }

    @Test
    @DisplayName("summary is bottom-to-top and lists all shallow frames")
    void rendersBottomToTop() {
        final ModeStack stack = ModeStack.of(new Mode("base", 0)).push(new Mode("nested", 1));

        assertThat(stack).hasToString("[Mode[name=base, value=0], Mode[name=nested, value=1]]");
    }

    /**
     * Supplies a structural mode frame for tests.
     *
     * @param name the frame name
     * @param value the structural payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mode(@NotNull String name, int value) implements LexMode {
    }

    /**
     * Supplies an invalid enum constant with a constant-specific class body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EnumMode implements LexMode {

        /**
         * Invalid mode whose implementation class is not a record.
         */
        WITH_BODY { }
    }

    /**
     * Supplies a deliberately invalid non-record mode.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlainMode implements LexMode {

        /**
         * Creates the invalid fixture.
         */
        private PlainMode() {
        }
    }
}
