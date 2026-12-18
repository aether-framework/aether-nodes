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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Models small terminating structured programs for differential SSA tests.
 *
 * <p>Generated loops own a fresh counter initialized to zero, compare it with a bound from one through eight, and
 * increment it at the end of every non-breaking iteration. Reference evaluation and lowered-CFG interpretation share
 * the same 100,000-step ceiling so a generator defect fails deterministically rather than hanging a test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructuredProgram {

    /**
     * Maximum statement or interpreter steps accepted by test oracles.
     */
    static final int STEP_LIMIT = 100_000;

    /**
     * Maximum nested statement-list depth generated for one test program.
     */
    private static final int MAX_GENERATION_DEPTH = 3;

    /**
     * Maximum randomly selected statements in one generated list.
     */
    private static final int MAX_GENERATED_STATEMENTS = 3;

    /**
     * Immutable top-level statements.
     */
    @NotNull
    @Unmodifiable
    private final List<Stmt> statements;

    /**
     * Copies one program body.
     *
     * @param statements the top-level statements
     * @throws NullPointerException if the list or an element is {@code null}
     */
    StructuredProgram(@NotNull final List<Stmt> statements) {
        this.statements = List.copyOf(Objects.requireNonNull(statements, "statements"));
    }

    /**
     * Generates one bounded program from a deterministic seed.
     *
     * @param seed the generator seed
     * @return a terminating program
     */
    @NotNull
    static StructuredProgram random(final long seed) {
        return generate(new RandomChoices(new SplittableRandom(seed)), 0);
    }

    /**
     * Generates one bounded program from fuzz bytes.
     *
     * @param bytes the deterministic byte stream
     * @return a terminating program
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    static StructuredProgram fromBytes(@NotNull final byte[] bytes) {
        return generate(new ByteChoices(bytes), 0);
    }

    /**
     * Evaluates this source program with zero for every unset variable.
     *
     * @param inputs initial free-variable values
     * @return the returned value, or zero when execution falls through
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalStateException if execution exceeds the shared step limit
     */
    long interpret(@NotNull final Map<String, Long> inputs) {
        final Map<String, Long> variables = copyInputs(inputs);
        final StepCounter steps = new StepCounter();
        final Signal signal = execute(this.statements, variables, steps);
        return signal.kind == SignalKind.RETURN ? signal.value : 0L;
    }

    /**
     * Lowers this program through an SSA builder and completes its CFG.
     *
     * @param inputs initial free-variable values
     * @return a finished verified-shape CFG
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    @NotNull
    Cfg<SsaInst> lower(@NotNull final Map<String, Long> inputs) {
        final Lowerer lowerer = new Lowerer(copyInputs(inputs));
        lowerer.lowerStatements(this.statements);
        return lowerer.finish();
    }

    /**
     * Returns the immutable top-level statements for deterministic test diagnostics.
     *
     * @return the ordered statements
     */
    @NotNull
    @Unmodifiable
    List<Stmt> statements() {
        return this.statements;
    }

    /**
     * Builds one program from bounded choices.
     *
     * @param choices the deterministic choice source
     * @param salt a stable offset distinguishing nested generation
     * @return a terminating structured program
     */
    @NotNull
    private static StructuredProgram generate(@NotNull final Choices choices, final int salt) {
        final ArrayList<Stmt> statements = new ArrayList<>();
        statements.add(new Assign("x", new Literal(choices.number(17) - 8L)));
        statements.add(new Assign("y", new Literal(choices.number(11) - 5L)));
        statements.addAll(generatedStatements(choices, 0, 0, new int[]{salt}));
        statements.add(new Return(generatedExpr(choices, 3)));
        return new StructuredProgram(statements);
    }

    /**
     * Generates one bounded statement list while retaining the active-loop depth for legal breaks.
     *
     * @param choices the deterministic choice source
     * @param depth the current nesting depth
     * @param loopDepth the number of enclosing loops
     * @param nextLoop the next fresh loop-counter suffix
     * @return immutable statements in source order
     */
    @NotNull
    @Unmodifiable
    private static List<Stmt> generatedStatements(@NotNull final Choices choices,
            final int depth,
            final int loopDepth,
            @NotNull final int[] nextLoop) {
        final int count = 1 + choices.number(MAX_GENERATED_STATEMENTS);
        final ArrayList<Stmt> statements = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            if (depth >= MAX_GENERATION_DEPTH) {
                statements.add(loopDepth > 0 && choices.flag()
                        ? new Break()
                        : new Assign(choices.flag() ? "x" : "y", generatedExpr(choices, 2)));
                continue;
            }
            final int selector = loopDepth > 0 ? choices.number(4) : choices.number(3);
            switch (selector) {
                case 0 -> statements.add(new Assign(
                        choices.flag() ? "x" : "y",
                        generatedExpr(choices, 2)));
                case 1 -> statements.add(new If(
                        new Binary(Op.LESS, generatedExpr(choices, 1), generatedExpr(choices, 1)),
                        generatedStatements(choices, depth + 1, loopDepth, nextLoop),
                        generatedStatements(choices, depth + 1, loopDepth, nextLoop)));
                case 2 -> statements.addAll(generatedLoop(choices, depth, loopDepth, nextLoop));
                default -> statements.add(new Break());
            }
        }
        return List.copyOf(statements);
    }

    /**
     * Generates one bounded loop with a fresh counter and an increment on every non-breaking iteration.
     *
     * @param choices the deterministic choice source
     * @param depth the current nesting depth
     * @param loopDepth the number of enclosing loops
     * @param nextLoop the next fresh loop-counter suffix
     * @return immutable counter initialization and one terminating loop
     */
    @NotNull
    @Unmodifiable
    private static List<Stmt> generatedLoop(@NotNull final Choices choices,
            final int depth,
            final int loopDepth,
            @NotNull final int[] nextLoop) {
        final String counter = "loop" + nextLoop[0]++;
        final ArrayList<Stmt> body = new ArrayList<>(generatedStatements(
                choices,
                depth + 1,
                loopDepth + 1,
                nextLoop));
        body.add(new Assign(counter, new Binary(Op.ADD, new Read(counter), new Literal(1))));
        return List.of(
                new Assign(counter, new Literal(0)),
                new While(
                        new Binary(Op.LESS, new Read(counter), new Literal(1L + choices.number(8))),
                        List.copyOf(body)));
    }

    /**
     * Generates one bounded expression tree.
     *
     * @param choices the deterministic choice source
     * @param depth the remaining binary depth
     * @return the generated expression
     */
    @NotNull
    private static Expr generatedExpr(@NotNull final Choices choices, final int depth) {
        if (depth == 0 || choices.number(4) == 0) {
            return switch (choices.number(4)) {
                case 0 -> new Literal(choices.number(21) - 10L);
                case 1 -> new Read("x");
                case 2 -> new Read("y");
                default -> new Read("input");
            };
        }
        final Op operation = Op.values()[choices.number(Op.values().length)];
        return new Binary(
                operation,
                generatedExpr(choices, depth - 1),
                generatedExpr(choices, depth - 1));
    }

    /**
     * Copies and validates an input environment.
     *
     * @param inputs the input environment
     * @return a mutable copy
     */
    @NotNull
    private static Map<String, Long> copyInputs(@NotNull final Map<String, Long> inputs) {
        Objects.requireNonNull(inputs, "inputs");
        final HashMap<String, Long> result = new HashMap<>();
        for (final Map.Entry<String, Long> entry : inputs.entrySet()) {
            result.put(
                    Objects.requireNonNull(entry.getKey(), "input key"),
                    Objects.requireNonNull(entry.getValue(), "input value"));
        }
        return result;
    }

    /**
     * Executes one statement list and propagates break or return signals.
     *
     * @param statements the statements to execute
     * @param variables the mutable variable environment
     * @param steps the shared step counter
     * @return the resulting control signal
     */
    @NotNull
    private static Signal execute(@NotNull final List<Stmt> statements,
            @NotNull final Map<String, Long> variables,
            @NotNull final StepCounter steps) {
        for (final Stmt statement : statements) {
            steps.tick();
            final Signal signal = switch (statement) {
                case Assign(final String variable, final Expr expression) -> {
                    variables.put(variable, evaluateExpression(expression, variables));
                    yield Signal.CONTINUE;
                }
                case If(final Expr condition, final List<Stmt> whenTrue, final List<Stmt> whenFalse) -> execute(
                        evaluateExpression(condition, variables) != 0L ? whenTrue : whenFalse,
                        variables,
                        steps);
                case While(final Expr condition, final List<Stmt> body) -> {
                    Signal loopSignal = Signal.CONTINUE;
                    while (evaluateExpression(condition, variables) != 0L) {
                        steps.tick();
                        final Signal bodySignal = execute(body, variables, steps);
                        if (bodySignal.kind == SignalKind.RETURN) {
                            loopSignal = bodySignal;
                            break;
                        }
                        if (bodySignal.kind == SignalKind.BREAK) {
                            break;
                        }
                    }
                    yield loopSignal;
                }
                case Break _ -> Signal.BREAK;
                case Return(final Expr expression) ->
                        new Signal(SignalKind.RETURN, evaluateExpression(expression, variables));
            };
            if (signal.kind != SignalKind.CONTINUE) {
                return signal;
            }
        }
        return Signal.CONTINUE;
    }

    /**
     * Evaluates an expression iteratively in post-order.
     *
     * @param expression the expression root
     * @param variables the current environment
     * @return the expression value
     */
    private static long evaluateExpression(@NotNull final Expr expression,
            @NotNull final Map<String, Long> variables) {
        final ArrayDeque<ExprFrame> work = new ArrayDeque<>();
        final ArrayDeque<Long> values = new ArrayDeque<>();
        work.addLast(new ExprFrame(expression, false));
        while (!work.isEmpty()) {
            final ExprFrame frame = work.removeLast();
            switch (frame.expression) {
                case Literal(final long value) -> values.addLast(value);
                case Read(final String variable) -> values.addLast(variables.getOrDefault(variable, 0L));
                case Binary(final Op operation, final Expr left, final Expr right) -> {
                    if (!frame.expanded) {
                        work.addLast(new ExprFrame(frame.expression, true));
                        work.addLast(new ExprFrame(right, false));
                        work.addLast(new ExprFrame(left, false));
                    } else {
                        final long rightValue = values.removeLast();
                        final long leftValue = values.removeLast();
                        values.addLast(apply(operation, leftValue, rightValue));
                    }
                }
            }
        }
        return values.getLast();
    }

    /**
     * Applies one binary operation with Java long arithmetic.
     *
     * @param operation the operation
     * @param left the left operand
     * @param right the right operand
     * @return the operation result
     */
    private static long apply(@NotNull final Op operation, final long left, final long right) {
        return switch (operation) {
            case ADD -> left + right;
            case SUB -> left - right;
            case LESS -> left < right ? 1L : 0L;
        };
    }

    /**
     * Defines closed statement variants used by the generator and lowerer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Stmt permits Assign, If, While, Break, Return {
    }

    /**
     * Assigns an expression result to a variable.
     *
     * @param variable the variable name
     * @param expression the assigned expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Assign(@NotNull String variable, @NotNull Expr expression) implements Stmt {

        /**
         * Validates the variable and expression.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Assign {
            Objects.requireNonNull(variable, "variable");
            Objects.requireNonNull(expression, "expression");
        }
    }

    /**
     * Selects one of two statement lists.
     *
     * @param condition the nonzero-is-true condition
     * @param whenTrue the true branch
     * @param whenFalse the false branch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record If(@NotNull Expr condition,
            @NotNull @Unmodifiable List<Stmt> whenTrue,
            @NotNull @Unmodifiable List<Stmt> whenFalse) implements Stmt {

        /**
         * Validates and copies all components.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        If {
            Objects.requireNonNull(condition, "condition");
            whenTrue = List.copyOf(Objects.requireNonNull(whenTrue, "whenTrue"));
            whenFalse = List.copyOf(Objects.requireNonNull(whenFalse, "whenFalse"));
        }
    }

    /**
     * Repeats a statement list while a condition is nonzero.
     *
     * @param condition the loop condition
     * @param body the loop body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record While(@NotNull Expr condition,
            @NotNull @Unmodifiable List<Stmt> body) implements Stmt {

        /**
         * Validates the condition and copies the body.
         *
         * @throws NullPointerException if a component or body element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        While {
            Objects.requireNonNull(condition, "condition");
            body = List.copyOf(Objects.requireNonNull(body, "body"));
        }
    }

    /**
     * Exits the innermost loop.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Break() implements Stmt {
    }

    /**
     * Returns one expression value from the program.
     *
     * @param expression the returned expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull Expr expression) implements Stmt {

        /**
         * Validates the expression.
         *
         * @throws NullPointerException if {@code expression} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Return {
            Objects.requireNonNull(expression, "expression");
        }
    }

    /**
     * Defines closed expression variants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr permits Literal, Read, Binary {
    }

    /**
     * Produces one signed long literal.
     *
     * @param value the literal value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Literal(long value) implements Expr {
    }

    /**
     * Reads one variable, yielding zero when unset.
     *
     * @param variable the variable name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Read(@NotNull String variable) implements Expr {

        /**
         * Validates the variable name.
         *
         * @throws NullPointerException if {@code variable} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Read {
            Objects.requireNonNull(variable, "variable");
        }
    }

    /**
     * Applies one binary operation to two expressions.
     *
     * @param operation the operation
     * @param left the left expression
     * @param right the right expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Binary(@NotNull Op operation, @NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Validates all components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Binary {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Lists arithmetic and comparison operations used by random expressions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Op {

        /**
         * Wrapping signed addition.
         */
        ADD,

        /**
         * Wrapping signed subtraction.
         */
        SUB,

        /**
         * Signed comparison yielding one or zero.
         */
        LESS
    }

    /**
     * Supplies bounded deterministic generator choices.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Choices {

        /**
         * Returns one choice in a non-empty bound.
         *
         * @param bound the positive exclusive bound
         * @return a value in {@code [0, bound)}
         */
        int number(final int bound);

        /**
         * Returns one deterministic boolean choice.
         *
         * @return the next flag
         */
        boolean flag();
    }

    /**
     * Adapts a splittable random source to bounded choices.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RandomChoices implements Choices {

        /**
         * Seeded random source.
         */
        @NotNull
        private final SplittableRandom random;

        /**
         * Creates choices from one seeded source.
         *
         * @param random the seeded source
         */
        private RandomChoices(@NotNull final SplittableRandom random) {
            this.random = random;
        }

        /**
         * Returns one bounded random number.
         *
         * @param bound the positive exclusive bound
         * @return a value in {@code [0, bound)}
         */
        @Override
        public int number(final int bound) {
            return this.random.nextInt(bound);
        }

        /**
         * Returns one random boolean.
         *
         * @return the next flag
         */
        @Override
        public boolean flag() {
            return this.random.nextBoolean();
        }
    }

    /**
     * Cycles over fuzz bytes to provide bounded generator choices.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteChoices implements Choices {

        /**
         * Defensive copy of the fuzz input.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Next byte offset.
         */
        private int offset;

        /**
         * Copies one fuzz input.
         *
         * @param bytes the fuzz bytes
         */
        private ByteChoices(@NotNull final byte[] bytes) {
            this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
            this.offset = 0;
        }

        /**
         * Maps the next unsigned byte into one bound.
         *
         * @param bound the positive exclusive bound
         * @return a value in {@code [0, bound)}
         */
        @Override
        public int number(final int bound) {
            if (this.bytes.length == 0) {
                return 0;
            }
            final int value = Byte.toUnsignedInt(this.bytes[this.offset % this.bytes.length]);
            this.offset++;
            return value % bound;
        }

        /**
         * Uses the low bit of the next byte.
         *
         * @return the next flag
         */
        @Override
        public boolean flag() {
            return this.number(2) != 0;
        }
    }

    /**
     * Stores one expression traversal frame.
     *
     * @param expression the expression at the frame
     * @param expanded whether children were already visited
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExprFrame(@NotNull Expr expression, boolean expanded) {

        /**
         * Validates the expression.
         *
         * @throws NullPointerException if {@code expression} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ExprFrame {
            Objects.requireNonNull(expression, "expression");
        }
    }

    /**
     * Distinguishes ordinary flow, loop exit and function return.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum SignalKind {

        /**
         * Continues with the next statement.
         */
        CONTINUE,

        /**
         * Exits the innermost loop.
         */
        BREAK,

        /**
         * Returns from the program.
         */
        RETURN
    }

    /**
     * Carries one reference-interpreter control result.
     *
     * @param kind the control-flow kind
     * @param value the returned value when applicable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signal(@NotNull SignalKind kind, long value) {

        /**
         * Ordinary fallthrough singleton.
         */
        @NotNull
        private static final Signal CONTINUE = new Signal(SignalKind.CONTINUE, 0L);

        /**
         * Innermost-loop exit singleton.
         */
        @NotNull
        private static final Signal BREAK = new Signal(SignalKind.BREAK, 0L);

        /**
         * Validates the signal kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Signal {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Enforces the shared deterministic reference step limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StepCounter {

        /**
         * Number of statements and loop iterations observed.
         */
        private int value;

        /**
         * Creates a zeroed counter.
         */
        private StepCounter() {
            this.value = 0;
        }

        /**
         * Advances one step and rejects an over-limit program.
         *
         * @throws IllegalStateException if the step limit is exceeded
         */
        private void tick() {
            this.value++;
            if (this.value > STEP_LIMIT) {
                throw new IllegalStateException("structured program exceeded " + STEP_LIMIT + " steps");
            }
        }
    }

    /**
     * Lowers structured statements while preserving block-sealing discipline.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Lowerer {

        /**
         * Mutable CFG under construction.
         */
        @NotNull
        private final Cfg<SsaInst> cfg;

        /**
         * On-demand SSA construction state.
         */
        @NotNull
        private final SsaBuilder<String, SsaInst> ssa;

        /**
         * Innermost-loop exit targets.
         */
        @NotNull
        private final ArrayDeque<BlockId> breakTargets;

        /**
         * Current open block.
         */
        @NotNull
        private BlockId current;

        /**
         * Whether control can reach the current block.
         */
        private boolean reachable;

        /**
         * Creates an entry block and emits sorted input definitions.
         *
         * @param inputs validated input assignments
         */
        private Lowerer(@NotNull final Map<String, Long> inputs) {
            this.cfg = Cfg.create(new SsaInsts());
            this.ssa = SsaBuilder.create(this.cfg, SsaInsts.zeroHook());
            this.breakTargets = new ArrayDeque<>();
            this.current = this.cfg.entry();
            this.reachable = true;
            final ArrayList<String> names = new ArrayList<>(inputs.keySet());
            names.sort(String::compareTo);
            for (final String name : names) {
                final ValueId value = this.cfg.result(
                        this.cfg.append(this.current, new SsaInst.Const(inputs.get(name))));
                this.ssa.define(name, this.current, value);
            }
            this.ssa.seal(this.current);
        }

        /**
         * Lowers statements in source order.
         *
         * @param statements the statements to lower
         */
        private void lowerStatements(@NotNull final List<Stmt> statements) {
            for (final Stmt statement : statements) {
                if (!this.reachable) {
                    return;
                }
                switch (statement) {
                    case Assign(final String variable, final Expr expression) -> {
                        final ValueId value = this.lowerExpression(expression);
                        this.ssa.define(variable, this.current, value);
                    }
                    case If(final Expr condition, final List<Stmt> whenTrue, final List<Stmt> whenFalse) ->
                            this.lowerIf(condition, whenTrue, whenFalse);
                    case While(final Expr condition, final List<Stmt> body) -> this.lowerWhile(condition, body);
                    case Break _ -> this.lowerBreak();
                    case Return(final Expr expression) -> this.lowerReturn(expression);
                }
            }
        }

        /**
         * Lowers one conditional and seals its join after both arms.
         *
         * @param condition the branch condition
         * @param whenTrue the true statements
         * @param whenFalse the false statements
         */
        private void lowerIf(@NotNull final Expr condition,
                @NotNull final List<Stmt> whenTrue,
                @NotNull final List<Stmt> whenFalse) {
            if (!this.reachable) {
                return;
            }
            final ValueId conditionValue = this.lowerExpression(condition);
            final BlockId trueBlock = this.cfg.addBlock();
            final BlockId falseBlock = this.cfg.addBlock();
            final BlockId join = this.cfg.addBlock();
            this.cfg.append(this.current, new SsaInst.Branch(
                    conditionValue,
                    new BlockCall(trueBlock, List.of()),
                    new BlockCall(falseBlock, List.of())));
            this.ssa.seal(trueBlock);
            this.ssa.seal(falseBlock);

            this.current = trueBlock;
            this.reachable = true;
            this.lowerStatements(whenTrue);
            final boolean trueFalls = this.reachable;
            if (trueFalls) {
                this.cfg.append(this.current, new SsaInst.Jump(new BlockCall(join, List.of())));
            }

            this.current = falseBlock;
            this.reachable = true;
            this.lowerStatements(whenFalse);
            final boolean falseFalls = this.reachable;
            if (falseFalls) {
                this.cfg.append(this.current, new SsaInst.Jump(new BlockCall(join, List.of())));
            }

            this.ssa.seal(join);
            this.current = join;
            this.reachable = trueFalls || falseFalls;
            if (!this.reachable) {
                final ValueId unreachable = this.ssa.use("$unreachable", join);
                this.cfg.append(join, new SsaInst.Return(unreachable));
            }
        }

        /**
         * Lowers one while loop with a late-sealed header and exit.
         *
         * @param condition the loop condition
         * @param body the loop body
         */
        private void lowerWhile(@NotNull final Expr condition, @NotNull final List<Stmt> body) {
            if (!this.reachable) {
                return;
            }
            final BlockId header = this.cfg.addBlock();
            final BlockId bodyBlock = this.cfg.addBlock();
            final BlockId exit = this.cfg.addBlock();
            this.cfg.append(this.current, new SsaInst.Jump(new BlockCall(header, List.of())));
            this.current = header;
            final ValueId conditionValue = this.lowerExpression(condition);
            this.cfg.append(header, new SsaInst.Branch(
                    conditionValue,
                    new BlockCall(bodyBlock, List.of()),
                    new BlockCall(exit, List.of())));
            this.ssa.seal(bodyBlock);
            this.breakTargets.addLast(exit);
            this.current = bodyBlock;
            this.reachable = true;
            this.lowerStatements(body);
            if (this.reachable) {
                this.cfg.append(this.current, new SsaInst.Jump(new BlockCall(header, List.of())));
            }
            this.breakTargets.removeLast();
            this.ssa.seal(header);
            this.ssa.seal(exit);
            this.current = exit;
            this.reachable = true;
        }

        /**
         * Lowers one loop exit and marks subsequent statements unreachable.
         */
        private void lowerBreak() {
            if (!this.reachable) {
                return;
            }
            final BlockId target = this.breakTargets.getLast();
            this.cfg.append(this.current, new SsaInst.Jump(new BlockCall(target, List.of())));
            this.reachable = false;
        }

        /**
         * Lowers one function return and marks subsequent statements unreachable.
         *
         * @param expression the returned expression
         */
        private void lowerReturn(@NotNull final Expr expression) {
            if (!this.reachable) {
                return;
            }
            final ValueId value = this.lowerExpression(expression);
            this.cfg.append(this.current, new SsaInst.Return(value));
            this.reachable = false;
        }

        /**
         * Lowers an expression iteratively in post-order.
         *
         * @param expression the expression root
         * @return the produced or reaching value
         */
        @NotNull
        private ValueId lowerExpression(@NotNull final Expr expression) {
            final ArrayDeque<ExprFrame> work = new ArrayDeque<>();
            final ArrayDeque<ValueId> values = new ArrayDeque<>();
            work.addLast(new ExprFrame(expression, false));
            while (!work.isEmpty()) {
                final ExprFrame frame = work.removeLast();
                switch (frame.expression) {
                    case Literal(final long value) -> values.addLast(this.cfg.result(
                            this.cfg.append(this.current, new SsaInst.Const(value))));
                    case Read(final String variable) -> values.addLast(this.ssa.use(variable, this.current));
                    case Binary(final Op operation, final Expr left, final Expr right) -> {
                        if (!frame.expanded) {
                            work.addLast(new ExprFrame(frame.expression, true));
                            work.addLast(new ExprFrame(right, false));
                            work.addLast(new ExprFrame(left, false));
                        } else {
                            final ValueId rightValue = values.removeLast();
                            final ValueId leftValue = values.removeLast();
                            final SsaInst instruction = switch (operation) {
                                case ADD -> new SsaInst.Add(leftValue, rightValue);
                                case SUB -> new SsaInst.Sub(leftValue, rightValue);
                                case LESS -> new SsaInst.Less(leftValue, rightValue);
                            };
                            values.addLast(this.cfg.result(this.cfg.append(this.current, instruction)));
                        }
                    }
                }
            }
            return values.getLast();
        }

        /**
         * Terminates any reachable fallthrough block and finishes SSA construction.
         *
         * @return the completed CFG
         */
        @NotNull
        private Cfg<SsaInst> finish() {
            if (this.reachable) {
                final ValueId zero = this.cfg.result(this.cfg.append(this.current, new SsaInst.Const(0)));
                this.cfg.append(this.current, new SsaInst.Return(zero));
            }
            this.ssa.finish();
            return this.cfg;
        }
    }
}
