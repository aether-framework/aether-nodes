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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Composes the calculator over several source units with caller-owned diagnostics.
 *
 * <p>Unlike the one-call facade in {@link Calculator}, the batch owns one {@link SourceMap} and one open
 * {@link Diagnostics} collector. Each line is a separate root unit named {@code line-N.calc}; successful values are
 * retained in input order, malformed lines are skipped, and all diagnostics are finished and rendered once after the
 * batch. Source lineage limits abort the batch instead of silently omitting input.
 *
 * <h2>Thread safety</h2>
 * Every run owns all mutable state and can execute concurrently with any other run.
 *
 * <h2>Performance</h2>
 * Work is linear in the total number of input characters plus the number of lines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Calculator#evaluate(String)
 */
public final class CalcMain {

    /**
     * Captures the externally visible batch result.
     *
     * @param values successful values in input order
     * @param rendered deterministic rendering of all diagnostics
     * @param failed whether any error diagnostic was reported
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull List<Long> values, @NotNull String rendered, boolean failed) {

        /**
         * Copies the value list and rejects null components.
         *
         * @throws NullPointerException if {@code values}, an element, or {@code rendered} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Outcome {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
            Objects.requireNonNull(rendered, "rendered");
        }
    }

    /**
     * Prevents construction of the batch program container.
     */
    private CalcMain() {
    }

    // @formatter:off
    // @start region="calcMainCompose"
    /**
     * Parses several independent lines through one source lineage and diagnostics collector.
     *
     * @param lines complete calculator inputs in source order
     * @return successful values, deterministic diagnostics and the aggregate failure state
     * @throws NullPointerException if {@code lines} or an element is {@code null}
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if adding an input exceeds the default
     *         source-lineage limits
     */
    @NotNull
    static Outcome run(@NotNull final List<String> lines) {
        Objects.requireNonNull(lines, "lines");
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Calculator.CALC.newDiagnostics();
        final List<Long> values = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            final String line = Objects.requireNonNull(lines.get(index), "lines[" + index + "]");
            final SourceUnit unit = sources.addRoot(
                    SourceText.of("line-" + (index + 1) + ".calc", line));
            final ParseResult<Long> parsed = Calculator.CALC.parseValue(
                    unit,
                    diagnostics,
                    Cancellation.NONE,
                    Calculator.CalcParser::new,
                    Calculator.CalcParser::expression);
            if (!parsed.hasErrors()) {
                final Long value = parsed.value();
                values.add(value == null ? 0L : value);
            }
        }
        final DiagnosticList list = diagnostics.finish();
        return new Outcome(values, Calculator.CALC.render(list, sources), list.hasErrors());
    }
    // @end
    // @formatter:on

    /**
     * Runs the supplied lines, or a representative three-line batch when no arguments are supplied.
     *
     * <p>Successful values are printed to standard output and diagnostics to standard error. Any error exits with
     * status one after output has been written.
     *
     * @param args complete calculator lines, one per argument
     * @throws IOException reserved for output-oriented launchers composing the example
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if adding an input exceeds the default
     *         source-lineage limits
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        final List<String> lines = args.length == 0
                ? List.of("1 + 2", "1 + * 2", "(4 - 1) * 3")
                : List.of(args);
        final Outcome outcome = run(lines);
        for (final long value : outcome.values()) {
            IO.println(value);
        }
        if (!outcome.rendered().isEmpty()) {
            System.err.print(outcome.rendered());
        }
        if (outcome.failed()) {
            System.exit(1);
        }
    }
}
