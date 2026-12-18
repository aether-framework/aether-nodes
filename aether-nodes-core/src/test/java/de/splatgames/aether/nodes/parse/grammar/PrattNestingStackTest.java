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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.IDENT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.kind;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that expressions nested to the default limit fit deliberately small stacks in fresh tier-one JVMs.
 *
 * <p>The child launcher disables higher compiler tiers and creates one exact-size platform thread per shape. That
 * isolates the proof from thread-stack caching and from the compilation state left by preceding Surefire tests. Every
 * shape reports the accepted boundary and its one-level-over diagnostic before the child exits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
class PrattNestingStackTest {

    /**
     * Default nesting limit that every shape reaches exactly.
     */
    private static final int LIMIT = ParseOptions.DEFAULT_MAX_NESTING;

    /**
     * Tier-one child stack for the parenthesis and ternary shapes.
     */
    private static final long EXPRESSION_STACK_BYTES = 512L * 1024L;

    /**
     * Tier-one child stack for the delimited shape.
     */
    private static final long SUBSCRIPT_STACK_BYTES = 288L * 1024L;

    /**
     * Seconds a child JVM may start, execute every shape and exit.
     */
    private static final long CHILD_JVM_SECONDS = 60L;

    /**
     * Seconds an unresponsive child gets to terminate after forceful destruction.
     */
    private static final long DESTROY_SECONDS = 2L;

    /**
     * Number of shallow parses that bring the driver into tier-one compiled code before the deep parse.
     */
    private static final int WARM_UP_ROUNDS = 2_000;

    /**
     * Nesting of each shallow warm-up parse.
     */
    private static final int WARM_UP_LEVELS = 8;

    /**
     * Longest wait for a shape's exact-size worker thread.
     */
    private static final long SHAPE_SECONDS = 60L;

    /**
     * Table of the parenthesis shapes.
     */
    @NotNull
    private static final OperatorTable SUM = OperatorTable.builder()
            .infixLeft(1, kind(BINARY), kind(PLUS))
            .build();

    /**
     * Table of the ternary shapes.
     */
    @NotNull
    private static final OperatorTable CONDITION = OperatorTable.builder()
            .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
            .build();

    /**
     * Table of the delimited shape, whose inner rule parses a complete expression with the same table.
     */
    @NotNull
    private static final OperatorTable SUBSCRIPT = OperatorTable.builder()
            .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), PrattNestingStackTest::subscript)
            .build();

    /**
     * Value callbacks for the value shapes.
     */
    @NotNull
    private static final PrattValues<Long> VALUES = new Sums();

    @Test
    @DisplayName("tier-one child JVMs distinguish the compact driver at every Pratt nesting boundary")
    void compactDriverFitsForcedTierOneStacks(@TempDir @NotNull final Path directory)
            throws IOException, InterruptedException {
        assertChild(
                directory,
                "expression",
                "512k",
                List.of(
                        "value-parentheses: at-limit=[]; beyond=[AN0202]",
                        "tree-parentheses: at-limit=[]; beyond=[AN0202]",
                        "value-ternaries: at-limit=[]; beyond=[AN0202]",
                        "tree-ternaries: at-limit=[]; beyond=[AN0202]"));
        assertChild(
                directory,
                "subscript",
                "288k",
                List.of("tree-subscripts: at-limit=[]; beyond=[AN0202]"));
    }

    /**
     * Launches one fresh tier-one JVM and checks every line reported by its selected shapes.
     *
     * @param directory temporary directory that retains child output on a failure
     * @param mode selected child shape group
     * @param stack child JVM and worker stack size
     * @param expected exact boundary reports expected from the child
     * @throws IOException if launching or reading child output fails
     * @throws InterruptedException if waiting for the child is interrupted
     */
    private static void assertChild(@NotNull final Path directory, @NotNull final String mode,
                                    @NotNull final String stack, @NotNull final List<String> expected)
            throws IOException, InterruptedException {
        final Path output = directory.resolve(mode + "-stdout.txt");
        final Path errors = directory.resolve(mode + "-stderr.txt");
        final List<String> command = List.of(
                javaLauncher(),
                "-XX:TieredStopAtLevel=1",
                "-Xss" + stack,
                "-cp",
                Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path"),
                StackMain.class.getName(),
                mode);
        final Process process = new ProcessBuilder(command)
                .redirectOutput(output.toFile())
                .redirectError(errors.toFile())
                .start();
        final boolean exited = process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        final boolean destroyed;
        if (exited) {
            destroyed = true;
        } else {
            process.destroyForcibly();
            destroyed = process.waitFor(DESTROY_SECONDS, TimeUnit.SECONDS);
        }
        final String childOutput = Files.readString(output, StandardCharsets.UTF_8);
        final String childErrors = Files.readString(errors, StandardCharsets.UTF_8);
        final int exitCode = exited || destroyed ? process.exitValue() : Integer.MIN_VALUE;

        assertAll(
                () -> assertThat(exited)
                        .as("child ended within %d seconds; command=%s%nstderr:%n%s",
                                CHILD_JVM_SECONDS, command, childErrors)
                        .isTrue(),
                () -> assertThat(destroyed)
                        .as("destroyed child ended within %d seconds; command=%s%nstderr:%n%s",
                                DESTROY_SECONDS, command, childErrors)
                        .isTrue(),
                () -> assertThat(exitCode)
                        .as("child exit status; command=%s%nstdout:%n%s%nstderr:%n%s",
                                command, childOutput, childErrors)
                        .isZero(),
                () -> assertThat(childOutput.lines().toList())
                        .as("child boundary reports; command=%s%nstderr:%n%s", command, childErrors)
                        .containsExactlyElementsOf(expected));
    }

    /**
     * Locates the launcher from the running test JVM.
     *
     * @return absolute path to the current JDK launcher
     */
    @NotNull
    private static String javaLauncher() {
        return Objects.requireNonNull(System.getProperty("java.home"), "java.home") + "/bin/java";
    }

    /**
     * Evaluates {@code levels} parentheses around one number.
     *
     * @param levels number of parenthesis pairs; each takes one nesting level below the entry
     * @return the diagnostic ids in reporting order
     */
    @NotNull
    static List<String> valueParentheses(final int levels) {
        return codes(PrattParsers.valueResult(parentheses(levels), ParseOptions.defaults(),
                parser -> Pratt.evaluate(parser, SUM, PrattNestingStackTest::parenthesizedValue, VALUES)));
    }

    /**
     * Parses {@code levels} parentheses around one number into events.
     *
     * @param levels number of parenthesis pairs; each takes one nesting level below the entry
     * @return the diagnostic ids in reporting order
     */
    @NotNull
    static List<String> treeParentheses(final int levels) {
        return codes(PrattParsers.treeResult(parentheses(levels), ParseOptions.tree(),
                parser -> Pratt.expression(parser, SUM, PrattNestingStackTest::parenthesizedNode)));
    }

    /**
     * Evaluates {@code levels} conditionals nested in their middle operands.
     *
     * @param levels number of conditionals; each middle takes one nesting level below the entry
     * @return the diagnostic ids in reporting order
     */
    @NotNull
    static List<String> valueTernaries(final int levels) {
        return codes(PrattParsers.valueResult(ternaries(levels), ParseOptions.defaults(),
                parser -> Pratt.evaluate(parser, CONDITION, PrattParsers::numberValue, VALUES)));
    }

    /**
     * Parses {@code levels} conditionals nested in their middle operands into events.
     *
     * @param levels number of conditionals; each middle takes one nesting level below the entry
     * @return the diagnostic ids in reporting order
     */
    @NotNull
    static List<String> treeTernaries(final int levels) {
        return codes(PrattParsers.treeResult(ternaries(levels), ParseOptions.tree(),
                parser -> Pratt.expression(parser, CONDITION, PrattParsers::nonRecordingAtom)));
    }

    /**
     * Parses {@code levels} subscripts nested in their inner expressions into events.
     *
     * @param levels number of subscripts; each takes two nesting levels, one for the group and one for its expression
     * @return the diagnostic ids in reporting order
     */
    @NotNull
    static List<String> treeSubscripts(final int levels) {
        final List<PrattParsers.Piece> pieces = new ArrayList<>(3 * levels + 1);
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(IDENT, "a"));
            pieces.add(piece(L_BRACKET, "["));
        }
        pieces.add(piece(IDENT, "a"));
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(R_BRACKET, "]"));
        }
        return codes(PrattParsers.treeResult(buffer(pieces), ParseOptions.tree(),
                parser -> Pratt.expression(parser, SUBSCRIPT, PrattParsers::nonRecordingAtom)));
    }

    /**
     * Evaluates a number or a parenthesized expression.
     *
     * @param parser the active parser
     * @return the value, or {@code null} when no atom starts
     */
    @Nullable
    private static Long parenthesizedValue(@NotNull final Parser parser) {
        if (!parser.eat(kind(L_PAREN))) {
            return PrattParsers.numberValue(parser);
        }
        final Long inner = Pratt.evaluate(parser, SUM, PrattNestingStackTest::parenthesizedValue, VALUES);
        if (inner == null) {
            parser.errorExpected();
        }
        parser.expect(kind(R_PAREN));
        return inner == null ? 0L : inner;
    }

    /**
     * Parses a literal or a parenthesized expression node.
     *
     * @param parser the active parser
     * @return the completed node, or {@code null} when no atom starts
     */
    @Nullable
    private static CompletedMarker parenthesizedNode(@NotNull final Parser parser) {
        if (!parser.at(kind(L_PAREN))) {
            return PrattParsers.nonRecordingAtom(parser);
        }
        final Marker marker = parser.open();
        parser.bump();
        if (Pratt.expression(parser, SUM, PrattNestingStackTest::parenthesizedNode) == null) {
            parser.errorExpected();
        }
        parser.expect(kind(R_PAREN));
        return marker.complete(kind(PAREN));
    }

    /**
     * Parses the expression inside one subscript.
     *
     * @param parser the active parser positioned after the opening bracket
     */
    private static void subscript(@NotNull final Parser parser) {
        if (Pratt.expression(parser, PrattNestingStackTest.SUBSCRIPT, PrattParsers::nonRecordingAtom) == null) {
            parser.errorExpected();
        }
    }

    /**
     * Builds {@code levels} parenthesis pairs around the number one.
     *
     * @param levels number of pairs
     * @return a newly built token buffer
     */
    @NotNull
    private static TokenBuffer parentheses(final int levels) {
        final List<PrattParsers.Piece> pieces = new ArrayList<>(2 * levels + 1);
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(L_PAREN, "("));
        }
        pieces.add(piece(NUMBER, "1"));
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(R_PAREN, ")"));
        }
        return buffer(pieces);
    }

    /**
     * Builds {@code levels} conditionals, each the middle operand of the one before it.
     *
     * @param levels number of conditionals
     * @return a newly built token buffer
     */
    @NotNull
    private static TokenBuffer ternaries(final int levels) {
        final List<PrattParsers.Piece> pieces = new ArrayList<>(4 * levels + 1);
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(NUMBER, "1"));
            pieces.add(piece(QUESTION, "?"));
        }
        pieces.add(piece(NUMBER, "1"));
        for (int index = 0; index < levels; index++) {
            pieces.add(piece(COLON, ":"));
            pieces.add(piece(NUMBER, "1"));
        }
        return buffer(pieces);
    }

    /**
     * Builds a token buffer from collected pieces.
     *
     * @param pieces the tokens in source order
     * @return a newly built token buffer
     */
    @NotNull
    private static TokenBuffer buffer(@NotNull final List<PrattParsers.Piece> pieces) {
        return PrattParsers.buffer(pieces.toArray(new PrattParsers.Piece[0]));
    }

    /**
     * Returns the diagnostic ids of one parse.
     *
     * @param result the finished parse
     * @return the ids in reporting order
     */
    @NotNull
    private static List<String> codes(@NotNull final ParseResult<?> result) {
        return result.diagnostics().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "code").id())
                .toList();
    }

    /**
     * Runs selected boundary shapes in a child JVM on exact-size fresh platform threads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class StackMain {

        /**
         * Prevents instantiation of the child-JVM entry point.
         */
        private StackMain() {
        }

        /**
         * Runs every shape selected by the launcher and fails the JVM after printing all observations when any differs.
         *
         * @param arguments one argument selecting either expression or subscript shapes
         * @throws InterruptedException if joining a worker is interrupted
         */
        public static void main(@NotNull final String[] arguments) throws InterruptedException {
            final String mode = arguments.length == 1 ? arguments[0] : "";
            final List<Shape> shapes = switch (mode) {
                case "expression" -> List.of(
                        new Shape("value-parentheses", PrattNestingStackTest::valueParentheses, LIMIT - 1),
                        new Shape("tree-parentheses", PrattNestingStackTest::treeParentheses, LIMIT - 1),
                        new Shape("value-ternaries", PrattNestingStackTest::valueTernaries, LIMIT - 1),
                        new Shape("tree-ternaries", PrattNestingStackTest::treeTernaries, LIMIT - 1));
                case "subscript" -> List.of(
                        new Shape("tree-subscripts", PrattNestingStackTest::treeSubscripts, (LIMIT - 1) / 2));
                default -> throw new IllegalArgumentException("unknown shape group: " + mode);
            };
            final long stackBytes = "expression".equals(mode) ? EXPRESSION_STACK_BYTES : SUBSCRIPT_STACK_BYTES;
            final List<Observation> observations = new ArrayList<>(shapes.size());
            for (final Shape shape : shapes) {
                final Observation observation = observe(shape, stackBytes);
                final String report = observation.report(shape.name);
                System.out.println(report);
                observations.add(observation);
            }
            final boolean matched = observations.stream().allMatch(Observation::matches);
            if (!matched) {
                throw new AssertionError("one or more nesting-boundary shapes failed");
            }
        }

        /**
         * Runs one shape on an exact-size fresh thread without catching its native-stack failure in parser code.
         *
         * @param shape boundary scenario to execute
         * @param stackBytes exact worker-thread stack size
         * @return observed diagnostics or a worker failure description
         * @throws InterruptedException if joining the worker is interrupted
         */
        @NotNull
        private static Observation observe(@NotNull final Shape shape, final long stackBytes)
                throws InterruptedException {
            final AtomicReference<List<String>> atLimit = new AtomicReference<>();
            final AtomicReference<List<String>> beyond = new AtomicReference<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread worker = Thread.ofPlatform()
                    .name("pratt-nesting-" + shape.name)
                    .daemon(true)
                    .stackSize(stackBytes)
                    .unstarted(() -> {
                        for (int round = 0; round < WARM_UP_ROUNDS; round++) {
                            if (!shape.parse.apply(WARM_UP_LEVELS).isEmpty()) {
                                throw new AssertionError("the shallow parse reported a diagnostic");
                            }
                        }
                        atLimit.set(shape.parse.apply(shape.levels));
                        beyond.set(shape.parse.apply(shape.levels + 1));
                    });
            worker.setUncaughtExceptionHandler((ignoredThread, thrown) -> failure.set(thrown));
            worker.start();
            final boolean finished = worker.join(Duration.ofSeconds(SHAPE_SECONDS));
            if (!finished) {
                worker.interrupt();
                worker.join(Duration.ofSeconds(DESTROY_SECONDS));
                return Observation.unfinished();
            }
            final Throwable thrown = failure.get();
            if (thrown != null) {
                return Observation.failed(thrown);
            }
            return Observation.completed(atLimit.get(), beyond.get());
        }
    }

    /**
     * Defines one boundary shape and its largest accepted level count.
     *
     * @param name stable report name
     * @param parse parse function returning diagnostic identifiers
     * @param levels largest accepted level count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shape(@NotNull String name, @NotNull IntFunction<List<String>> parse, int levels) {
    }

    /**
     * Retains the child worker's boundary result without retaining a native-stack throwable.
     *
     * @param atLimit diagnostics at the largest accepted level, or {@code null} after a failure
     * @param beyond diagnostics one level past the limit, or {@code null} after a failure
     * @param problem failure description, or {@code null} after a completed worker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Observation(@Nullable List<String> atLimit, @Nullable List<String> beyond,
                               @Nullable String problem) {

        /**
         * Creates a successful worker observation.
         *
         * @param atLimit diagnostics at the accepted boundary
         * @param beyond diagnostics one level beyond it
         * @return completed observation
         */
        @NotNull
        private static Observation completed(@Nullable final List<String> atLimit,
                                             @Nullable final List<String> beyond) {
            return new Observation(atLimit, beyond, null);
        }

        /**
         * Creates an observation for a worker that threw.
         *
         * @param failure uncaught worker failure
         * @return failed observation
         */
        @NotNull
        private static Observation failed(@NotNull final Throwable failure) {
            return new Observation(null, null, failure.getClass().getName());
        }

        /**
         * Creates an observation for a worker that missed its liveness deadline.
         *
         * @return unfinished observation
         */
        @NotNull
        private static Observation unfinished() {
            return new Observation(null, null, "did not finish within " + SHAPE_SECONDS + " seconds");
        }

        /**
         * Reports this observation in the stable line format the parent test checks.
         *
         * @param name shape name
         * @return one report line
         */
        @NotNull
        private String report(@NotNull final String name) {
            if (this.problem != null) {
                return name + ": failure=" + this.problem;
            }
            return name + ": at-limit=" + this.atLimit + "; beyond=" + this.beyond;
        }

        /**
         * Reports whether this observation proves both sides of the parser nesting boundary.
         *
         * @return {@code true} when the accepted input had no diagnostics and the next level had only AN0202
         */
        private boolean matches() {
            return this.problem == null
                    && List.of().equals(this.atLimit)
                    && List.of("AN0202").equals(this.beyond);
        }
    }

    /**
     * Adds the operands of sums and selects the middle operand of a conditional.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Sums implements PrattValues<Long> {

        /**
         * Creates the stateless callbacks.
         */
        private Sums() {
        }

        /**
         * Adds both operands, counting a missing one as zero.
         *
         * @param operator the reduced operator
         * @param left the left operand
         * @param right the right operand
         * @return the sum
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            return (left == null ? 0L : left) + (right == null ? 0L : right);
        }

        /**
         * Returns the middle operand, or zero when it is missing.
         *
         * @param condition the condition operand
         * @param whenTrue the middle operand
         * @param whenFalse the right operand
         * @return the selected value
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            return whenTrue == null ? 0L : whenTrue;
        }
    }
}
