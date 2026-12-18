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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.runtime.Evaluation;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluations;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Parses, checks and evaluates complete Mote programs.
 *
 * <p>All source, check, guest and runtime-limit failures are returned in {@link Outcome#diagnostics()} and rendered
 * with the Mote language. Output produced before a failure is retained. Parsing and checking happen on the caller
 * thread; evaluation runs through the supplied runtime evaluator and is bounded by explicit {@link ExecutionLimits}.
 *
 * <h2>Thread safety</h2>
 * The runner holds no mutable state. Calls own their source maps, diagnostics and output buffers and may run
 * concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MoteRunner {

    /**
     * Restrictive limits that keep the command-line example within an ordinary host heap.
     */
    @NotNull
    static final ExecutionLimits LIMITS = ExecutionLimits.RESTRICTIVE;

    /**
     * Built-in Fibonacci program used when no file is supplied.
     */
    @NotNull
    private static final String FIBONACCI = """
            // Fibonacci numbers, the slow way.
            fn fib(n: Int): Int {
                if n < 2 { n } else { fib(n - 1) + fib(n - 2) }
            }

            var i = 0;
            while i < 10 {
                print(i, fib(i));
                i = i + 1;
            }
            """;

    /**
     * Prevents construction of the runner container.
     */
    private MoteRunner() {
    }

    /**
     * Contains all observable effects of one Mote run.
     *
     * <p>{@code value} is {@code null} exactly when the run failed. {@link #isUnit()} identifies a successful
     * unit-valued program without exposing the interpreter's internal unit representation. Diagnostics retain reporting
     * order, and {@code rendered} is empty when there are none.
     *
     * @param output text written before completion or failure
     * @param value final Mote value, or {@code null} after failure
     * @param diagnostics immutable diagnostics in reporting order
     * @param rendered human-readable diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outcome(@NotNull String output, @Nullable Object value, @NotNull DiagnosticList diagnostics,
                          @NotNull String rendered) {

        /**
         * Rejects null result containers while preserving a nullable failed value.
         *
         * @throws NullPointerException if {@code output}, {@code diagnostics} or {@code rendered} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            Objects.requireNonNull(output, "output");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(rendered, "rendered");
        }

        /**
         * Reports whether parsing, checking and evaluation completed without an error diagnostic.
         *
         * @return {@code true} exactly when the diagnostic list has no errors
         */
        public boolean succeeded() {
            return !this.diagnostics.hasErrors();
        }

        /**
         * Reports whether this successful run produced Mote's unit value.
         *
         * @return {@code true} exactly when {@link #value()} is the internal unit singleton
         */
        public boolean isUnit() {
            return this.value == MoteInterpreter.Unit.UNIT;
        }
    }

    // @formatter:off
    // @start region="moteRunnerRun"
    /**
     * Runs one named Mote program under explicit cooperative limits.
     *
     * @param name the source name shown in diagnostics
     * @param text the complete Mote source text
     * @param limits cooperative execution limits
     * @return output, final value and diagnostics from the run
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    public static Outcome run(@NotNull final String name, @NotNull final String text,
                              @NotNull final ExecutionLimits limits) {
        Objects.requireNonNull(limits, "limits");
        return run(name, text, Map.of(), evaluation -> Evaluations.run(limits, evaluation));
    }

    /**
     * Composes parsing, checking and one caller-selected evaluator without duplicating the sandbox path.
     *
     * @param name the source name shown in diagnostics
     * @param text the complete Mote source text
     * @param bindings immutable host bindings installed before evaluation
     * @param evaluate evaluator function that runs the prepared guest computation
     * @return output, final value and diagnostics from the run
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    static Outcome run(@NotNull final String name, @NotNull final String text,
                       @NotNull final Map<String, Object> bindings,
                       @NotNull final Function<Evaluation<Object>, EvaluationResult<Object>> evaluate) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(bindings, "bindings");
        Objects.requireNonNull(evaluate, "evaluate");
        final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(SourceText.of(name, text));
        final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
        final SyntaxTree tree = MoteChecks.parseAndCheck(unit, diagnostics);
        final StringBuilder output = new StringBuilder();
        Object value = null;
        if (!diagnostics.hasErrors()) {
            final MoteSyntax.File file = MoteSyntax.File.TYPE.require(tree.root());
            final EvaluationResult<Object> result = evaluate.apply(context -> {
                final MoteInterpreter interpreter = new MoteInterpreter(context, output);
                for (final Map.Entry<String, Object> binding : bindings.entrySet()) {
                    interpreter.bind(binding.getKey(), binding.getValue());
                }
                return interpreter.run(file);
            });
            diagnostics.emitAll(result.notices().all());
            if (result instanceof final EvaluationResult.Completed<Object> completed) {
                value = completed.value();
            } else if (result instanceof final EvaluationResult.Failed<Object> failed
                    && failed.failure() instanceof final MoteInterpreter.Failure failure) {
                diagnostics.emit(failure.diagnostic);
            } else {
                final Diagnostic diagnostic = result.toDiagnostic();
                if (diagnostic != null) {
                    diagnostics.emit(diagnostic);
                }
            }
        }
        final DiagnosticList result = diagnostics.finish();
        return new Outcome(output.toString(), value, result, Mote.LANGUAGE.render(result, sources));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="moteRunnerMain"
    /**
     * Evaluates a UTF-8 source file or the built-in Fibonacci program.
     *
     * <p>Guest output and a non-unit final value go to standard output. Diagnostics go to standard error and a failed
     * run exits with status one.
     *
     * @param args an optional source-file path
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws IOException if the requested file cannot be read
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        final String name = args.length == 0 ? "fib.mote" : args[0];
        final String text = args.length == 0
                ? FIBONACCI
                : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
        final Outcome outcome = run(name, text, LIMITS);
        System.out.print(outcome.output());
        if (outcome.succeeded() && !outcome.isUnit()) {
            System.out.println(MoteInterpreter.show(Objects.requireNonNull(outcome.value())));
        }
        if (!outcome.succeeded()) {
            System.err.print(outcome.rendered());
            System.exit(1);
        }
    }
    // @end
    // @formatter:on
}
