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

package de.splatgames.aether.nodes.benchmarks.runtime;

import de.splatgames.aether.nodes.runtime.Environment;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.Codes;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.FrameLayout;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.Objects;

/**
 * Compares primitive frame slots, boxed frame slots and name-keyed environments on loop and closure workloads.
 *
 * <p>Each benchmark worker owns its execution context and mutable activation state. Compiled code and sealed layouts
 * are created once with the benchmark state; each invocation creates fresh program values. The benchmarks report
 * measurement data only and impose no performance threshold.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Codes
 * @see Environment
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ClosureInterpreterBenchmark {

    /**
     * Exclusive loop bound for the sum workload.
     */
    private static final long LOOP_LIMIT = 100_000L;

    /**
     * Reusable source-less recursive call-site descriptor.
     */
    @NotNull
    private static final GuestCallSite FIB_SITE = new GuestCallSite("fib", null);

    /**
     * Primitive two-slot loop layout: index then sum.
     */
    @NotNull
    private final FrameLayout loopTypedLayout;

    /**
     * Object two-slot loop layout: boxed index then boxed sum.
     */
    @NotNull
    private final FrameLayout loopBoxedLayout;

    /**
     * Primitive one-slot recursive argument layout.
     */
    @NotNull
    private final FrameLayout fibTypedLayout;

    /**
     * Object one-slot recursive argument layout.
     */
    @NotNull
    private final FrameLayout fibBoxedLayout;

    /**
     * Object one-slot wrapper layout carrying an environment.
     */
    @NotNull
    private final FrameLayout environmentHolderLayout;

    /**
     * Precompiled environment-backed sum loop.
     */
    @NotNull
    private final StatementCode environmentLoop;

    /**
     * Precompiled primitive-slot sum loop.
     */
    @NotNull
    private final StatementCode typedLoop;

    /**
     * Precompiled boxed-slot sum loop.
     */
    @NotNull
    private final StatementCode boxedLoop;

    /**
     * Recursive call wrapper whose body reads a primitive argument frame.
     */
    @NotNull
    private final ObjectCode typedFibCall;

    /**
     * Recursive call wrapper whose body reads a boxed argument frame.
     */
    @NotNull
    private final ObjectCode boxedFibCall;

    /**
     * Recursive call wrapper whose body reads an environment from its frame.
     */
    @NotNull
    private final ObjectCode environmentFibCall;

    /**
     * Context recreated before each warmup or measurement iteration.
     */
    @NotNull
    private ExecutionContext context = ExecutionContext.create();

    /**
     * Creates all immutable layouts and compiled benchmark programs.
     */
    public ClosureInterpreterBenchmark() {
        this.loopTypedLayout = layout("loopTyped", 0, 2);
        this.loopBoxedLayout = layout("loopBoxed", 2, 0);
        this.fibTypedLayout = layout("fibTyped", 0, 1);
        this.fibBoxedLayout = layout("fibBoxed", 1, 0);
        this.environmentHolderLayout = layout("environmentHolder", 1, 0);
        this.typedLoop = Codes.whileLoop(
                Codes.localLessThan(0, LOOP_LIMIT),
                Codes.block(
                        Codes.assignLocalLong(1,
                                (frame, execution) -> frame.getLong(1) + frame.getLong(0)),
                        Codes.incrementLocal(0, 1L)));
        final BooleanCode boxedCondition = (frame, execution) -> ((Long) Objects.requireNonNull(frame.get(0)))
                .longValue() < LOOP_LIMIT;
        this.boxedLoop = Codes.whileLoop(
                boxedCondition,
                Codes.block(
                        Codes.assignLocal(1, (frame, execution) -> Long.valueOf(
                                ((Long) Objects.requireNonNull(frame.get(1))).longValue()
                                        + ((Long) Objects.requireNonNull(frame.get(0))).longValue())),
                        Codes.assignLocal(0, (frame, execution) -> Long.valueOf(
                                ((Long) Objects.requireNonNull(frame.get(0))).longValue() + 1L))));
        this.environmentLoop = Codes.whileLoop(
                (frame, execution) -> value(environment(frame), "i") < LOOP_LIMIT,
                (frame, execution) -> {
                    final Environment environment = environment(frame);
                    environment.assign("sum", Long.valueOf(
                            value(environment, "sum") + value(environment, "i")));
                    environment.assign("i", Long.valueOf(value(environment, "i") + 1L));
                    return de.splatgames.aether.nodes.runtime.code.Completion.NORMAL;
                });
        this.typedFibCall = Codes.call(FIB_SITE, this::executeTypedFib);
        this.boxedFibCall = Codes.call(FIB_SITE, this::executeBoxedFib);
        this.environmentFibCall = Codes.call(FIB_SITE, this::executeEnvironmentFib);
    }

    /**
     * Creates a fresh unlimited context before each JMH iteration.
     */
    @Setup(Level.Iteration)
    public void setUp() {
        this.context = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();
    }

    /**
     * Sums {@code 0..99,999} through primitive frame slots and typed code.
     *
     * @return 4,999,950,000
     */
    @Benchmark
    public long loopTyped() {
        final Frame frame = new Frame(this.loopTypedLayout, null);
        this.typedLoop.execute(frame, this.context);
        return frame.getLong(1);
    }

    /**
     * Sums {@code 0..99,999} through boxed object frame slots.
     *
     * @return 4,999,950,000
     */
    @Benchmark
    public long loopBoxed() {
        final Frame frame = new Frame(this.loopBoxedLayout, null);
        frame.set(0, Long.valueOf(0L));
        frame.set(1, Long.valueOf(0L));
        this.boxedLoop.execute(frame, this.context);
        return ((Long) Objects.requireNonNull(frame.get(1))).longValue();
    }

    /**
     * Sums {@code 0..99,999} through name-keyed environment closures.
     *
     * @return 4,999,950,000
     */
    @Benchmark
    public long loopEnvironment() {
        final Environment environment = Environment.root();
        environment.define("i", Long.valueOf(0L));
        environment.define("sum", Long.valueOf(0L));
        final Frame frame = new Frame(this.environmentHolderLayout, null);
        frame.set(0, environment);
        this.environmentLoop.execute(frame, this.context);
        return value(environment, "sum");
    }

    /**
     * Computes Fibonacci 20 through primitive argument frames and guest calls.
     *
     * @return 6,765
     */
    @Benchmark
    public long fibTyped() {
        final Frame frame = new Frame(this.fibTypedLayout, null);
        frame.setLong(0, 20L);
        return ((Long) Objects.requireNonNull(this.typedFibCall.execute(frame, this.context))).longValue();
    }

    /**
     * Computes Fibonacci 20 through boxed argument frames and guest calls.
     *
     * @return 6,765
     */
    @Benchmark
    public long fibBoxed() {
        final Frame frame = new Frame(this.fibBoxedLayout, null);
        frame.set(0, Long.valueOf(20L));
        return ((Long) Objects.requireNonNull(this.boxedFibCall.execute(frame, this.context))).longValue();
    }

    /**
     * Computes Fibonacci 20 through child environments and guest calls.
     *
     * @return 6,765
     */
    @Benchmark
    public long fibEnvironment() {
        final Environment environment = Environment.root();
        environment.define("n", Long.valueOf(20L));
        final Frame frame = new Frame(this.environmentHolderLayout, null);
        frame.set(0, environment);
        return ((Long) Objects.requireNonNull(this.environmentFibCall.execute(frame, this.context))).longValue();
    }

    /**
     * Executes one primitive-frame Fibonacci body.
     *
     * @param frame current argument frame
     * @param execution current execution context
     * @return boxed Fibonacci value
     */
    @NotNull
    private Object executeTypedFib(@NotNull final Frame frame, @NotNull final ExecutionContext execution) {
        final long value = frame.getLong(0);
        if (value <= 1L) {
            return Long.valueOf(value);
        }
        final Frame left = new Frame(this.fibTypedLayout, null);
        left.setLong(0, value - 1L);
        final Frame right = new Frame(this.fibTypedLayout, null);
        right.setLong(0, value - 2L);
        return Long.valueOf(((Long) Objects.requireNonNull(this.typedFibCall.execute(left, execution))).longValue()
                + ((Long) Objects.requireNonNull(this.typedFibCall.execute(right, execution))).longValue());
    }

    /**
     * Executes one boxed-frame Fibonacci body.
     *
     * @param frame current argument frame
     * @param execution current execution context
     * @return boxed Fibonacci value
     */
    @NotNull
    private Object executeBoxedFib(@NotNull final Frame frame, @NotNull final ExecutionContext execution) {
        final long value = ((Long) Objects.requireNonNull(frame.get(0))).longValue();
        if (value <= 1L) {
            return Long.valueOf(value);
        }
        final Frame left = new Frame(this.fibBoxedLayout, null);
        left.set(0, Long.valueOf(value - 1L));
        final Frame right = new Frame(this.fibBoxedLayout, null);
        right.set(0, Long.valueOf(value - 2L));
        return Long.valueOf(((Long) Objects.requireNonNull(this.boxedFibCall.execute(left, execution))).longValue()
                + ((Long) Objects.requireNonNull(this.boxedFibCall.execute(right, execution))).longValue());
    }

    /**
     * Executes one environment-backed Fibonacci body.
     *
     * @param frame wrapper frame carrying the current environment
     * @param execution current execution context
     * @return boxed Fibonacci value
     */
    @NotNull
    private Object executeEnvironmentFib(@NotNull final Frame frame, @NotNull final ExecutionContext execution) {
        final Environment environment = (Environment) Objects.requireNonNull(frame.get(0));
        final long value = value(environment, "n");
        if (value <= 1L) {
            return Long.valueOf(value);
        }
        final Frame left = environmentFrame(environment, value - 1L, this.environmentHolderLayout);
        final Frame right = environmentFrame(environment, value - 2L, this.environmentHolderLayout);
        final long leftValue = ((Long) Objects.requireNonNull(
                this.environmentFibCall.execute(left, execution))).longValue();
        final long rightValue = ((Long) Objects.requireNonNull(
                this.environmentFibCall.execute(right, execution))).longValue();
        return Long.valueOf(leftValue + rightValue);
    }

    /**
     * Creates a child environment and wrapper frame for one recursive argument.
     *
     * @param parent parent environment
     * @param argument recursive argument
     * @param layout sealed wrapper layout
     * @return wrapper frame containing the child environment
     */
    @NotNull
    private static Frame environmentFrame(@NotNull final Environment parent,
                                          final long argument,
                                          @NotNull final FrameLayout layout) {
        final Environment child = parent.child();
        child.define("n", Long.valueOf(argument));
        final Frame frame = new Frame(layout, null);
        frame.set(0, child);
        return frame;
    }

    /**
     * Reads the environment carried by a benchmark wrapper frame.
     *
     * @param frame wrapper frame
     * @return non-null carried environment
     */
    @NotNull
    private static Environment environment(@NotNull final Frame frame) {
        return (Environment) Objects.requireNonNull(frame.get(0));
    }

    /**
     * Reads a required boxed long from an environment.
     *
     * @param environment source environment
     * @param name bound name
     * @return unboxed long value
     */
    private static long value(@NotNull final Environment environment, @NotNull final String name) {
        return ((Long) Objects.requireNonNull(environment.lookup(name))).longValue();
    }

    /**
     * Creates one sealed frame layout with sequential names.
     *
     * @param name function name
     * @param objectSlots object-slot count
     * @param primitiveSlots primitive-slot count
     * @return sealed layout
     */
    @NotNull
    private static FrameLayout layout(@NotNull final String name,
                                      final int objectSlots,
                                      final int primitiveSlots) {
        final SlotScope scope = SlotScope.function(name);
        for (int slot = 0; slot < objectSlots; slot++) {
            scope.declare("o" + slot, null, SlotKind.OBJECT);
        }
        for (int slot = 0; slot < primitiveSlots; slot++) {
            scope.declare("p" + slot, null, SlotKind.PRIMITIVE);
        }
        scope.close();
        return scope.layout();
    }
}
