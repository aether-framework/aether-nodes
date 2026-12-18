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

package de.splatgames.aether.nodes.runtime.code;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded mini-language programs against a reference evaluator and fuel-window variants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClosureLanguageFuzzTest {

    /**
     * Fuel windows whose semantic outcomes must be identical.
     */
    private static final int[] WINDOWS = {1, 4_096};

    /**
     * Maximum compiled steps accepted by one generated program.
     */
    private static final long MAX_STEPS = 10_000L;

    @FuzzTest
    @DisplayName("bounded programs match the reference interpreter for every fuel window")
    void programsMatchReference(@NotNull final FuzzedDataProvider data) {
        runOracle(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("three hundred seeded programs match the reference interpreter")
    void seededProgramsMatchReference() {
        final SplittableRandom random = new SplittableRandom(42L);
        for (int index = 0; index < 300; index++) {
            final byte[] input = new byte[random.nextInt(17)];
            random.nextBytes(input);
            runOracle(input);
        }
    }

    @Test
    @DisplayName("committed fuzz seeds reach empty, loop and step-limit program shapes")
    void committedSeedsReachNamedShapes() throws IOException {
        assertThat(decode(readSeed("empty")).shape()).isEqualTo(Shape.EMPTY);
        assertThat(decode(readSeed("loop")).shape()).isEqualTo(Shape.LOOP);
        assertThat(decode(readSeed("step-limit")).shape()).isEqualTo(Shape.STEP_LIMIT);
        assertThat(decode(readSeed("labelled-loop")).shape()).isEqualTo(Shape.NESTED_LABELLED);
        assertThat(decode(readSeed("do-while")).shape()).isEqualTo(Shape.DO_WHILE);
    }

    /**
     * Runs one raw fuzz input through both fuel windows and the reference oracle when it completes.
     *
     * @param input raw fuzz bytes
     */
    private static void runOracle(@NotNull final byte[] input) {
        final Program program = decode(input);
        final MiniLanguage.Compiled compiled = MiniLanguage.compile(program.statement());
        Outcome first = null;
        for (final int window : WINDOWS) {
            final Outcome outcome = runCompiled(compiled, window);
            if (first == null) {
                first = outcome;
            } else {
                assertThat(outcome).isEqualTo(first);
            }
        }
        final Outcome completed = Objects.requireNonNull(first);
        if (completed.abortType() == null) {
            assertThat(completed.value()).isEqualTo(MiniLanguage.evaluate(program.statement()));
        }
    }

    /**
     * Runs one compiled program under a selected fuel window.
     *
     * @param compiled compiled program
     * @param window fuel-window size
     * @return value or step-limit outcome with the exact accepted step count
     */
    @NotNull
    private static Outcome runCompiled(@NotNull final MiniLanguage.Compiled compiled, final int window) {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(MAX_STEPS).withCheckWindow(window))
                .build();
        try {
            return new Outcome(compiled.run(context), null, context.stepsUsed());
        } catch (final EvaluationAbort abort) {
            assertThat(abort).isInstanceOf(StepLimitExceeded.class);
            return new Outcome(0L, abort.getClass(), context.stepsUsed());
        }
    }

    /**
     * Decodes a valid program with at most 64 syntax nodes and nesting depth at most eight.
     *
     * @param input raw fuzz bytes
     * @return decoded program and reached shape
     */
    @NotNull
    private static Program decode(@NotNull final byte[] input) {
        if (input.length == 0) {
            return new Program(new MiniLanguage.Return(new MiniLanguage.Const(0L)), Shape.EMPTY);
        }
        final ByteInput bytes = new ByteInput(input, 1);
        return switch (Byte.toUnsignedInt(input[0]) % 6) {
            case 0 -> new Program(
                    new MiniLanguage.Return(new MiniLanguage.Const(bytes.nextSigned())), Shape.EMPTY);
            case 1 -> finiteLoop(bytes);
            case 2 -> new Program(
                    new MiniLanguage.While(-1, new MiniLanguage.Const(1L), new MiniLanguage.Block(List.of())),
                    Shape.STEP_LIMIT);
            case 3 -> randomProgram(bytes);
            case 4 -> labelledNestedLoop(bytes);
            default -> labelledDoWhile(bytes);
        };
    }

    /**
     * Builds the finite accumulation-loop family used by the committed loop seed.
     *
     * @param bytes remaining fuzz bytes
     * @return a finite loop program
     */
    @NotNull
    private static Program finiteLoop(@NotNull final ByteInput bytes) {
        final long limit = bytes.nextInt(31);
        final MiniLanguage.Stmt program = new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.Assign("sum", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(-1,
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                        new MiniLanguage.Block(List.of(
                                new MiniLanguage.Assign("sum", new MiniLanguage.Add(
                                        new MiniLanguage.Var("sum"), new MiniLanguage.Var("i"))),
                                new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(1L)))))),
                new MiniLanguage.Return(new MiniLanguage.Var("sum"))));
        return new Program(program, Shape.LOOP);
    }

    /**
     * Builds nested labelled loops whose inner post-test loop continues locally and breaks the outer loop.
     *
     * @param bytes remaining fuzz bytes
     * @return a bounded program exercising propagated and consumed labelled completions
     */
    @NotNull
    private static Program labelledNestedLoop(@NotNull final ByteInput bytes) {
        final long limit = 1L + bytes.nextInt(16);
        final MiniLanguage.Stmt program = new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(1,
                        new MiniLanguage.Const(1L),
                        new MiniLanguage.DoWhile(2,
                                new MiniLanguage.Block(List.of(
                                        new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                                new MiniLanguage.Var("i"), new MiniLanguage.Const(1L))),
                                        new MiniLanguage.If(
                                                new MiniLanguage.Less(
                                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                                                new MiniLanguage.Continue(2),
                                                new MiniLanguage.Break(1)))),
                                new MiniLanguage.Less(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)))),
                new MiniLanguage.Return(new MiniLanguage.Var("i"))));
        return new Program(program, Shape.NESTED_LABELLED);
    }

    /**
     * Builds a labelled post-test loop with both matching continue and break completions.
     *
     * @param bytes remaining fuzz bytes
     * @return a bounded program exercising do-while completion consumption
     */
    @NotNull
    private static Program labelledDoWhile(@NotNull final ByteInput bytes) {
        final long limit = 1L + bytes.nextInt(16);
        final MiniLanguage.Stmt program = new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.DoWhile(4,
                        new MiniLanguage.Block(List.of(
                                new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(1L))),
                                new MiniLanguage.If(
                                        new MiniLanguage.Less(
                                                new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                                        new MiniLanguage.Continue(4),
                                        new MiniLanguage.Break(4)))),
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit))),
                new MiniLanguage.Return(new MiniLanguage.Var("i"))));
        return new Program(program, Shape.DO_WHILE);
    }

    /**
     * Builds a byte-directed bounded program with assignments, closures, blocks, conditionals and finite loops.
     *
     * <p>Generated statements include labelled post-test loops with matching breaks and continues. Recursive expression
     * construction stops at depth eight, and every generated loop increments a local index to a byte-bounded limit.
     *
     * @param bytes remaining fuzz bytes
     * @return a bounded random program
     */
    @NotNull
    private static Program randomProgram(@NotNull final ByteInput bytes) {
        final List<MiniLanguage.Stmt> statements = new ArrayList<>();
        statements.add(new MiniLanguage.Assign("a", new MiniLanguage.Const(bytes.nextSigned())));
        statements.add(new MiniLanguage.Assign("b", new MiniLanguage.Const(bytes.nextSigned())));
        statements.add(new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)));
        statements.add(new MiniLanguage.Assign("sum", new MiniLanguage.Const(0L)));
        statements.add(new MiniLanguage.Assign("fn", new MiniLanguage.Fn("p", new MiniLanguage.Return(
                new MiniLanguage.Add(new MiniLanguage.Var("a"), new MiniLanguage.Var("p"))))));
        final int generatedStatements = 1 + bytes.nextInt(2);
        for (int index = 0; index < generatedStatements; index++) {
            statements.add(randomStatement(bytes, 2, 16));
        }
        statements.add(new MiniLanguage.Return(randomExpression(bytes, 3, 11)));
        return new Program(new MiniLanguage.Block(statements), Shape.RANDOM);
    }

    /**
     * Builds one valid statement within a node and nesting budget.
     *
     * @param bytes remaining fuzz bytes
     * @param depth current syntax depth
     * @param maxNodes maximum nodes available to the statement
     * @return a bounded statement
     */
    @NotNull
    private static MiniLanguage.Stmt randomStatement(@NotNull final ByteInput bytes,
                                                     final int depth,
                                                     final int maxNodes) {
        return switch (bytes.nextInt(5)) {
            case 0 -> randomAssignment(bytes, depth, maxNodes);
            case 1 -> new MiniLanguage.If(
                    randomExpression(bytes, depth + 1, 3),
                    randomAssignment(bytes, depth + 1, 5),
                    randomAssignment(bytes, depth + 1, 5));
            case 2 -> new MiniLanguage.Block(List.of(
                    randomAssignment(bytes, depth + 1, 5),
                    randomAssignment(bytes, depth + 1, 5)));
            case 3 -> finiteRandomLoop(bytes);
            default -> finiteRandomDoWhile(bytes);
        };
    }

    /**
     * Builds an assignment to one already initialized primitive binding.
     *
     * @param bytes remaining fuzz bytes
     * @param depth current syntax depth
     * @param maxNodes maximum nodes available to the assignment
     * @return a bounded assignment
     */
    @NotNull
    private static MiniLanguage.Assign randomAssignment(@NotNull final ByteInput bytes,
                                                        final int depth,
                                                        final int maxNodes) {
        return new MiniLanguage.Assign(primitiveName(bytes),
                randomExpression(bytes, depth + 1, maxNodes - 1));
    }

    /**
     * Builds a loop that resets and increments its index on every body execution.
     *
     * @param bytes remaining fuzz bytes
     * @return a finite loop occupying sixteen syntax nodes
     */
    @NotNull
    private static MiniLanguage.Stmt finiteRandomLoop(@NotNull final ByteInput bytes) {
        final long limit = bytes.nextInt(16);
        return new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(-1,
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                        new MiniLanguage.Block(List.of(
                                new MiniLanguage.Assign("sum", new MiniLanguage.Add(
                                        new MiniLanguage.Var("sum"), randomLeaf(bytes))),
                                new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(1L))))))));
    }

    /**
     * Builds a finite labelled post-test loop with locally consumed break and continue completions.
     *
     * @param bytes remaining fuzz bytes
     * @return a bounded statement sequence
     */
    @NotNull
    private static MiniLanguage.Stmt finiteRandomDoWhile(@NotNull final ByteInput bytes) {
        final long limit = 1L + bytes.nextInt(16);
        final int label = 6 + bytes.nextInt(10);
        return new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.DoWhile(label,
                        new MiniLanguage.Block(List.of(
                                new MiniLanguage.Assign("sum", new MiniLanguage.Add(
                                        new MiniLanguage.Var("sum"), randomLeaf(bytes))),
                                new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(1L))),
                                new MiniLanguage.If(
                                        new MiniLanguage.Less(
                                                new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                                        new MiniLanguage.Continue(label),
                                        new MiniLanguage.Break(label)))),
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)))));
    }

    /**
     * Builds a primitive expression within a binary-tree node budget.
     *
     * @param bytes remaining fuzz bytes
     * @param depth current syntax depth
     * @param maxNodes maximum nodes available to the expression
     * @return a bounded primitive expression
     */
    @NotNull
    private static MiniLanguage.Expr randomExpression(@NotNull final ByteInput bytes,
                                                      final int depth,
                                                      final int maxNodes) {
        if (depth >= 8 || maxNodes < 3) {
            return randomLeaf(bytes);
        }
        final int form = bytes.nextInt(5);
        if (form < 2) {
            return randomLeaf(bytes);
        }
        if (form == 4) {
            return new MiniLanguage.Call(new MiniLanguage.Var("fn"),
                    randomExpression(bytes, depth + 1, maxNodes - 2));
        }
        final int leftNodes = 1 + bytes.nextInt(maxNodes - 2);
        final int rightNodes = maxNodes - 1 - leftNodes;
        final MiniLanguage.Expr left = randomExpression(bytes, depth + 1, leftNodes);
        final MiniLanguage.Expr right = randomExpression(bytes, depth + 1, rightNodes);
        return form == 2 ? new MiniLanguage.Add(left, right) : new MiniLanguage.Less(left, right);
    }

    /**
     * Builds one constant or initialized primitive-variable leaf.
     *
     * @param bytes remaining fuzz bytes
     * @return a one-node primitive expression
     */
    @NotNull
    private static MiniLanguage.Expr randomLeaf(@NotNull final ByteInput bytes) {
        return bytes.nextInt(2) == 0
                ? new MiniLanguage.Const(bytes.nextSigned())
                : new MiniLanguage.Var(primitiveName(bytes));
    }

    /**
     * Selects one initialized primitive binding.
     *
     * @param bytes remaining fuzz bytes
     * @return one of {@code a}, {@code b}, {@code i} or {@code sum}
     */
    @NotNull
    private static String primitiveName(@NotNull final ByteInput bytes) {
        return switch (bytes.nextInt(4)) {
            case 0 -> "a";
            case 1 -> "b";
            case 2 -> "i";
            default -> "sum";
        };
    }

    /**
     * Reads one committed raw Jazzer seed from the ordinary test class path.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/nodes/runtime/code/"
                + "ClosureLanguageFuzzTestInputs/programsMatchReference/" + name;
        try (InputStream stream = ClosureLanguageFuzzTest.class.getResourceAsStream(path)) {
            return Objects.requireNonNull(stream, path).readAllBytes();
        }
    }

    /**
     * Consumes raw fuzz bytes deterministically without loading Jazzer's driver implementation during seed replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteInput {

        /**
         * Raw fuzz input retained for bounded sequential reads.
         */
        @NotNull
        private final byte[] input;

        /**
         * Index of the next unread byte.
         */
        private int index;

        /**
         * Starts reading at a caller-selected byte offset.
         *
         * @param input raw fuzz input
         * @param index first unread index
         */
        private ByteInput(@NotNull final byte[] input, final int index) {
            this.input = input;
            this.index = index;
        }

        /**
         * Consumes an unsigned value reduced to a positive exclusive bound.
         *
         * @param bound positive exclusive bound
         * @return a value from zero through {@code bound - 1}
         */
        private int nextInt(final int bound) {
            return Byte.toUnsignedInt(this.nextByte()) % bound;
        }

        /**
         * Consumes a signed byte widened to a long.
         *
         * @return a value from {@link Byte#MIN_VALUE} through {@link Byte#MAX_VALUE}
         */
        private long nextSigned() {
            return this.nextByte();
        }

        /**
         * Returns the next byte or zero after the finite input is exhausted.
         *
         * @return next raw byte, or zero when none remains
         */
        private byte nextByte() {
            if (this.index == this.input.length) {
                return 0;
            }
            return this.input[this.index++];
        }
    }

    /**
     * Names the bounded syntax family selected by a seed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * Immediate return, including the empty-input seed.
         */
        EMPTY,

        /**
         * Finite accumulation loop.
         */
        LOOP,

        /**
         * Infinite loop stopped by the step limit.
         */
        STEP_LIMIT,

        /**
         * Byte-directed bounded syntax combining closures and control flow.
         */
        RANDOM,

        /**
         * Nested loops with a propagated outer labelled break.
         */
        NESTED_LABELLED,

        /**
         * Post-test loop with matching labelled break and continue completions.
         */
        DO_WHILE
    }

    /**
     * Pairs decoded syntax with its asserted seed shape.
     *
     * @param statement decoded root statement
     * @param shape selected bounded shape
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull MiniLanguage.Stmt statement, @NotNull Shape shape) {
    }

    /**
     * Captures either a value or abort type plus the exact accepted step count.
     *
     * @param value completed value, ignored for an abort
     * @param abortType abort class, or {@code null} after completion
     * @param steps accepted step count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(long value,
                           @Nullable Class<? extends EvaluationAbort> abortType,
                           long steps) {
    }
}
