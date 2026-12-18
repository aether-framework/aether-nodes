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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies threshold-based cancellation polling, revisit accounting and sticky failure state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineReaderCancellationTest {

    @Test
    @DisplayName("a cancelled token aborts the 1024th physical-line visit and leaves the reader failed")
    void cancelsAtFirstThreshold() {
        final CountingCancellation cancellation = new CountingCancellation(true);
        final LogicalLineReader reader = open("x\n".repeat(3_000), Continuation.none(), cancellation);
        int returned = 0;
        while (returned < 1_023) {
            assertThat(reader.next()).isNotNull();
            returned++;
        }

        assertAll(
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(reader::next),
                () -> assertThat(cancellation.polls()).isEqualTo(1),
                () -> assertThat(reader.count()).isEqualTo(1_023),
                () -> assertThatIllegalStateException()
                        .isThrownBy(reader::next)
                        .withMessage("the logical line reader failed on an earlier call"));
    }

    @Test
    @DisplayName("ten thousand one-line reads poll at every complete 1024-visit threshold")
    void pollsAtFixedThresholds() {
        final CountingCancellation cancellation = new CountingCancellation(false);
        final LogicalLineReader reader = open("x\n".repeat(10_000), Continuation.none(), cancellation);

        drain(reader);

        assertAll(
                () -> assertThat(reader.count()).isEqualTo(10_000),
                () -> assertThat(cancellation.polls()).isEqualTo(9));
    }

    @Test
    @DisplayName("tentative rollback counts every revisit while retaining constant staged-skip storage")
    void countsTentativeRevisits() {
        final String text = "k\n" + "\n".repeat(100_000) + "x";
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final CountingCancellation cancellation = new CountingCancellation(false);
        final LogicalLineReader reader = open(text, continuation, cancellation);

        drain(reader);

        assertAll(
                () -> assertThat(reader.count()).isEqualTo(100_002),
                () -> assertThat(cancellation.polls()).isEqualTo(195));
    }

    /**
     * Opens one reader with default limits and a supplied cancellation token.
     */
    @NotNull
    private static LogicalLineReader open(@NotNull final String text,
            @NotNull final Continuation continuation,
            @NotNull final Cancellation cancellation
    ) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", text));
        return LogicalLineReader.open(
                unit, continuation, LineLimits.defaults(), Diagnostics.create(), cancellation);
    }

    /**
     * Consumes a reader through stable end of input.
     */
    private static void drain(@NotNull final LogicalLineReader reader) {
        while (reader.next() != null) {
            // Reading is the operation under test.
        }
        assertThat(reader.next()).isNull();
    }

    /**
     * Counts polls and returns one fixed cancellation answer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCancellation implements Cancellation {

        /**
         * Number of observed polls.
         */
        @NotNull
        private final AtomicInteger polls = new AtomicInteger();

        /**
         * Fixed answer for every poll.
         */
        private final boolean cancelled;

        /**
         * Creates a counting token.
         *
         * @param cancelled the answer returned by every poll
         */
        private CountingCancellation(final boolean cancelled) {
            this.cancelled = cancelled;
        }

        /**
         * Counts and answers one poll.
         *
         * @return the fixed cancellation state
         */
        @Override
        public boolean isCancelled() {
            this.polls.incrementAndGet();
            return this.cancelled;
        }

        /**
         * Returns the number of polls.
         */
        private int polls() {
            return this.polls.get();
        }
    }
}
