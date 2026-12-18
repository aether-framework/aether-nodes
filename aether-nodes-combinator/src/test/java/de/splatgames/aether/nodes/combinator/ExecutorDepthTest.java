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

import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative execution and analysis on deep recursive input and deep grammar graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutorDepthTest {

    @Test
    @Timeout(60)
    @DisplayName("mandatory recursion at EOF terminates after a missing token")
    void guardsReferenceReentryAfterMissingToken() {
        final SyntaxRef<String> reference = Combinators.ref("r");
        reference.set(Combinators.token(kind(TK.LP)).then(reference));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), reference);

        final ParseResult<String> result = grammar.parse(TestGrammar.tokens("(("));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `(`, found end of input"));
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand recursive groups parse on a 256 KiB stack in both tree modes")
    void parsesDeepRecursiveInputIteratively() throws InterruptedException {
        final SyntaxRef<String> expression = Combinators.ref("expr");
        final Syntax<String> number = Combinators.text(kind(TK.NUMBER));
        final Syntax<String> group = Combinators.token(kind(TK.LP)).then(expression)
                .followedBy(Combinators.token(kind(TK.RP)));
        expression.set(Combinators.anyOf(number, group));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), expression);
        final String input = "(".repeat(100_000) + '1' + ")".repeat(100_000);

        final ParseResult<String> value = onSmallStack("deep-combinator-value",
                () -> grammar.parse(TestGrammar.tokens(input)));
        final ParseResult<String> events = onSmallStack("deep-combinator-events",
                () -> grammar.parseTree(TestGrammar.tokens(input), kind(TK.ROOT)));

        assertAll(
                () -> assertThat(value.value()).isEqualTo("1"),
                () -> assertThat(value.diagnostics()).isEmpty(),
                () -> assertThat(events.value()).isEqualTo("1"),
                () -> assertThat(events.diagnostics()).isEmpty(),
                () -> assertThat(events.events()).isNotNull(),
                () -> assertThat(events.events().errors()).isEmpty(),
                () -> assertThat(events.events().size()).isEqualTo(200_004));
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand sequence nodes analyze, describe and execute on a 256 KiB stack")
    void handlesDeepGrammarIteratively() throws InterruptedException {
        final String input = "a ".repeat(100_001);

        final DeepGrammarResult result = onSmallStack("deep-combinator-grammar", () -> {
            Syntax<String> syntax = Combinators.text(kind(TK.IDENT));
            for (int index = 0; index < 100_000; index++) {
                syntax = syntax.followedBy(Combinators.token(kind(TK.IDENT)));
            }
            final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), syntax);
            final String description = grammar.describe();
            final ParseResult<String> parsed = grammar.parse(TestGrammar.tokens(input));
            return new DeepGrammarResult(description, grammar.toString(), parsed);
        });

        assertAll(
                () -> assertThat(result.description).hasSize(100_016)
                        .endsWith("\n... (truncated)"),
                () -> assertThat(result.summary).startsWith("Grammar[root=then, nodes=")
                        .contains("references=0"),
                () -> assertThat(result.parsed.value()).isEqualTo("a"),
                () -> assertThat(result.parsed.diagnostics()).isEmpty());
    }

    /**
     * Runs one callable on a daemon thread with a deliberately small native stack and a bounded join.
     *
     * @param <T> the callable result type
     * @param name the thread name
     * @param task the work to run
     * @return the completed result
     * @throws InterruptedException if the test thread is interrupted while joining
     * @throws AssertionError if the worker times out or fails
     */
    @NotNull
    private static <T> T onSmallStack(@NotNull final String name, @NotNull final Callable<T> task)
            throws InterruptedException {
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(task.call());
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, name, 256 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(10_000);

        assertThat(thread.isAlive()).as("small-stack worker terminated").isFalse();
        assertThat(failure.get()).isNull();
        return result.get();
    }

    /**
     * Carries all observations produced inside the small-stack grammar worker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeepGrammarResult {

        /**
         * Bounded grammar description.
         */
        @NotNull
        private final String description;

        /**
         * One-level grammar summary.
         */
        @NotNull
        private final String summary;

        /**
         * Deep-sequence parse result.
         */
        @NotNull
        private final ParseResult<String> parsed;

        /**
         * Creates the deep-grammar observation holder.
         *
         * @param description the bounded description
         * @param summary the one-level summary
         * @param parsed the parse result
         */
        private DeepGrammarResult(@NotNull final String description, @NotNull final String summary,
                                  @NotNull final ParseResult<String> parsed) {
            this.description = description;
            this.summary = summary;
            this.parsed = parsed;
        }
    }
}
