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

package de.splatgames.aether.nodes.testkit.invariant;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.testkit.dump.TinyLanguage;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every built-in invariant's pass, failure and edge-case contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvariantsTest {

    /**
     * Verifies source-to-tree text preservation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("lossless")
    class Lossless {

        @Test
        @DisplayName("accepts representative tiny-language text")
        void acceptsRepresentativeText() {
            final Invariant<String> invariant = Invariants.lossless(
                    text -> TinyLanguage.parse(text).value());
            final List<String> inputs = List.of("a + ?", "", "😀", "\r\n", "﻿a");

            for (final String input : inputs) {
                assertThatCode(() -> invariant.check(input)).doesNotThrowAnyException();
            }
        }

        @Test
        @DisplayName("reports null parser output and first text problem")
        void reportsFailures() {
            final InvariantViolation nullFailure = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.lossless(text -> null).check("x"));
            final InvariantViolation textFailure = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.lossless(text -> TinyLanguage.detached(0)).check("y"));

            assertThat(nullFailure.detail()).isEqualTo("parse returned null");
            assertThat(textFailure.invariant()).isEqualTo("lossless");
            assertThat(textFailure.detail()).startsWith("AN0301@0..0");
        }
    }

    /**
     * Verifies iterative token-range consistency checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("range consistency")
    class RangeConsistency {

        @Test
        @DisplayName("accepts a deep tree iteratively")
        void acceptsDeepTree() {
            final SyntaxTree tree = TinyLanguage.detached(100_000);

            assertThatCode(() -> Invariants.rangeConsistency(text -> tree).check("x"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("reports tree length and equal-length spelling mismatches")
        void reportsLengthAndSpelling() {
            final InvariantViolation length = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> TinyLanguage.detached(0)).check("xx"));
            final InvariantViolation spelling = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> TinyLanguage.detached(0)).check("y"));

            assertThat(length.detail()).isEqualTo("tree text length 1 differs from input length 2");
            assertThat(spelling.detail()).isEqualTo("token tinykind:IDENT at 0 differs from input");
        }

        @Test
        @DisplayName("rejects a token boundary inside a surrogate pair")
        void rejectsSplitSurrogatePair() {
            final SyntaxTree tree = treeWithTokens("\uD83D", "\uDE00");

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> tree).check("😀"));

            assertThat(violation.detail()).isEqualTo("boundary at offset 1 splits a surrogate pair");
        }

        @Test
        @DisplayName("allows CR and LF as separate trivia pieces")
        void allowsSplitCrlfTrivia() {
            final GreenTrivia carriageReturn = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), "\r");
            final GreenTrivia lineFeed = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), "\n");
            final GreenToken token = GreenToken.of(
                    TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "",
                    List.of(carriageReturn, lineFeed), List.of());
            final SyntaxTree tree = tree(List.of(token));

            assertThatCode(() -> Invariants.rangeConsistency(text -> tree).check("\r\n"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("reports a trailing trivia spelling mismatch")
        void reportsTrailingTriviaSpellingMismatch() {
            final GreenTrivia expectedTrivia = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), " ");
            final GreenToken token = GreenToken.of(
                    TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "x", List.of(), List.of(expectedTrivia));
            final SyntaxTree tree = tree(List.of(token));

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> tree).check("x!"));

            assertThat(violation.detail()).isEqualTo("trivia tinykind:WHITESPACE at 1 differs from input");
        }

        @Test
        @DisplayName("rejects a surrogate-pair split between leading trivia and token text")
        void rejectsPairSplitAfterLeadingTrivia() {
            final GreenTrivia leading = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), "\uD83D");
            final GreenToken token = GreenToken.of(
                    TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "\uDE00", List.of(leading), List.of());

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> tree(List.of(token))).check("😀"));

            assertThat(violation.detail()).isEqualTo("boundary at offset 1 splits a surrogate pair");
        }

        @Test
        @DisplayName("rejects a surrogate-pair split between token text and trailing trivia")
        void rejectsPairSplitBeforeTrailingTrivia() {
            final GreenTrivia trailing = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), "\uDE00");
            final GreenToken token = GreenToken.of(
                    TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "\uD83D", List.of(), List.of(trailing));

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> tree(List.of(token))).check("😀"));

            assertThat(violation.detail()).isEqualTo("boundary at offset 1 splits a surrogate pair");
        }

        @Test
        @DisplayName("reports a leading trivia spelling mismatch")
        void reportsLeadingTriviaSpellingMismatch() {
            final GreenTrivia expectedTrivia = new GreenTrivia(
                    TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE), " ");
            final GreenToken token = GreenToken.of(
                    TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "x", List.of(expectedTrivia), List.of());

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> tree(List.of(token))).check("!x"));

            assertThat(violation.detail()).isEqualTo("trivia tinykind:WHITESPACE at 0 differs from input");
        }

        @Test
        @DisplayName("reports null parser output")
        void reportsNullParserOutput() {
            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.rangeConsistency(text -> null).check("x"));

            assertThat(violation.detail()).isEqualTo("parse returned null");
        }
    }

    /**
     * Verifies total-function failure conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("total")
    class Total {

        @Test
        @DisplayName("accepts a non-null result")
        void acceptsResult() {
            assertThatCode(() -> Invariants.total(String::length).check("abc"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("converts exceptions and stack overflow")
        void convertsFailures() {
            final IllegalStateException exception = new IllegalStateException("boom");
            final InvariantViolation thrown = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.total(input -> {
                        throw exception;
                    }).check("x"));
            final InvariantViolation overflow = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.total(InvariantsTest::overflow).check("x"));

            assertAll(
                    () -> assertThat(thrown.detail())
                            .isEqualTo("threw java.lang.IllegalStateException: boom"),
                    () -> assertThat(thrown.getCause()).isSameAs(exception),
                    () -> assertThat(overflow.detail()).isEqualTo("stack overflow"),
                    () -> assertThat(overflow.getCause()).isInstanceOf(StackOverflowError.class));
        }

        @Test
        @DisplayName("escapes and bounds exception messages in failure details")
        void escapesAndBoundsExceptionMessages() {
            final String longMessage =
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                    + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                    + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
            final InvariantViolation escaped = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.total(input -> {
                        throw new IllegalStateException("line1\nline2\0");
                    }).check("x"));
            final InvariantViolation bounded = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.total(input -> {
                        throw new IllegalStateException(longMessage);
                    }).check("x"));

            assertAll(
                    () -> assertThat(escaped.detail())
                            .isEqualTo("threw java.lang.IllegalStateException: line1\\nline2\\u{0000}"),
                    () -> assertThat(bounded.detail()).isEqualTo(
                            "threw java.lang.IllegalStateException: "
                                    + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                    + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                    + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                    + " (first 200 shown)"));
        }

        @Test
        @DisplayName("restores caller interruption after converting an interrupted operation")
        void restoresCallerInterruption() {
            final Invariant<String> invariant = Invariants.total(input -> {
                try {
                    new CountDownLatch(1).await();
                    return input;
                } catch (final InterruptedException failure) {
                    return sneakyThrow(failure);
                }
            });

            Thread.currentThread().interrupt();
            try {
                final InvariantViolation violation = catchThrowableOfType(
                        InvariantViolation.class, () -> invariant.check("x"));

                assertAll(
                        () -> assertThat(violation.detail()).isEqualTo("threw java.lang.InterruptedException: null"),
                        () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
            } finally {
                Thread.interrupted();
            }
        }

        @Test
        @DisplayName("reports null output but propagates assertion and other errors")
        void handlesOtherOutcomes() {
            final InvariantViolation nullFailure = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.total(input -> null).check("x"));
            final InvariantViolation existing = new InvariantViolation("existing", "failed", "x");
            final OutOfMemoryError memory = new OutOfMemoryError("constructed");

            assertThat(nullFailure.detail()).isEqualTo("run returned null");
            assertThatThrownBy(() -> Invariants.total(input -> {
                throw existing;
            }).check("x")).isSameAs(existing);
            assertThatThrownBy(() -> Invariants.total(input -> {
                throw memory;
            }).check("x")).isSameAs(memory);
        }
    }

    /**
     * Verifies bounded worker execution and propagation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("termination")
    class Termination {

        @Test
        @DisplayName("times out a blocked daemon worker and reports only the configured limit")
        void timesOutBlockedWorker() throws Exception {
            final CountDownLatch started = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            final AtomicReference<Thread> worker = new AtomicReference<>();
            final Function<String, Object> blocked = input -> {
                worker.set(Thread.currentThread());
                started.countDown();
                try {
                    release.await();
                } catch (final InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
                return input;
            };
            try {
                final InvariantViolation violation = catchThrowableOfType(
                        InvariantViolation.class,
                        () -> Invariants.terminatesWithin(Duration.ofMillis(50), blocked).check("x"));

                assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
                assertThat(violation.detail()).isEqualTo("did not terminate within PT0.05S");
                assertThat(worker.get().isDaemon()).isTrue();
                assertThat(worker.get().getName()).isEqualTo("aether-nodes-invariant");
            } finally {
                release.countDown();
            }
        }

        @Test
        @DisplayName("accepts a null worker result")
        void acceptsNullWorkerResult() {
            assertThatCode(() -> Invariants.terminatesWithin(Duration.ofSeconds(1), input -> null).check("x"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("accepts a positive duration whose nanoseconds overflow")
        void saturatesNanoseconds() {
            assertThatCode(() -> Invariants.terminatesWithin(
                    Duration.ofSeconds(Long.MAX_VALUE), String::length).check("x"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("propagates the exact checked exception from the worker")
        void propagatesCheckedException() {
            final Exception failure = new Exception("checked");
            final Function<String, Object> throwing = input -> sneakyThrow(failure);

            assertThatThrownBy(() -> Invariants.terminatesWithin(Duration.ofSeconds(1), throwing).check("x"))
                    .isSameAs(failure);
        }

        @Test
        @DisplayName("propagates worker errors and invariant violations unchanged")
        void propagatesErrorsAndInvariantViolations() {
            final AssertionError error = new AssertionError("failed");
            final InvariantViolation violation = new InvariantViolation("worker", "failed", "x");

            assertThatThrownBy(() -> Invariants.terminatesWithin(Duration.ofSeconds(1), input -> {
                throw error;
            }).check("x")).isSameAs(error);
            assertThatThrownBy(() -> Invariants.terminatesWithin(Duration.ofSeconds(1), input -> {
                throw violation;
            }).check("x")).isSameAs(violation);
        }

        @Test
        @DisplayName("interrupts the worker and propagates caller interruption")
        void interruptsWorkerWhenCallerIsInterrupted() throws Exception {
            final CountDownLatch workerStarted = new CountDownLatch(1);
            final CountDownLatch workerInterrupted = new CountDownLatch(1);
            final CountDownLatch callerFinished = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            final AtomicReference<Throwable> observed = new AtomicReference<>();
            final Invariant<String> invariant = Invariants.terminatesWithin(Duration.ofSeconds(5), input -> {
                workerStarted.countDown();
                try {
                    release.await();
                } catch (final InterruptedException _) {
                    workerInterrupted.countDown();
                    Thread.currentThread().interrupt();
                }
                return null;
            });
            final Thread caller = Thread.ofPlatform().unstarted(() -> {
                try {
                    invariant.check("x");
                } catch (final Throwable failure) {
                    observed.set(failure);
                } finally {
                    callerFinished.countDown();
                }
            });

            caller.start();
            try {
                assertThat(workerStarted.await(60, TimeUnit.SECONDS)).isTrue();
                caller.interrupt();

                assertAll(
                        () -> assertThat(callerFinished.await(60, TimeUnit.SECONDS)).isTrue(),
                        () -> assertThat(observed.get()).isInstanceOf(InterruptedException.class),
                        () -> assertThat(workerInterrupted.await(60, TimeUnit.SECONDS)).isTrue());
            } finally {
                release.countDown();
            }
        }

        @Test
        @DisplayName("converts worker stack overflow")
        void convertsWorkerStackOverflow() {
            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.terminatesWithin(Duration.ofSeconds(5), InvariantsTest::overflow).check("x"));

            assertThat(violation.detail()).isEqualTo("stack overflow");
            assertThat(violation.getCause()).isInstanceOf(StackOverflowError.class);
        }

        @Test
        @DisplayName("rejects zero and negative durations")
        void rejectsNonPositiveLimits() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Invariants.terminatesWithin(Duration.ZERO, String::length))
                    .withMessage("limit must be positive: PT0S");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Invariants.terminatesWithin(Duration.ofNanos(-1), String::length))
                    .withMessage("limit must be positive: PT-0.000000001S");
        }
    }

    /**
     * Verifies deterministic and idempotent text comparisons.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("textual equality properties")
    class TextualEquality {

        @Test
        @DisplayName("deterministic reports first difference and bounded diff")
        void deterministicReportsDifference() {
            final int[] counter = {0};
            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.deterministic(input -> Integer.toString(counter[0]++)).check("x"));

            assertThat(violation.detail()).startsWith("two runs differ\nfirst difference at offset 0\n--- expected");
        }

        @Test
        @DisplayName("retains carriage returns as unified-diff line content")
        void retainsCarriageReturnsInDiffLines() {
            final String[] outputs = {"a\rb\n", "a\rc\n"};
            final int[] calls = {0};

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.deterministic(input -> outputs[calls[0]++]).check("x"));

            assertThat(violation.detail()).contains("-a\rb\n+a\rc");
        }

        @Test
        @DisplayName("deterministic reports null output")
        void deterministicReportsNull() {
            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.deterministic(input -> null).check("x"));

            assertThat(violation.detail()).isEqualTo("dump returned null");
        }

        @Test
        @DisplayName("idempotent accepts strip and reports repeated modification")
        void checksIdempotence() throws Exception {
            assertThatCode(() -> Invariants.idempotent(String::strip).check(" x "))
                    .doesNotThrowAnyException();

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.idempotent(value -> value + "x").check("a"));
            assertThat(violation.detail())
                    .startsWith("formatting the output again changed it\nfirst difference at offset 2");
        }

        @Test
        @DisplayName("idempotent reports null on either formatter call")
        void idempotentReportsNull() {
            final InvariantViolation first = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.idempotent(value -> null).check("x"));
            final int[] calls = {0};
            final InvariantViolation second = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.idempotent(value -> calls[0]++ == 0 ? value : null).check("x"));

            assertThat(first.detail()).isEqualTo("format returned null");
            assertThat(second.detail()).isEqualTo("format returned null");
        }
    }

    /**
     * Verifies diagnostic structural validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("diagnostics")
    class Diagnostics {

        @Test
        @DisplayName("accepts well-formed language diagnostics")
        void acceptsWellFormedDiagnostics() {
            assertThatCode(() -> Invariants.diagnosticsWellFormed(
                    text -> DiagnosticsOutput.of(TinyLanguage.parse(text))).check("a + ?"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("wraps structural failures and strips the trailing newline")
        void wrapsStructuralFailure() {
            final SourceMap sources = SourceMap.create();
            final SourceUnit unit = sources.addRoot(SourceText.of("/main", "\r\n"));
            final Diagnostic diagnostic = Diagnostic.error(unit.span(0, 1), "failure");
            final DiagnosticsOutput output = new DiagnosticsOutput(
                    sources, DiagnosticList.of(List.of(diagnostic)));

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.diagnosticsWellFormed(text -> output).check("\r\n"));

            assertThat(violation.detail()).contains("crlf-split");
            assertThat(violation.detail()).doesNotEndWith("\n");
            assertThat(violation.getCause()).isInstanceOf(AssertionError.class);
        }

        @Test
        @DisplayName("reports null diagnostics output")
        void reportsNullOutput() {
            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.diagnosticsWellFormed(text -> null).check("x"));

            assertThat(violation.detail()).isEqualTo("run returned null");
        }
    }

    /**
     * Verifies printed-value round trips.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("round trip")
    class RoundTrip {

        @Test
        @DisplayName("accepts equivalent printed and parsed values")
        void acceptsEquivalentValues() {
            assertThatCode(() -> Invariants.roundTrip(
                    Object::toString, Integer::valueOf, Integer::equals).check(42))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("reports print, parse and equivalence failures without converting the input value")
        void reportsFailures() {
            final InvariantViolation print = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.roundTrip(value -> null, Integer::valueOf, Integer::equals).check(42));
            final InvariantViolation parse = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.roundTrip(Object::toString, text -> null, Integer::equals).check(42));
            final InvariantViolation equivalence = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.roundTrip(Object::toString, Integer::valueOf,
                            (left, right) -> false).check(42));

            assertAll(
                    () -> assertThat(print.detail()).isEqualTo("print returned null"),
                    () -> assertThat(print.inputExcerpt()).isEmpty(),
                    () -> assertThat(parse.detail()).isEqualTo("parse returned null"),
                    () -> assertThat(parse.inputExcerpt()).isEqualTo("42"),
                    () -> assertThat(equivalence.detail())
                            .isEqualTo("parsed value is not equivalent to the printed value"));
        }
    }

    /**
     * Verifies incremental and full-run equivalence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("incremental equivalence")
    class IncrementalEquivalence {

        @Test
        @DisplayName("accepts an incremental result matching a full run")
        void acceptsMatchingResult() {
            final IncrementalCase testCase = new IncrementalCase("ab", new GeneratedEdit(1, 2, "x"), 42L);
            final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                    Function.identity(), (base, current) -> current.after(), Function.identity());

            assertThatCode(() -> invariant.check(testCase)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("mismatch carries case seed, edited input and edit rendering")
        void reportsMismatch() {
            final IncrementalCase testCase = new IncrementalCase("ab", new GeneratedEdit(1, 2, "x"), 42L);
            final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                    Function.identity(), (base, current) -> base, Function.identity());

            final InvariantViolation violation = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> invariant.check(testCase));

            assertThat(violation.seed()).isEqualTo(42L);
            assertThat(violation.getMessage()).contains(
                    "case seed: 42 (reproduces the edit with a fresh EditGenerator draw)");
            assertThat(violation.inputExcerpt()).isEqualTo("ax");
            assertThat(violation.detail()).startsWith(
                    "incremental result differs from a full run after GeneratedEdit[start=1, end=2");
        }

        @Test
        @DisplayName("reports every required null result with the case seed")
        void reportsNullResults() {
            final IncrementalCase testCase = new IncrementalCase("ab", new GeneratedEdit(1, 2, "x"), 42L);
            final InvariantViolation full = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.incrementalEqualsFull(
                            text -> null, (base, current) -> base, Object::toString).check(testCase));
            final InvariantViolation incremental = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.incrementalEqualsFull(
                            Function.identity(), (base, current) -> null, Function.identity()).check(testCase));
            final InvariantViolation dump = catchThrowableOfType(
                    InvariantViolation.class,
                    () -> Invariants.incrementalEqualsFull(
                            Function.identity(), (base, current) -> current.after(), value -> null).check(testCase));

            assertThat(full.detail()).isEqualTo("full returned null");
            assertThat(incremental.detail()).isEqualTo("incremental returned null");
            assertThat(dump.detail()).isEqualTo("dump returned null");
            assertThat(List.of(full.seed(), incremental.seed(), dump.seed())).containsOnly(42L);
        }
    }

    @Test
    @DisplayName("all factories reject null function arguments immediately")
    void factoriesRejectNulls() {
        assertThatNullPointerException().isThrownBy(() -> Invariants.lossless(null)).withMessage("parse");
        assertThatNullPointerException().isThrownBy(() -> Invariants.rangeConsistency(null)).withMessage("parse");
        assertThatNullPointerException().isThrownBy(() -> Invariants.total(null)).withMessage("run");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.terminatesWithin(null, String::length))
                .withMessage("limit");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.terminatesWithin(Duration.ofSeconds(1), null))
                .withMessage("run");
        assertThatNullPointerException().isThrownBy(() -> Invariants.deterministic(null)).withMessage("dump");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.diagnosticsWellFormed(null))
                .withMessage("run");
        assertThatNullPointerException().isThrownBy(() -> Invariants.idempotent(null)).withMessage("format");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.roundTrip(null, Integer::valueOf, Integer::equals))
                .withMessage("print");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.incrementalEqualsFull(null,
                        (String base, IncrementalCase testCase) -> base, Function.identity()))
                .withMessage("full");
    }

    @Test
    @DisplayName("factory-built invariants reject null checked input")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void checksRejectNullInput() {
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.total(String::length).check(null))
                .withMessage("input");
        assertThatNullPointerException()
                .isThrownBy(() -> Invariants.roundTrip(Object::toString, Object::toString,
                        Object::equals).check(null))
                .withMessage("input");
    }

    /**
     * Builds a detached tree with two token spellings.
     *
     * @param first first token text
     * @param second second token text
     * @return detached root preserving the two boundaries
     */
    @NotNull
    private static SyntaxTree treeWithTokens(@NotNull final String first, @NotNull final String second) {
        final GreenToken firstToken = GreenToken.of(TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), first);
        final GreenToken secondToken = GreenToken.of(TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), second);
        return tree(List.of(firstToken, secondToken));
    }

    /**
     * Wraps green children in a detached tiny-language root.
     *
     * @param children root children
     * @return detached syntax tree
     */
    @NotNull
    private static SyntaxTree tree(@NotNull final List<? extends GreenElement> children) {
        final GreenNode root = GreenNode.of(
                TinyLanguage.kind(TinyLanguage.TinyKind.ROOT), List.copyOf(children));
        return SyntaxTree.detached(root);
    }

    /**
     * Recurses until the totality boundary converts a stack overflow.
     *
     * @param input non-empty input retained by each frame
     * @return never returns
     * @throws StackOverflowError always
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static Object overflow(@NotNull final String input) {
        if (input.isEmpty()) {
            throw new AssertionError("non-empty test input required");
        }
        return overflow(input);
    }

    /**
     * Throws a checked exception through a function signature for propagation verification.
     *
     * @param failure exception to throw
     * @param <T> apparent return type
     * @param <E> inferred exception type
     * @return never returns
     * @throws E always with {@code failure}
     */
    @NotNull
    @SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals"})
    private static <T, E extends Throwable> T sneakyThrow(@NotNull final Throwable failure) throws E {
        throw (E) failure;
    }
}
