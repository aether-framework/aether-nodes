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

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.testkit.UnifiedDiff;
import de.splatgames.aether.nodes.testkit.dump.DumpText;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticInvariants;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Builds reusable invariant checks for language outputs, formatting and incremental operations.
 *
 * <p>Each factory validates its function arguments immediately. A returned invariant validates the checked input, calls
 * supplied functions in the documented order and reports property failures as {@link InvariantViolation}. A supplied
 * function returning {@code null} where an output is required is a violation rather than a null-pointer exception.
 * Unless a factory documents conversion, exceptions from supplied functions propagate unchanged.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=invariantsCheck :
 * final List<Invariant<String>> invariants = List.of(
 *         Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.total(DumpSnippets::parseTiny));
 * FuzzChecks.check("a + ?", invariants);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reproducing failures</h2>
 * Seed-driven tests obtain a stable seed from {@code Seed.forTest}, construct a generator and pass the seed to
 * {@code FuzzChecks.check}. Every generated failure then prints the decimal seed and rerun property. Incremental cases
 * carry their own per-edit seed, which reproduces the edit with one fresh generator draw; when the outer generator seed
 * is passed to {@code FuzzChecks.check}, the report prints that separate seed as the complete-loop rerun value. Jazzer
 * supplies input bytes instead; committing a finding under its test input directory replays that exact input on every
 * build.
 *
 * <h2>Bounds</h2>
 * Checks walk only models and values produced by the test call. Tree walks are iterative and linear in elements and
 * text. Difference reports use {@link UnifiedDiff}'s work bound and retain at most {@value #MAX_DIFF_LINES} lines.
 * A violation captures only a bounded input excerpt. A supplied function's original failure remains its cause and may
 * retain state owned by that failure.
 *
 * <h2>Thread safety</h2>
 * Returned invariants are immutable and are thread-safe when supplied functions are thread-safe. Timeout checks create
 * one daemon platform thread per invocation and should use generous limits for hang detection rather than performance
 * assertions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invariant
 * @see InvariantViolation
 */
public final class Invariants {

    /**
     * Maximum unified-diff lines retained in one failure detail.
     */
    public static final int MAX_DIFF_LINES = 100;

    /**
     * The 16 MiB worker stack keeps runaway recursion off the test runner while allowing deep legitimate checks.
     */
    private static final long STACK_SIZE = 16L * 1024L * 1024L;

    /**
     * Name assigned to every daemon timeout worker.
     */
    @NotNull
    private static final String WORKER_NAME = "aether-nodes-invariant";

    /**
     * Prevents construction of the invariant-factory container.
     *
     * @throws AssertionError always
     */
    private Invariants() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks that a syntax tree reproduces its complete input exactly.
     *
     * <p>The parser runs once. {@link SyntaxVerifier#verifyText(SyntaxTree, String)} performs the iterative text check,
     * and its first problem becomes the violation detail. Cost is parser cost plus a linear token, trivia and input
     * walk.
     *
     * @param parse parser producing a syntax tree
     * @return a new invariant named {@code lossless}
     * @throws NullPointerException if {@code parse} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> lossless(@NotNull final Function<? super String, ? extends SyntaxTree> parse) {
        Objects.requireNonNull(parse, "parse");
        return input -> {
            Objects.requireNonNull(input, "input");
            final SyntaxTree tree = parse.apply(input);
            if (tree == null) {
                throw violation("lossless", "parse returned null", input);
            }
            final List<SyntaxProblem> problems = SyntaxVerifier.verifyText(tree, input);
            if (!problems.isEmpty()) {
                throw violation("lossless", problems.getFirst().toString(), input);
            }
        };
    }

    /**
     * Checks red-tree ranges, token and trivia spellings, and complete UTF-16 coverage.
     *
     * <p>The check stops at the first failure. It uses constant-time node full ranges and token ranges during the
     * core's iterative preorder walk; it never asks every node for its trimmed range. Boundaries inside surrogate pairs
     * fail, while CRLF may be represented by separate pieces. Cost is linear in elements, trivia pieces and input
     * units.
     *
     * @param parse parser producing a syntax tree
     * @return a new invariant named {@code rangeConsistency}
     * @throws NullPointerException if {@code parse} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> rangeConsistency(
            @NotNull final Function<? super String, ? extends SyntaxTree> parse) {
        Objects.requireNonNull(parse, "parse");
        return input -> {
            Objects.requireNonNull(input, "input");
            final SyntaxTree tree = parse.apply(input);
            if (tree == null) {
                throw violation("rangeConsistency", "parse returned null", input);
            }
            if (tree.textLength() != input.length()) {
                throw violation("rangeConsistency", "tree text length " + tree.textLength()
                        + " differs from input length " + input.length(), input);
            }
            int cursor = 0;
            for (final WalkEvent<SyntaxElement> event : tree.root().preorderWithTokens()) {
                final SyntaxElement element = event.node();
                if (event instanceof WalkEvent.Enter<SyntaxElement>) {
                    if (element instanceof SyntaxNode node) {
                        if (node.fullRange().start() != cursor) {
                            throw violation("rangeConsistency", node.kind().qualifiedName() + " starts at "
                                    + node.fullRange().start() + ", expected " + cursor, input);
                        }
                    } else {
                        cursor = checkToken((SyntaxToken) element, input, cursor);
                    }
                } else if (element instanceof SyntaxNode node && node.fullRange().end() != cursor) {
                    throw violation("rangeConsistency", node.kind().qualifiedName() + " ends at "
                            + node.fullRange().end() + ", expected " + cursor, input);
                }
            }
            if (cursor != input.length()) {
                throw violation("rangeConsistency", "tree covers " + cursor + " of " + input.length()
                        + " UTF-16 units", input);
            }
        };
    }

    /**
     * Checks that a language entry point returns a non-null result without an exception or stack overflow.
     *
     * <p>{@link Exception}, including budget and cancellation runtime exceptions, is converted to a violation carrying
     * the original cause. An {@link InterruptedException} also restores the caller thread's interrupt status. Its
     * detail contains a bounded escaped exception message. A {@link StackOverflowError} becomes {@code stack overflow}.
     * Existing {@link InvariantViolation}s, other assertion failures and other errors propagate unchanged.
     *
     * @param run language entry point
     * @return a new invariant named {@code total}
     * @throws NullPointerException if {@code run} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> total(@NotNull final Function<? super String, ?> run) {
        Objects.requireNonNull(run, "run");
        return input -> {
            Objects.requireNonNull(input, "input");
            final Object result;
            try {
                result = run.apply(input);
            } catch (final Exception | StackOverflowError failure) {
                if (failure instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                final String detail = failure instanceof StackOverflowError
                        ? "stack overflow" : thrown(failure);
                throw new InvariantViolation("total", detail, input, InvariantViolation.NO_SEED, failure);
            }
            if (result == null) {
                throw violation("total", "run returned null", input);
            }
        };
    }

    /**
     * Checks that one function call completes before a wall-clock limit.
     *
     * <p>The call runs on a daemon platform thread named {@code aether-nodes-invariant} with a 16 MiB requested stack.
     * Timeout interrupts the worker and reports the configured duration, never a measured duration. The worker is not
     * joined and may continue until it observes interruption. A caller interruption also interrupts the worker and
     * propagates the same {@link InterruptedException}. Function exceptions and errors propagate unchanged except that
     * a worker stack overflow becomes a violation. A returned {@code null} is accepted.
     *
     * @param limit positive wall-clock limit
     * @param run function executed on the daemon worker
     * @return a new invariant named {@code terminatesWithin}
     * @throws NullPointerException if {@code limit} or {@code run} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is zero or negative
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Invariant<String> terminatesWithin(@NotNull final Duration limit,
            @NotNull final Function<? super String, ?> run) {
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(run, "run");
        if (limit.isZero() || limit.isNegative()) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        final long nanos = timeoutNanos(limit);
        return input -> {
            Objects.requireNonNull(input, "input");
            final FutureTask<Object> task = new FutureTask<>(() -> run.apply(input));
            final Thread worker = Thread.ofPlatform().daemon().name(WORKER_NAME).stackSize(STACK_SIZE).unstarted(task);
            worker.start();
            try {
                if (Thread.currentThread().isInterrupted()) {
                    worker.interrupt();
                    throw new InterruptedException();
                }
                task.get(nanos, TimeUnit.NANOSECONDS);
            } catch (final TimeoutException _) {
                worker.interrupt();
                throw violation("terminatesWithin", "did not terminate within " + limit, input);
            } catch (final InterruptedException failure) {
                worker.interrupt();
                throw failure;
            } catch (final ExecutionException failure) {
                final Throwable cause = failure.getCause();
                if (cause instanceof StackOverflowError overflow) {
                    throw new InvariantViolation(
                            "terminatesWithin", "stack overflow", input, InvariantViolation.NO_SEED, overflow);
                }
                if (cause instanceof Exception exception) {
                    throw exception;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw new AssertionError("worker failed with a non-exception throwable", cause);
            }
        };
    }

    /**
     * Checks that two calls render identical text.
     *
     * <p>The function is called twice with the same input. A mismatch includes the first differing UTF-16 offset and a
     * bounded unified diff.
     *
     * @param dump deterministic rendering function
     * @return a new invariant named {@code deterministic}
     * @throws NullPointerException if {@code dump} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> deterministic(@NotNull final Function<? super String, String> dump) {
        Objects.requireNonNull(dump, "dump");
        return input -> {
            Objects.requireNonNull(input, "input");
            final String first = dump.apply(input);
            if (first == null) {
                throw violation("deterministic", "dump returned null", input);
            }
            final String second = dump.apply(input);
            if (second == null) {
                throw violation("deterministic", "dump returned null", input);
            }
            if (!first.equals(second)) {
                throw violation("deterministic", "two runs differ\n" + difference(first, second), input);
            }
        };
    }

    /**
     * Checks structural diagnostic invariants against their owning source map.
     *
     * <p>Only {@link DiagnosticInvariants#assertWellFormed(de.splatgames.aether.nodes.diagnostic.DiagnosticList,
     * de.splatgames.aether.nodes.source.SourceMap)} runs. Renderability and proof ownership remain separate opt-in
     * checks. An assertion failure becomes a violation carrying the original cause.
     *
     * @param run operation producing diagnostics and sources
     * @return a new invariant named {@code diagnosticsWellFormed}
     * @throws NullPointerException if {@code run} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> diagnosticsWellFormed(
            @NotNull final Function<? super String, DiagnosticsOutput> run) {
        Objects.requireNonNull(run, "run");
        return input -> {
            Objects.requireNonNull(input, "input");
            final DiagnosticsOutput output = run.apply(input);
            if (output == null) {
                throw violation("diagnosticsWellFormed", "run returned null", input);
            }
            try {
                DiagnosticInvariants.assertWellFormed(output.diagnostics(), output.sources());
            } catch (final AssertionError failure) {
                final String detail = stripTrailingNewline(String.valueOf(failure.getMessage()));
                throw new InvariantViolation("diagnosticsWellFormed", detail, input,
                        InvariantViolation.NO_SEED, failure);
            }
        };
    }

    /**
     * Checks that formatting its own output does not change it again.
     *
     * <p>The formatter first receives the input and then its first output. A mismatch includes the first differing
     * UTF-16 offset and a bounded unified diff.
     *
     * @param format formatter under test
     * @return a new invariant named {@code idempotent}
     * @throws NullPointerException if {@code format} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Invariant<String> idempotent(@NotNull final UnaryOperator<String> format) {
        Objects.requireNonNull(format, "format");
        return input -> {
            Objects.requireNonNull(input, "input");
            final String once = format.apply(input);
            if (once == null) {
                throw violation("idempotent", "format returned null", input);
            }
            final String twice = format.apply(once);
            if (twice == null) {
                throw violation("idempotent", "format returned null", input);
            }
            if (!once.equals(twice)) {
                throw violation("idempotent", "formatting the output again changed it\n"
                        + difference(once, twice), input);
            }
        };
    }

    /**
     * Checks that printing and parsing preserve a value according to a caller-defined equivalence.
     *
     * <p>The input value is never converted with {@link Object#toString()}. Failures capture the printed text, or an
     * empty input when printing returned {@code null}. Cost is the supplied operation cost plus bounded failure
     * capture.
     *
     * @param <T> value type
     * @param print value-to-text operation
     * @param parse text-to-value operation
     * @param equivalent semantic equivalence relation
     * @return a new invariant named {@code roundTrip}
     * @throws NullPointerException if a supplied function is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <T> Invariant<T> roundTrip(@NotNull final Function<? super T, String> print,
            @NotNull final Function<? super String, ? extends T> parse,
            @NotNull final BiPredicate<? super T, ? super T> equivalent) {
        Objects.requireNonNull(print, "print");
        Objects.requireNonNull(parse, "parse");
        Objects.requireNonNull(equivalent, "equivalent");
        return input -> {
            Objects.requireNonNull(input, "input");
            final String text = print.apply(input);
            if (text == null) {
                throw violation("roundTrip", "print returned null", "");
            }
            final T parsed = parse.apply(text);
            if (parsed == null) {
                throw violation("roundTrip", "parse returned null", text);
            }
            if (!equivalent.test(input, parsed)) {
                throw violation("roundTrip", "parsed value is not equivalent to the printed value", text);
            }
        };
    }

    /**
     * Checks an incremental operation against a fresh full operation after one edit.
     *
     * <p>The full operation first runs on the original text, then the incremental operation updates that result, and a
     * second full operation runs on edited text. Both results are dumped and compared. Every violation carries the
     * case seed, which regenerates its edit directly, and the edited text, including null-result failures.
     *
     * @param <S> state or result type
     * @param full complete operation from text
     * @param incremental operation updating a prior result for the case edit
     * @param dump deterministic comparable rendering
     * @return a new invariant named {@code incrementalEqualsFull}
     * @throws NullPointerException if any function argument is null
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <S> Invariant<IncrementalCase> incrementalEqualsFull(
            @NotNull final Function<? super String, ? extends S> full,
            @NotNull final BiFunction<? super S, ? super IncrementalCase, ? extends S> incremental,
            @NotNull final Function<? super S, String> dump) {
        Objects.requireNonNull(full, "full");
        Objects.requireNonNull(incremental, "incremental");
        Objects.requireNonNull(dump, "dump");
        return testCase -> {
            Objects.requireNonNull(testCase, "input");
            final String after = testCase.after();
            final S base = full.apply(testCase.before());
            if (base == null) {
                throw seededViolation("incrementalEqualsFull", "full returned null", after, testCase.seed());
            }
            final S edited = incremental.apply(base, testCase);
            if (edited == null) {
                throw seededViolation("incrementalEqualsFull", "incremental returned null", after, testCase.seed());
            }
            final S fresh = full.apply(after);
            if (fresh == null) {
                throw seededViolation("incrementalEqualsFull", "full returned null", after, testCase.seed());
            }
            final String expected = dump.apply(fresh);
            if (expected == null) {
                throw seededViolation("incrementalEqualsFull", "dump returned null", after, testCase.seed());
            }
            final String actual = dump.apply(edited);
            if (actual == null) {
                throw seededViolation("incrementalEqualsFull", "dump returned null", after, testCase.seed());
            }
            if (!expected.equals(actual)) {
                final String detail = "incremental result differs from a full run after " + testCase.edit()
                        + '\n' + difference(expected, actual);
                throw seededViolation("incrementalEqualsFull", detail, after, testCase.seed());
            }
        };
    }

    /**
     * Checks one token and its trivia against ranges and source spelling.
     *
     * @param token entered token
     * @param input complete input text
     * @param initialCursor cursor before token leading trivia
     * @return cursor after token trailing trivia
     * @throws InvariantViolation at the first inconsistent range, spelling or surrogate boundary
     */
    private static int checkToken(@NotNull final SyntaxToken token, @NotNull final String input,
                                  final int initialCursor) {
        int cursor = initialCursor;
        final String qualifiedName = token.kind().qualifiedName();
        if (token.fullRange().start() != cursor) {
            throw violation("rangeConsistency", qualifiedName + " starts at " + token.fullRange().start()
                    + ", expected " + cursor, input);
        }
        for (final GreenTrivia trivia : token.green().leadingTrivia()) {
            checkBoundary(input, cursor);
            if (!input.regionMatches(cursor, trivia.text(), 0, trivia.text().length())) {
                throw violation("rangeConsistency", "trivia " + trivia.kind().qualifiedName() + " at " + cursor
                        + " differs from input", input);
            }
            cursor += trivia.text().length();
        }
        if (token.range().start() != cursor) {
            throw violation("rangeConsistency", qualifiedName + " text starts at " + token.range().start()
                    + ", expected " + cursor, input);
        }
        checkBoundary(input, cursor);
        final String tokenText = token.green().tokenText();
        if (!input.regionMatches(cursor, tokenText, 0, tokenText.length())) {
            throw violation("rangeConsistency", "token " + qualifiedName + " at " + cursor
                    + " differs from input", input);
        }
        cursor += tokenText.length();
        for (final GreenTrivia trivia : token.green().trailingTrivia()) {
            checkBoundary(input, cursor);
            if (!input.regionMatches(cursor, trivia.text(), 0, trivia.text().length())) {
                throw violation("rangeConsistency", "trivia " + trivia.kind().qualifiedName() + " at " + cursor
                        + " differs from input", input);
            }
            cursor += trivia.text().length();
        }
        if (token.fullRange().end() != cursor) {
            throw violation("rangeConsistency", qualifiedName + " ends at " + token.fullRange().end()
                    + ", expected " + cursor, input);
        }
        checkBoundary(input, cursor);
        return cursor;
    }

    /**
     * Rejects a token or trivia boundary that separates a surrogate pair.
     *
     * @param input complete input text
     * @param offset boundary offset
     * @throws InvariantViolation when the offset splits a pair
     */
    private static void checkBoundary(@NotNull final String input, final int offset) {
        if (Utf16Boundaries.splitsSurrogatePair(input, offset)) {
            throw violation("rangeConsistency", "boundary at offset " + offset + " splits a surrogate pair", input);
        }
    }

    /**
     * Converts a positive duration to nanoseconds with saturation.
     *
     * @param limit positive duration
     * @return exact nanoseconds or {@link Long#MAX_VALUE} on overflow
     */
    private static long timeoutNanos(@NotNull final Duration limit) {
        try {
            return limit.toNanos();
        } catch (final ArithmeticException _) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Describes an exception by binary class name and a bounded escaped message.
     *
     * @param failure caught exception
     * @return deterministic printable detail text
     */
    @NotNull
    private static String thrown(@NotNull final Throwable failure) {
        // Kept in step with FuzzChecks throwable-detail conversion at its separate catch boundary.
        final String message = String.valueOf(failure.getMessage());
        final int end = Utf16Boundaries.capEnd(message, InvariantViolation.EXCERPT_LENGTH);
        final String detail = "threw " + failure.getClass().getName() + ": "
                + DumpText.escape(message.substring(0, end));
        return end < message.length() ? detail + " (first " + InvariantViolation.EXCERPT_LENGTH + " shown)" : detail;
    }

    /**
     * Removes one final line feed from an assertion message.
     *
     * @param message assertion message
     * @return message without one trailing line feed
     */
    @NotNull
    private static String stripTrailingNewline(@NotNull final String message) {
        return message.endsWith("\n") ? message.substring(0, message.length() - 1) : message;
    }

    /**
     * Builds a bounded mismatch explanation shared by textual equality checks.
     *
     * @param expected expected text
     * @param actual actual text
     * @return first differing offset followed by at most 100 LF-delimited unified-diff lines, retaining CR content
     */
    @NotNull
    private static String difference(@NotNull final String expected, @NotNull final String actual) {
        final int common = Math.min(expected.length(), actual.length());
        int offset = 0;
        while (offset < common && expected.charAt(offset) == actual.charAt(offset)) {
            offset++;
        }
        final String diff = UnifiedDiff.unified(expected, actual);
        final List<String> lines = List.of(diff.substring(0, diff.length() - 1).split("\n", -1));
        final int included = Math.min(lines.size(), MAX_DIFF_LINES);
        final StringBuilder detail = new StringBuilder("first difference at offset ").append(offset);
        for (int index = 0; index < included; index++) {
            detail.append('\n').append(lines.get(index));
        }
        if (included < lines.size()) {
            detail.append("\n... ").append(lines.size() - included).append(" more diff lines");
        }
        return detail.toString();
    }

    /**
     * Creates an ordinary unseeded failure.
     *
     * @param invariant stable property name
     * @param detail failure detail
     * @param input checked input
     * @return a new failure
     */
    @NotNull
    private static InvariantViolation violation(@NotNull final String invariant, @NotNull final String detail,
                                                @NotNull final CharSequence input) {
        return new InvariantViolation(invariant, detail, input);
    }

    /**
     * Creates a failure preserving an incremental case seed.
     *
     * @param invariant stable property name
     * @param detail failure detail
     * @param input edited input
     * @param seed case seed or absence sentinel
     * @return a new seeded failure
     */
    @NotNull
    private static InvariantViolation seededViolation(@NotNull final String invariant, @NotNull final String detail,
                                                      @NotNull final CharSequence input, final long seed) {
        return InvariantViolation.caseSeed(invariant, detail, input, seed);
    }
}
