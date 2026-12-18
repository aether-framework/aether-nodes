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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies physical-line flyweight positioning, boundaries and lazy indentation scanning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReaderLineTest {

    @Test
    @DisplayName("mixed terminators produce exact physical boundaries and last-line state")
    void exposesMixedPhysicalLines() {
        final String text = "a\rb\r\n  c\n";
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 3);

        line.moveTo(0);
        assertLine(line, 0, 0, 0, 1, 2, false, false);
        line.moveTo(1);
        assertLine(line, 1, 2, 2, 3, 5, false, false);
        line.moveTo(2);
        assertLine(line, 2, 5, 7, 8, 9, false, true);
    }

    @Test
    @DisplayName("spaces and tabs each contribute one indentation unit")
    void measuresIndentationInUtf16Units() {
        final String text = "\t x";
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 1);
        line.moveTo(0);

        assertAll(
                () -> assertThat(line.indentEnd()).isEqualTo(2),
                () -> assertThat(line.indentWidth()).isEqualTo(2),
                () -> assertThat(line.isBlank()).isFalse(),
                () -> assertThat(line.text()).isSameAs(text));
    }

    @Test
    @DisplayName("a whitespace-only physical line is blank")
    void recognizesBlankLine() {
        final String text = "  ";
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 1);
        line.moveTo(0);

        assertAll(
                () -> assertThat(line.indentEnd()).isEqualTo(2),
                () -> assertThat(line.isBlank()).isTrue());
    }

    @Test
    @DisplayName("moving outside the non-virtual physical range is rejected")
    void rejectsInvalidLineNumber() {
        final String text = "a\n";
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 1);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.moveTo(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.moveTo(1)));
    }

    @Test
    @DisplayName("the bounded representation uses physical number and content range")
    void summarizesCurrentLine() {
        final String text = "a\nb";
        final ReaderLine line = ReaderLine.create(text, SourceText.of("test", text).lines(), 2);
        line.moveTo(1);

        assertThat(line.toString()).isEqualTo("PhysicalLine[1 2..3]");
    }

    @Test
    @DisplayName("creation rejects null dependencies and an invalid physical count")
    void rejectsInvalidCreation() {
        final SourceText source = SourceText.of("test", "a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ReaderLine.create(null, source.lines(), 1))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ReaderLine.create("a", null, 1))
                        .withMessage("lineMap"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ReaderLine.create("a", source.lines(), -1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ReaderLine.create("a", source.lines(), 2))
                        .withMessageContaining("2"));
    }

    /**
     * Checks every accessor for one positioned flyweight state.
     */
    private static void assertLine(@NotNull final ReaderLine line,
            final int number,
            final int start,
            final int indentEnd,
            final int contentEnd,
            final int end,
            final boolean blank,
            final boolean last
    ) {
        assertAll(
                () -> assertThat(line.number()).isEqualTo(number),
                () -> assertThat(line.start()).isEqualTo(start),
                () -> assertThat(line.indentEnd()).isEqualTo(indentEnd),
                () -> assertThat(line.indentWidth()).isEqualTo(indentEnd - start),
                () -> assertThat(line.contentEnd()).isEqualTo(contentEnd),
                () -> assertThat(line.end()).isEqualTo(end),
                () -> assertThat(line.isBlank()).isEqualTo(blank),
                () -> assertThat(line.isLast()).isEqualTo(last));
    }
}
