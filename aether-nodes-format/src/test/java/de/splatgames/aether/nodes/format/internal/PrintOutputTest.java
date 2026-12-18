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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.PrintPosition;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred whitespace, listener positions, output limits, and I/O wrapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrintOutputTest {

    @Test
    @DisplayName("a following line discards generated whitespace but finish retains it")
    void pendingWhitespaceIsDiscardedOrRetained() {
        final StringBuilder result = new StringBuilder();
        final PrintOutput output = new PrintOutput(result, "\n", DocPrintListener.none());
        output.text("a");
        output.newline(new Indentation(0, 0, 4, 0));
        output.space();
        output.newline(new Indentation(0, 0, 4, 0));
        output.text("");
        output.text("x");
        output.space();
        output.finish();

        assertThat(result).hasToString("a\n\n    x ");
    }

    @Test
    @DisplayName("listener enters after retained indentation and exits after contents")
    void listenerPositionsFollowRetainedWhitespace() {
        final StringBuilder result = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        final PrintOutput output = new PrintOutput(result, "\n", listener(events));
        output.text("a");
        output.newline(new Indentation(0, 0, 4, 0));
        output.enter("X");
        output.text("b");
        output.exit("X");
        output.finish();

        assertAll(
                () -> assertThat(result).hasToString("a\n    b"),
                () -> assertThat(events).containsExactly("enter X @6(1:4)", "exit X @7(1:5)"));
    }

    @Test
    @DisplayName("an empty annotation clamps to committed output when pending indentation is dropped")
    void emptyAnnotationClampsBeforeDroppedWhitespace() {
        final StringBuilder result = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        final PrintOutput output = new PrintOutput(result, "\n", listener(events));
        output.text("a");
        output.newline(new Indentation(0, 0, 4, 0));
        output.enter("X");
        output.exit("X");
        output.newline(new Indentation(0, 0, 4, 0));
        output.text("c");
        output.finish();

        assertAll(
                () -> assertThat(result).hasToString("a\n\n    c"),
                () -> assertThat(events).containsExactly("enter X @2(1:0)", "exit X @2(1:0)"));
    }

    @Test
    @DisplayName("CRLF advances offset by two and line by one")
    void crlfCoordinatesUseUtf16Offsets() {
        final StringBuilder result = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        final PrintOutput output = new PrintOutput(result, "\r\n", listener(events));
        output.text("a");
        output.newline(null);
        output.enter("X");
        output.text("b");
        output.exit("X");
        output.finish();

        assertAll(
                () -> assertThat(result).hasToString("a\r\nb"),
                () -> assertThat(events).containsExactly("enter X @3(1:0)", "exit X @4(1:1)"));
    }

    @Test
    @DisplayName("a write beyond the coordinate limit fails before touching the appendable")
    void outputLimitIsAtomic() {
        final StringBuilder result = new StringBuilder();
        final PrintOutput output = new PrintOutput(
                result, "\n", DocPrintListener.none(), Integer.MAX_VALUE, 0, Integer.MAX_VALUE);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> output.text("x"))
                .withMessage("printed output exceeds 2147483647 UTF-16 units");
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("an appendable IOException is wrapped immediately with the same cause")
    void ioFailureIsWrapped() {
        final IOException failure = new IOException("third append");
        final Appendable appendable = new Appendable() {
            /**
             * Number of append calls received.
             */
            private int calls;

            @NotNull
            @Override
            public Appendable append(@NotNull final CharSequence sequence) throws IOException {
                return this.append(sequence, 0, sequence.length());
            }

            @NotNull
            @Override
            public Appendable append(@NotNull final CharSequence sequence, final int start, final int end)
                    throws IOException {
                this.calls++;
                if (this.calls == 3) {
                    throw failure;
                }
                return this;
            }

            @NotNull
            @Override
            public Appendable append(final char character) throws IOException {
                return this.append(String.valueOf(character));
            }
        };
        final PrintOutput output = new PrintOutput(appendable, "\n", DocPrintListener.none());
        output.text("a");
        output.text("b");

        assertThatThrownBy(() -> output.text("c"))
                .isInstanceOf(UncheckedIOException.class)
                .hasCause(failure);
    }

    /**
     * Creates a listener that stores compact literal event strings.
     *
     * @param events the destination event list
     * @return a listener writing into {@code events}
     */
    @NotNull
    private static DocPrintListener listener(@NotNull final ArrayList<String> events) {
        return new DocPrintListener() {
            @Override
            public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add("enter " + annotation + " @" + coordinates(position));
            }

            @Override
            public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add("exit " + annotation + " @" + coordinates(position));
            }
        };
    }

    /**
     * Formats one listener position for literal expectations.
     *
     * @param position the event position
     * @return offset followed by line and column
     */
    @NotNull
    private static String coordinates(@NotNull final PrintPosition position) {
        return position.offset() + "(" + position.line() + ":" + position.column() + ")";
    }
}
