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

package de.splatgames.aether.nodes.examples;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.examples.calc.CalcTrees;
import de.splatgames.aether.nodes.examples.calc.Calculator;
import de.splatgames.aether.nodes.examples.lines.LineConfigLanguage;
import de.splatgames.aether.nodes.examples.minic.MiniCFrontEnd;
import de.splatgames.aether.nodes.examples.mote.Mote;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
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
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that the expression grammars of the examples reach the default nesting limit in fresh tier-one JVMs.
 *
 * <p>The child launcher disables higher compiler tiers and creates one exact-size platform thread per grammar. That
 * isolates the check from thread-stack caching and from the compilation state left by preceding Surefire tests. Each
 * grammar reports both sides of its nesting boundary before the child exits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
@DisplayName("example expression grammars at the nesting limit in compiled code")
final class CompiledNestingStackTest {

    /**
     * Deepest accepted parenthesis nesting: the limit less the level of the outermost expression.
     */
    private static final int LEVELS = ParseOptions.DEFAULT_MAX_NESTING - 1;

    /**
     * Deepest accepted Mote nesting under its language-specific limit.
     */
    private static final int MOTE_LEVELS = 127;

    /**
     * Deepest accepted Mote nesting for constructs that consume two parser scopes per source level.
     */
    private static final int MOTE_DOUBLE_SCOPE_LEVELS = 63;

    /**
     * Exact tier-one child stack for every example expression grammar.
     */
    private static final long STACK_BYTES = 512L * 1024L;

    /**
     * Seconds a child JVM may start, execute every shape and exit.
     */
    private static final long CHILD_JVM_SECONDS = 60L;

    /**
     * Seconds an unresponsive child gets to terminate after forceful destruction.
     */
    private static final long DESTROY_SECONDS = 2L;

    /**
     * Number of shallow parses that bring a parser into tier-one compiled code before the deep parse.
     */
    private static final int WARM_UP_ROUNDS = 2_000;

    /**
     * Parenthesis nesting of each shallow warm-up parse.
     */
    private static final int WARM_UP_LEVELS = 8;

    /**
     * Longest wait for a grammar's exact-size worker thread.
     */
    private static final long SHAPE_SECONDS = 60L;

    @Test
    @DisplayName("tier-one child JVM proves every example grammar's accepted and rejected nesting boundaries")
    void grammarsFitForcedTierOneStack(@TempDir @NotNull final Path directory)
            throws IOException, InterruptedException {
        assertChild(
                directory,
                List.of(
                        "calculator: at-limit=COMPLETE/1/[]; beyond=INVALID/0/[AN0202]",
                        "calculator-records: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "line-configuration: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-blocks: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-parentheses: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-calls: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-if: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-part2: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "mote-part3: at-limit=COMPLETE/[]; beyond=INVALID/[AN0202]",
                        "minic-parentheses: at-limit=[]; beyond=[AN0202]"));
    }

    /**
     * Launches one fresh tier-one JVM and checks every line reported by its example grammar shapes.
     *
     * @param directory temporary directory that retains child output on a failure
     * @param expected exact boundary reports expected from the child
     * @throws IOException if launching or reading child output fails
     * @throws InterruptedException if waiting for the child is interrupted
     */
    private static void assertChild(@NotNull final Path directory, @NotNull final List<String> expected)
            throws IOException, InterruptedException {
        final Path output = directory.resolve("compiled-nesting-stdout.txt");
        final Path errors = directory.resolve("compiled-nesting-stderr.txt");
        final List<String> command = List.of(
                javaLauncher(),
                "-XX:TieredStopAtLevel=1",
                "-Xss512k",
                "-cp",
                Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path"),
                StackMain.class.getName());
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
                () -> assertEquals(
                        true,
                        exited,
                        () -> "child ended within %d seconds; command=%s%nstderr:%n%s"
                                .formatted(CHILD_JVM_SECONDS, command, childErrors)),
                () -> assertEquals(
                        true,
                        destroyed,
                        () -> "destroyed child ended within %d seconds; command=%s%nstderr:%n%s"
                                .formatted(DESTROY_SECONDS, command, childErrors)),
                () -> assertEquals(
                        0,
                        exitCode,
                        () -> "child exit status; command=%s%nstdout:%n%s%nstderr:%n%s"
                                .formatted(command, childOutput, childErrors)),
                () -> assertEquals(
                        expected,
                        childOutput.lines().toList(),
                        () -> "child boundary reports; command=%s%nstderr:%n%s"
                                .formatted(command, childErrors)));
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
     * Runs the example grammar boundary shapes in a child JVM on exact-size fresh platform threads.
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
         * Runs every example shape and fails the JVM after printing all observations when any differs.
         *
         * @param arguments unused launcher arguments
         * @throws InterruptedException if joining a worker is interrupted
         */
        public static void main(@NotNull final String[] arguments) throws InterruptedException {
            final List<Shape> shapes = List.of(
                    new Shape("calculator", LEVELS, CompiledNestingStackTest::calculator,
                            "COMPLETE/1/[]", "INVALID/0/[AN0202]"),
                    new Shape("calculator-records", LEVELS, CompiledNestingStackTest::calculatorRecords,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("line-configuration", LEVELS, CompiledNestingStackTest::lineConfiguration,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-blocks", MOTE_LEVELS, CompiledNestingStackTest::moteBlocks,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-parentheses", MOTE_LEVELS, CompiledNestingStackTest::moteParentheses,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-calls", MOTE_DOUBLE_SCOPE_LEVELS, CompiledNestingStackTest::moteCalls,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-if", MOTE_DOUBLE_SCOPE_LEVELS, CompiledNestingStackTest::moteIfs,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-part2", MOTE_LEVELS, CompiledNestingStackTest::motePartTwo,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("mote-part3", MOTE_LEVELS, CompiledNestingStackTest::motePartThree,
                            "COMPLETE/[]", "INVALID/[AN0202]"),
                    new Shape("minic-parentheses", LEVELS, CompiledNestingStackTest::miniCParentheses,
                            "[]", "[AN0202]"));
            final List<Observation> observations = new ArrayList<>(shapes.size());
            for (final Shape shape : shapes) {
                final Observation observation = observe(shape);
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
         * @return observed summaries or a worker failure description
         * @throws InterruptedException if joining the worker is interrupted
         */
        @NotNull
        private static Observation observe(@NotNull final Shape shape) throws InterruptedException {
            final AtomicReference<String> atLimit = new AtomicReference<>();
            final AtomicReference<String> beyond = new AtomicReference<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread worker = Thread.ofPlatform()
                    .name("example-nesting-" + shape.name)
                    .daemon(true)
                    .stackSize(STACK_BYTES)
                    .unstarted(() -> {
                        for (int round = 0; round < WARM_UP_ROUNDS; round++) {
                            if (!shape.expectedAtLimit.equals(shape.parse.apply(WARM_UP_LEVELS))) {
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
            return Observation.completed(atLimit.get(), beyond.get(), shape);
        }
    }

    /**
     * Evaluates the value calculator and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return stable status, value and diagnostic summary
     */
    @NotNull
    private static String calculator(final int levels) {
        final LanguageResult<Long> result = Calculator.evaluate(nested(levels));
        return result.status() + "/" + result.value() + "/" + codes(result.diagnostics());
    }

    /**
     * Parses the record calculator and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String calculatorRecords(final int levels) {
        final LanguageResult<?> result = CalcTrees.parse(nested(levels));
        return result.status() + "/" + codes(result.diagnostics());
    }

    /**
     * Parses line interpolation and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String lineConfiguration(final int levels) {
        final LanguageResult<?> result = LineConfigLanguage.parse(
                "deep.lines", "a = ${" + nested(levels) + "}\nb = 2\n");
        return result.status() + "/" + codes(result.diagnostics());
    }

    /**
     * Parses nested Mote blocks and summarizes one nesting level.
     *
     * @param levels block pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String moteBlocks(final int levels) {
        return syntax(Mote.parse("deep.mote", "{".repeat(levels) + "1" + "}".repeat(levels)));
    }

    /**
     * Parses nested Mote parentheses and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String moteParentheses(final int levels) {
        return syntax(Mote.parse("deep.mote", nested(levels)));
    }

    /**
     * Parses nested Mote calls and summarizes one nesting level.
     *
     * @param levels call pairs around one literal argument
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String moteCalls(final int levels) {
        return syntax(Mote.parse(
                "deep.mote", "f(".repeat(levels) + "1" + ")".repeat(levels)));
    }

    /**
     * Parses nested Mote conditional expressions and summarizes one nesting level.
     *
     * @param levels nested true conditionals
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String moteIfs(final int levels) {
        return syntax(Mote.parse(
                "deep.mote", "if true { ".repeat(levels) + "1" + " }".repeat(levels)));
    }

    /**
     * Parses Mote part two parentheses and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String motePartTwo(final int levels) {
        return syntax(de.splatgames.aether.nodes.examples.mote.part2.Mote.parse(
                "deep.mote", nested(levels)));
    }

    /**
     * Parses Mote part three blocks and summarizes one nesting level.
     *
     * @param levels block pairs around one literal
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String motePartThree(final int levels) {
        return syntax(de.splatgames.aether.nodes.examples.mote.part3.Mote.parse(
                "deep.mote", "{".repeat(levels) + "1" + "}".repeat(levels)));
    }

    /**
     * Summarizes one Mote checkpoint result without inspecting its tree.
     *
     * @param result completed facade result
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String syntax(@NotNull final LanguageResult<?> result) {
        return result.status() + "/" + codes(result.diagnostics());
    }

    /**
     * Parses MiniC expression parentheses and summarizes one nesting level.
     *
     * @param levels parenthesis pairs around one literal
     * @return diagnostic identifiers in stable order
     */
    @NotNull
    private static String miniCParentheses(final int levels) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("deep.c", "int v = " + nested(levels) + ";\n"), ResourceId.parse("mem:/deep.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        MiniCFrontEnd.c().parse(PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of())));
        return codes(diagnostics.snapshot()).toString();
    }

    /**
     * Surrounds the number one with parenthesis pairs.
     *
     * @param levels number of pairs
     * @return the nested spelling
     */
    @NotNull
    private static String nested(final int levels) {
        return "(".repeat(levels) + "1" + ")".repeat(levels);
    }

    /**
     * Returns the diagnostic ids of a finished collector in reporting order.
     *
     * @param diagnostics the immutable diagnostic list
     * @return the ids in order
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "code").id())
                .toList();
    }

    /**
     * Defines one example shape and the exact summaries at both sides of its nesting boundary.
     *
     * @param name stable report name
     * @param levels largest accepted nesting level for the shape
     * @param parse parse function returning a stable summary
     * @param expectedAtLimit summary at the largest accepted level
     * @param expectedBeyond summary one level beyond it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shape(@NotNull String name, int levels, @NotNull IntFunction<String> parse,
                         @NotNull String expectedAtLimit, @NotNull String expectedBeyond) {
    }

    /**
     * Retains one exact-size worker's boundary observations.
     *
     * @param atLimit summary at the accepted boundary, or {@code null} after a failure
     * @param beyond summary one level beyond it, or {@code null} after a failure
     * @param shape expected summaries for a completed worker, or {@code null} after a failure
     * @param problem failure description, or {@code null} after a completed worker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Observation(@Nullable String atLimit, @Nullable String beyond, @Nullable Shape shape,
                               @Nullable String problem) {

        /**
         * Creates a successful worker observation.
         *
         * @param atLimit summary at the accepted boundary
         * @param beyond summary one level beyond it
         * @param shape expected shape summaries
         * @return completed observation
         */
        @NotNull
        private static Observation completed(@Nullable final String atLimit, @Nullable final String beyond,
                                             @NotNull final Shape shape) {
            return new Observation(atLimit, beyond, shape, null);
        }

        /**
         * Creates an observation for a worker that threw.
         *
         * @param failure uncaught worker failure
         * @return failed observation
         */
        @NotNull
        private static Observation failed(@NotNull final Throwable failure) {
            return new Observation(null, null, null, failure.getClass().getName());
        }

        /**
         * Creates an observation for a worker that missed its liveness deadline.
         *
         * @return unfinished observation
         */
        @NotNull
        private static Observation unfinished() {
            return new Observation(null, null, null, "did not finish within " + SHAPE_SECONDS + " seconds");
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
         * Reports whether this observation proves both sides of one grammar's nesting boundary.
         *
         * @return {@code true} when both summaries equal their shape's expected values
         */
        private boolean matches() {
            return this.problem == null
                    && this.shape != null
                    && this.shape.expectedAtLimit.equals(this.atLimit)
                    && this.shape.expectedBeyond.equals(this.beyond);
        }
    }
}
