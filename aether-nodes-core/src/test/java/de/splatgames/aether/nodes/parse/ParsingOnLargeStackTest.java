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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies platform-thread execution, failure relay and interruption handling by {@link Parsing#onLargeStack}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParsingOnLargeStackTest {

    @Test
    @DisplayName("returns the task value from a distinct daemon platform thread")
    void returnsValueFromDistinctDaemonThread() {
        final Thread caller = Thread.currentThread();
        final AtomicReference<Thread> worker = new AtomicReference<>();

        final String value = Parsing.onLargeStack(Parsing.MIN_STACK_BYTES, () -> {
            worker.set(Thread.currentThread());
            return "done";
        });

        assertAll(
                () -> assertThat(value).isEqualTo("done"),
                () -> assertThat(worker.get()).isNotSameAs(caller),
                () -> assertThat(worker.get().isVirtual()).isFalse(),
                () -> assertThat(worker.get().isDaemon()).isTrue(),
                () -> assertThat(worker.get().getName()).startsWith("aether-nodes-large-stack-"));
    }

    @Test
    @DisplayName("rejects a too-small stack, a null task and a null result")
    void rejectsInvalidArgumentsAndResult() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Parsing.onLargeStack(65_535L, () -> "unused"))
                        .withMessage("stackBytes must be at least 65536: 65535"),
                () -> assertThatThrownBy(() -> Parsing.onLargeStack(Parsing.MIN_STACK_BYTES, null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("task"),
                () -> assertThatThrownBy(() -> Parsing.onLargeStack(
                        Parsing.MIN_STACK_BYTES, () -> null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("task returned null"));
    }

    @Test
    @DisplayName("rethrows task runtime exceptions and errors as the same instances")
    void relaysUncheckedFailuresUnchanged() {
        final RuntimeException runtimeFailure = new RuntimeException("runtime marker");
        final StackOverflowError errorFailure = new StackOverflowError("error marker");

        assertAll(
                () -> assertThatThrownBy(() -> Parsing.onLargeStack(
                        Parsing.MIN_STACK_BYTES, () -> {
                            throw runtimeFailure;
                        })).isSameAs(runtimeFailure),
                () -> assertThatThrownBy(() -> Parsing.onLargeStack(
                        Parsing.MIN_STACK_BYTES, () -> {
                            throw errorFailure;
                        })).isSameAs(errorFailure));
    }

    @Test
    @DisplayName("wraps a checked throwable escaped through an unchecked generic boundary")
    void wrapsSneakilyEscapedCheckedFailure() {
        final IOException failure = new IOException("checked marker");

        assertThatThrownBy(() -> Parsing.onLargeStack(Parsing.MIN_STACK_BYTES, () -> {
            ParsingOnLargeStackTest.<RuntimeException>sneakyThrow(failure);
            return "unreachable";
        })).isInstanceOf(IllegalStateException.class)
                .hasMessage("task failed")
                .satisfies(throwable -> assertThat(throwable.getCause()).isSameAs(failure));
    }

    @Test
    @DisplayName("join interruption reaches the worker and the caller flag is restored after completion")
    void restoresCallerInterruptAfterJoining() throws InterruptedException {
        final Thread caller = Thread.currentThread();
        final CountDownLatch workerWaiting = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final Thread interrupter = Thread.ofPlatform().daemon(true).start(() -> {
            awaitUninterruptibly(workerWaiting);
            caller.interrupt();
        });

        final String value = Parsing.onLargeStack(1L << 20, () -> {
            workerWaiting.countDown();
            try {
                neverReleased.await();
                return "released";
            } catch (final InterruptedException _) {
                return "interrupted";
            }
        });
        final boolean restored = Thread.interrupted();
        interrupter.join();

        assertAll(
                () -> assertThat(value).isEqualTo("interrupted"),
                () -> assertThat(restored).isTrue(),
                () -> assertThat(Thread.currentThread().isInterrupted()).isFalse());
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("a recursive grammar of twenty-thousand groups completes on a 64 MiB stack")
    void supportsDeepRecursiveGrammar() {
        final int depth = 20_000;
        final TestParsers.Piece[] pieces = new TestParsers.Piece[depth * 2 + 1];
        for (int index = 0; index < depth; index++) {
            pieces[index] = TestParsers.piece(ParseKind.L_PAREN, "(");
            pieces[pieces.length - index - 1] = TestParsers.piece(ParseKind.R_PAREN, ")");
        }
        pieces[depth] = TestParsers.piece(ParseKind.IDENT, "x");
        final TokenBuffer tokens = TestParsers.buffer(pieces);

        final ParseResult<String> result = Parsing.onLargeStack(64L << 20, () -> Parsing.parse(
                tokens, ParseOptions.forTests().withMaxNesting(100_000).withFuel(Integer.MAX_VALUE),
                Diagnostics.create(), parser -> parser, parser -> {
                    parseNested(parser);
                    return "done";
                }));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("done"),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Parses one recursively nested parenthesis group under the parser's nesting guard.
     *
     * @param parser the active parser
     */
    private static void parseNested(@NotNull final Parser parser) {
        try (final NestingScope scope = parser.nest()) {
            if (scope.overflowed()) {
                return;
            }
            if (parser.expect(TestParsers.kind(ParseKind.L_PAREN))) {
                if (parser.at(TestParsers.kind(ParseKind.L_PAREN))) {
                    parseNested(parser);
                } else {
                    parser.expect(TestParsers.kind(ParseKind.IDENT));
                }
                parser.expect(TestParsers.kind(ParseKind.R_PAREN));
            }
        }
    }

    /**
     * Waits for one latch while preserving interruption for the helper thread.
     *
     * @param latch the latch to await
     */
    private static void awaitUninterruptibly(@NotNull final CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (final InterruptedException _) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Throws one checked throwable through a generic unchecked signature.
     *
     * @param <T> inferred unchecked throwable type
     * @param failure the throwable to escape
     * @throws T always, as the exact supplied instance
     */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(@NotNull final Throwable failure) throws T {
        throw (T) failure;
    }
}
