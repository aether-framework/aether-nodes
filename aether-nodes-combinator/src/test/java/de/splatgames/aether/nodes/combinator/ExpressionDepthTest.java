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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.BINARY;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.CARET;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.MINUS;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.NUMBER;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.PLUS;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.PREFIX;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded recursive expression depth and iterative operator chains on explicit small stacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpressionDepthTest {

    /**
     * Maximum wait for one bounded small-stack parser run.
     */
    private static final long THREAD_WAIT_SECONDS = 60L;

    /**
     * Maximum cleanup wait after interrupting a parser run that did not finish.
     */
    private static final long THREAD_CLEANUP_SECONDS = 60L;

    @Test
    @Timeout(60)
    @DisplayName("the default 512-level limit fits 511 parenthesized entries on a 1 MiB stack")
    void defaultNestingLimitFitsOneMebibyteStack() throws InterruptedException {
        final Grammar<Long> grammar = ExpressionFixture.calculator();
        final String input = "(".repeat(511) + "1" + ")".repeat(511);
        final AtomicReference<ParseResult<Long>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = parseThread(1 << 20, () -> result.set(grammar.parse(ExpressionFixture.tokens(input))),
                failure);
        thread.start();
        await(thread);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(Objects.requireNonNull(result.get()).status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.get().value()).isEqualTo(1L));
    }

    @Test
    @Timeout(60)
    @DisplayName("six hundred parentheses stop at the default nesting limit without overflowing a 1 MiB stack")
    void excessiveNestingReportsOnce() throws InterruptedException {
        final Grammar<Long> grammar = ExpressionFixture.calculator();
        final String input = "(".repeat(600) + "1" + ")".repeat(600);
        final AtomicReference<ParseResult<Long>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = parseThread(1 << 20, () -> result.set(grammar.parse(ExpressionFixture.tokens(input))),
                failure);
        thread.start();
        await(thread);

        final ParseResult<Long> parsed = result.get();
        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(parsed).isNotNull(),
                () -> assertThat(messages(Objects.requireNonNull(parsed)))
                        .containsExactly("nesting too deep (limit 512)"));
    }

    @Test
    @Timeout(60)
    @DisplayName("between groups spend two nesting levels per parenthesized expression")
    void betweenGroupsReachTheNestingLimitBeforeTheNativeStack() throws InterruptedException {
        final Grammar<Long> grammar = betweenCalculator();
        final String validInput = "(".repeat(255) + "1" + ")".repeat(255);
        final String overflowInput = "(".repeat(300) + "1" + ")".repeat(300);
        final AtomicReference<List<ParseResult<Long>>> results = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = parseThread(1 << 20, () -> results.set(List.of(
                grammar.parse(ExpressionFixture.tokens(validInput)),
                grammar.parse(ExpressionFixture.tokens(overflowInput)))), failure);
        thread.start();
        await(thread);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(Objects.requireNonNull(results.get()).get(0).status())
                        .isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(messages(results.get().get(1)))
                        .containsExactly("nesting too deep (limit 512)"));
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand left right and prefix operators stay iterative on a 256 KiB stack")
    void deepOperatorChainsStayIterative() throws InterruptedException {
        final OperatorTable leftTable = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .build();
        final OperatorTable rightTable = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixRight(1, BINARY, CARET)
                .build();
        final OperatorTable prefixTable = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .prefix(1, PREFIX, MINUS)
                .build();
        final String left = "1+".repeat(100_000) + "1";
        final String right = "1^".repeat(100_000) + "1";
        final String prefix = "-".repeat(100_000) + "1";
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = parseThread(256 * 1024, () -> {
            assertChain(leftTable, left, false);
            assertChain(leftTable, left, true);
            assertChain(rightTable, right, false);
            assertChain(rightTable, right, true);
            assertChain(prefixTable, prefix, false);
            assertChain(prefixTable, prefix, true);
        }, failure);
        thread.start();
        await(thread);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    /**
     * Builds a recursive calculator whose group atom uses the delimited-group combinator.
     *
     * @return a fresh recursive expression grammar
     */
    @NotNull
    private static Grammar<Long> betweenCalculator() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Syntax<Long> group = expression.between(
                Combinators.token(kind(ExpressionFixture.EK.LP)),
                Combinators.token(kind(ExpressionFixture.EK.RP)));
        expression.set(Combinators.expression(ExpressionFixture.TABLE,
                Combinators.anyOf(number, group), new ExpressionFixture.LongValues()));
        return Grammar.of(ExpressionFixture.vocabulary(), expression);
    }

    /**
     * Runs one operator-chain parse and requires complete, diagnostic-free output.
     *
     * @param table the one-role table
     * @param input the complete deep input
     * @param tree whether event mode is selected
     */
    private static void assertChain(@NotNull final OperatorTable table, @NotNull final String input,
                                    final boolean tree) {
        final Syntax<Long> atom = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, atom, new ExpressionFixture.LongValues()));
        final ParseResult<Long> result = tree
                ? grammar.parseTree(ExpressionFixture.tokens(input), kind(ROOT))
                : grammar.parse(ExpressionFixture.tokens(input));
        if (result.status() != InputStatus.COMPLETE || !result.diagnostics().isEmpty()) {
            throw new AssertionError("deep chain did not complete: " + result.status());
        }
    }

    /**
     * Waits for one bounded parser run and interrupts a run that does not finish.
     *
     * @param thread started parser thread
     * @throws InterruptedException if the test thread is interrupted while waiting
     */
    private static void await(@NotNull final Thread thread) throws InterruptedException {
        thread.join(TimeUnit.SECONDS.toMillis(THREAD_WAIT_SECONDS));
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(TimeUnit.SECONDS.toMillis(THREAD_CLEANUP_SECONDS));
        }
    }

    /**
     * Creates a platform thread with an explicit stack and captures every failure for the parent assertion.
     *
     * @param stackBytes requested stack size
     * @param action parse action
     * @param failure failure handoff
     * @return a new unstarted daemon platform thread
     */
    @NotNull
    private static Thread parseThread(final long stackBytes, @NotNull final Runnable action,
                                      @NotNull final AtomicReference<Throwable> failure) {
        final Thread thread = new Thread(null, () -> {
            try {
                action.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "combinator-expression-depth", stackBytes);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Extracts deterministic diagnostic messages from a parse result.
     *
     * @param result the parse result
     * @return messages in report order
     */
    @NotNull
    private static List<String> messages(@NotNull final ParseResult<?> result) {
        final List<String> messages = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            messages.add(diagnostic.message().toPlainString());
        }
        return List.copyOf(messages);
    }
}
