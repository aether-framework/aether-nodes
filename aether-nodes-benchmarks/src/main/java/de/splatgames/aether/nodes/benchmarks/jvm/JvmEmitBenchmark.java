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

package de.splatgames.aether.nodes.benchmarks.jvm;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures JVM class emission, hidden definition and exact method-handle invocation.
 *
 * <p>Steady-state methods reuse one emitter and source unit. Hidden definition uses non-strong classes so repeated
 * benchmark operations do not retain metaspace. {@link #firstUse()} owns no JMH state and includes construction of
 * every API object on a cold fork.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class JvmEmitBenchmark {

    /**
     * Creates the JMH benchmark object.
     */
    public JvmEmitBenchmark() {
    }

    /**
     * Emits one fresh deterministic class file and returns its encoded size.
     *
     * @param state thread-confined initialized emission state
     * @return the emitted class-file byte count
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    public long emit(@NotNull final Emitted state) {
        Objects.requireNonNull(state, "state");
        return emitFresh(state.requireEmitter(), state.requireUnit()).size();
    }

    /**
     * Defines one pre-emitted non-strong hidden class.
     *
     * @param state thread-confined initialized emission state
     * @return the VM-defined hidden class
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Class<?> defineHidden(@NotNull final Emitted state) {
        Objects.requireNonNull(state, "state");
        return ClassDefiner.hidden(DefinerAnchor.framework())
                .define(state.requireEmitted(), null)
                .type();
    }

    /**
     * Emits, defines, finds and invokes one generated increment method.
     *
     * @param state thread-confined initialized emission state
     * @return the literal invocation result {@code 42}
     * @throws Throwable if method-handle lookup or generated execution fails
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    public long emitDefineInvoke(@NotNull final Emitted state) throws Throwable {
        Objects.requireNonNull(state, "state");
        final EmittedClass emitted = emitFresh(state.requireEmitter(), state.requireUnit());
        return invoke(emitted);
    }

    /**
     * Measures the complete path without state setup warming any participating API.
     *
     * @return the literal invocation result {@code 42}
     * @throws Throwable if method-handle lookup or generated execution fails
     */
    @Benchmark
    @BenchmarkMode(Mode.SingleShotTime)
    @OutputTimeUnit(TimeUnit.MILLISECONDS)
    @Warmup(iterations = 0)
    @Measurement(iterations = 1)
    @Fork(5)
    public long firstUse() throws Throwable {
        final JvmEmitter emitter = JvmEmitter.defaults();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("bench.g", "x + 1"));
        return invoke(emitFresh(emitter, unit));
    }

    /**
     * Emits the deterministic benchmark class with one mapped increment method.
     *
     * @param emitter emitter used for the current operation
     * @param unit source unit whose expression span is marked
     * @return a fresh immutable emitted class
     */
    @NotNull
    private static EmittedClass emitFresh(@NotNull final JvmEmitter emitter, @NotNull final SourceUnit unit) {
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc name = ClassDesc.of(DefinerAnchor.framework().packageName(), "BenchmarkModule");
        return emitter.emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(0, 5));
                            code.lload(0).lconst_1().ladd().lreturn();
                        })).emittedOrThrow();
    }

    /**
     * Defines and invokes one benchmark emission through an exactly typed handle.
     *
     * @param emitted the generated increment class
     * @return the literal result {@code 42}
     * @throws Throwable if method-handle lookup or generated execution fails
     */
    private static long invoke(@NotNull final EmittedClass emitted) throws Throwable {
        final DefinedClass defined = ClassDefiner.hidden(DefinerAnchor.framework()).define(emitted, null);
        final MethodHandle handle = defined.findStatic(
                "run", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long));
        return (long) handle.invokeExact(41L);
    }

    /**
     * Holds one thread's warmed emitter, source unit and pre-emitted class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @State(Scope.Thread)
    public static class Emitted {

        /**
         * Source-map owner retained for the trial.
         */
        @Nullable
        private SourceMap sources;

        /**
         * Guest source unit marked in every emitted method.
         */
        @Nullable
        private SourceUnit unit;

        /**
         * Reusable immutable emitter.
         */
        @Nullable
        private JvmEmitter emitter;

        /**
         * Pre-emitted class used by the definition-only benchmark.
         */
        @Nullable
        private EmittedClass emitted;

        /**
         * Creates an initially unconfigured JMH thread state.
         */
        public Emitted() {
        }

        /**
         * Creates the reusable emitter, source map and pre-emitted class for one trial.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.sources = SourceMap.create();
            this.unit = this.sources.addRoot(SourceText.of("bench.g", "x + 1"));
            this.emitter = JvmEmitter.defaults();
            this.emitted = emitFresh(this.emitter, this.unit);
        }

        /**
         * Returns the initialized emitter.
         *
         * @return the trial emitter
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private JvmEmitter requireEmitter() {
            if (this.emitter == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.emitter;
        }

        /**
         * Returns the initialized source unit.
         *
         * @return the trial source unit
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private SourceUnit requireUnit() {
            if (this.unit == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.unit;
        }

        /**
         * Returns the pre-emitted class.
         *
         * @return the trial's immutable emission
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private EmittedClass requireEmitted() {
            if (this.emitted == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.emitted;
        }
    }
}
