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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provider-context inputs, diagnostics, limits and invalidation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryContextTest {

    @Test
    @DisplayName("input and optional input memoize loaded values and absence")
    void inputReadsMemoizePresenceAndAbsence() {
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, String> input = InputDef.<String, String>builder("source")
                .loader(key -> {
                    loads.incrementAndGet();
                    return "present".equals(key) ? "value" : null;
                })
                .build();
        final QueryDef<String, String> optional = QueryDef.of("optional", (context, key) -> {
            final String first = context.inputOrNull(input, key);
            final String second = context.inputOrNull(input, key);
            return first == null && second == null ? "absent" : first + second;
        });
        final QueryDef<String, String> required = QueryDef.of("required", (context, key) -> context.input(input, key));
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(optional, "present")).isEqualTo("valuevalue"),
                () -> assertThat(evaluator.get(optional, "missing")).isEqualTo("absent"),
                () -> assertThatThrownBy(() -> evaluator.get(required, "other"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCauseInstanceOf(NoSuchElementException.class)
                        .hasRootCauseMessage("no value for input \"source\" and key other"),
                () -> assertThat(loads).hasValue(3));
    }

    @Test
    @DisplayName("throwing input loaders retry and are wrapped only by an enclosing provider")
    void throwingLoaderRetries() {
        final AtomicInteger loads = new AtomicInteger();
        final IllegalArgumentException failure = new IllegalArgumentException("load failed");
        final InputDef<String, String> input = InputDef.<String, String>builder("source")
                .loader(key -> {
                    loads.incrementAndGet();
                    throw failure;
                })
                .build();
        final QueryDef<String, String> query = QueryDef.of("query", (context, key) -> context.input(input, key));
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.inputOrNull(input, "key")).isSameAs(failure),
                () -> assertThatThrownBy(() -> evaluator.get(query, "key"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(failure),
                () -> assertThat(loads).hasValue(2));
    }

    @Test
    @SuppressWarnings("CheckReturnValue")
    @DisplayName("diagnostics collector is stable and accepted diagnostics enter the built-in accumulator")
    void diagnosticsSinkAccumulates() {
        final QueryDef<Integer, Integer> query = QueryDef.of("diagnostics", (context, key) -> {
            assertThat(context.diagnostics()).isSameAs(context.diagnostics());
            context.diagnostics().emit(Diagnostic.error(Span.of(0, 0, 0), "broken"));
            return key;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertThat(evaluator.accumulated(query, 1, Accumulator.DIAGNOSTICS))
                .singleElement()
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .isEqualTo("broken");
    }

    @Test
    @DisplayName("context exposes root token, zero revision and accepts untracked-read markers")
    void exposesBatchState() {
        final AtomicReference<Cancellation> seen = new AtomicReference<>();
        final QueryDef<Integer, Long> query = QueryDef.of("state", (context, key) -> {
            context.reportUntrackedRead();
            context.checkCancelled();
            seen.set(context.cancellation());
            return context.revision();
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(query, 1)).isZero(),
                () -> assertThat(seen).hasValue(Cancellation.NONE));
    }

    @Test
    @DisplayName("every retained context operation rejects use after completion")
    void contextIsInvalidatedAfterCompletion() {
        final AtomicReference<QueryContext> retained = new AtomicReference<>();
        final QueryDef<Integer, Integer> target = QueryDef.of("target", (context, key) -> key);
        final InputDef<Integer, Integer> input = InputDef.of("input");
        final Accumulator<String> accumulator = Accumulator.of("strings");
        final QueryDef<Integer, Integer> query = QueryDef.of("capture", (context, key) -> {
            retained.set(context);
            return key;
        });
        QueryEvaluator.builder().input(input, 1, 1).build().get(query, 1);
        final QueryContext context = retained.get();

        assertAll(
                () -> assertFinished(() -> context.get(target, 1)),
                () -> assertFinished(() -> context.input(input, 1)),
                () -> assertFinished(() -> context.inputOrNull(input, 1)),
                () -> assertFinished(() -> context.accumulate(accumulator, "x")),
                () -> assertFinished(context::diagnostics),
                () -> assertFinished(() -> context.forkAll(target, java.util.List.of(1))),
                () -> assertFinished(context::reportUntrackedRead),
                () -> assertFinished(context::cancellation),
                () -> assertFinished(context::checkCancelled),
                () -> assertFinished(context::revision));
    }

    @Test
    @DisplayName("one execution accepts exactly 1048576 accumulated values and rejects one more")
    void accumulationLimitIsEnforced() {
        final Accumulator<Integer> accumulator = Accumulator.of("values");
        final QueryDef<Integer, Integer> query = QueryDef.of("many", (context, key) -> {
            for (int index = 0; index <= 1_048_576; index++) {
                context.accumulate(accumulator, index);
            }
            return key;
        });

        assertThatThrownBy(() -> QueryEvaluator.create().get(query, 1))
                .isInstanceOf(QueryFailedException.class)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("query \"many\" accumulated more than 1048576 values");
    }


    @Test
    @DisplayName("one execution accepts exactly 1048576 accumulated values")
    void accumulationLimitAcceptsBoundary() {
        final Accumulator<Integer> accumulator = Accumulator.of("values");
        final QueryDef<Integer, Integer> query = QueryDef.of("boundary", (context, key) -> {
            for (int index = 0; index < 1_048_576; index++) {
                context.accumulate(accumulator, index);
            }
            return key;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(query, 1)).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }

    @Test
    @DisplayName("one execution accepts 1048576 dependencies and rejects one more")
    void dependencyLimitIsExact() {
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<Integer, Integer> atLimit = QueryDef.of("atLimit", (context, key) -> {
            for (int index = 0; index < 1_048_576; index++) {
                context.get(child, key);
            }
            return key;
        });
        final QueryDef<Integer, Integer> overLimit = QueryDef.of("overLimit", (context, key) -> {
            for (int index = 0; index <= 1_048_576; index++) {
                context.get(child, key);
            }
            return key;
        });

        assertAll(
                () -> assertThat(QueryEvaluator.create().get(atLimit, 1)).isOne(),
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(overLimit, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("query \"overLimit\" recorded more than 1048576 dependencies"));
    }

    @Test
    @SuppressWarnings("CheckReturnValue")
    @DisplayName("normal completion flushes leaked diagnostic state into the diagnostics accumulator")
    void diagnosticsFinishFlushesLeaks() {
        final QueryDef<Integer, Integer> query = QueryDef.of("leaks", (context, key) -> {
            context.diagnostics().build(Severity.ERROR, Span.of(0, 0, 0), Message.text("unemitted"));
            context.diagnostics().fork();
            return key;
        });

        final java.util.List<Diagnostic> diagnostics = QueryEvaluator.create()
                .accumulated(query, 1, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).hasSize(2),
                () -> assertThat(diagnostics).allMatch(diagnostic -> diagnostic.severity() == Severity.BUG));
    }

    /**
     * Asserts the shared finished-context exception message for one operation.
     *
     * @param operation the operation to invoke
     */
    private static void assertFinished(@NotNull final Runnable operation) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("this query context belongs to an execution that already finished");
    }
}
