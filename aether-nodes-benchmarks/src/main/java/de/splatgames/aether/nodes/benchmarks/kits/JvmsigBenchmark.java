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

package de.splatgames.aether.nodes.benchmarks.kits;

import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.NotNull;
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

import java.lang.classfile.MethodSignature;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures warm JVM signature compilation, class-oracle behavior and matching JDK parsing operations.
 * One invocation compiles or parses one prepared signature. Compiler construction, imports and constructor context are
 * prepared outside the measured methods, except that {@link ColdOracle} deliberately creates a fresh answer cache for
 * its one consumer before every invocation.
 *
 * <p>Scores are nanoseconds per signature. The cold-cache operation starts with an empty kit answer cache while the JVM
 * classes are already loaded; it performs ten non-initializing class lookups, six of which miss, plus compilation. The
 * negative lookup uses an uncached loader oracle and performs four failed lookups per invocation. Use {@code -prof gc}
 * to record normalized allocation in bytes per operation.
 *
 * <p>The benchmark state is read-only after {@link #setUp()} and is safe for concurrent benchmark invocations.
 * {@link ColdOracle} is thread-scoped because JMH rewrites it before each invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler
 * @see ClassOracle
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class JvmsigBenchmark {

    /**
     * Non-generic method declaration compiled through the fast descriptor path.
     */
    private static final String SIMPLE = "void foo(String s, int[] a)";

    /**
     * Generic method declaration with nested parameterized and wildcard types.
     */
    private static final String GENERIC =
            "<T> void foo(java.util.Map<String, java.util.List<? extends T>> m, int... a)";

    /**
     * Generic array type declaration compiled without a method model.
     */
    private static final String TYPE = "java.util.Map<String, java.util.List<Integer>>[]";

    /**
     * Inner-class constructor declaration compiled with an explicit enclosing-instance shape.
     */
    private static final String INNER = "Inner(int value)";

    /**
     * Imported declaration that asks the class oracle about resolved and rejected candidates.
     */
    private static final String IMPORTED =
            "Map<String, List<Integer>> index(Set<String> keys, Locale locale)";

    /**
     * Declaration whose fully qualified parameter type is absent from the platform loader.
     */
    private static final String MISSING = "void handle(com.example.missing.Payload payload)";

    /**
     * Descriptor parsed by the JDK reference operation.
     */
    private static final String DESCRIPTOR = "(Ljava/lang/String;[I)V";

    /**
     * Generic signature attribute parsed by the JDK reference operation.
     */
    private static final String GENERIC_ATTRIBUTE =
            "<T:Ljava/lang/Object;>(Ljava/util/Map<Ljava/lang/String;Ljava/util/List<+TT;>;>;[I)V";

    /**
     * Default compiler used by signatures that need no custom imports or oracle behavior.
     */
    @NotNull
    private SignatureCompiler defaults = SignatureCompiler.defaults();

    /**
     * Parsed inner-constructor input prepared outside the measured compilation.
     */
    @NotNull
    private SignatureInput innerInput = SignatureInput.of(INNER);

    /**
     * Inner-constructor context prepared outside the measured compilation.
     */
    @NotNull
    private SignatureContext innerContext = innerContext();

    /**
     * Imported-name compiler backed by the process-wide platform answer cache.
     */
    @NotNull
    private SignatureCompiler imported = SignatureCompiler.defaults();

    /**
     * Missing-type compiler backed directly by the uncached platform loader oracle.
     */
    @NotNull
    private SignatureCompiler uncached = SignatureCompiler.defaults();

    /**
     * Creates benchmark state for JMH.
     */
    public JvmsigBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds compilers and immutable inputs used by the measured methods.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.defaults = SignatureCompiler.defaults();
        this.innerInput = SignatureInput.of(INNER);
        this.innerContext = innerContext();
        this.imported = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();
        this.uncached = SignatureCompiler.builder()
                .oracle(ClassOracle.classLoader(ClassLoader.getPlatformClassLoader()))
                .build();
    }

    /**
     * Compiles the pinned non-generic method through the kit descriptor path.
     *
     * @return compiled JVM method descriptor
     */
    @Benchmark
    @NotNull
    public String simpleMethod() {
        return this.defaults.method(SIMPLE).valueOrThrow().descriptor();
    }

    /**
     * Compiles the pinned nested generic method and consumes its signature attribute.
     *
     * @return compiled generic method signature attribute
     */
    @Benchmark
    @NotNull
    public String genericMethod() {
        return Objects.requireNonNull(
                this.defaults.method(GENERIC).valueOrThrow().signatureAttribute(),
                "generic signature attribute");
    }

    /**
     * Compiles the pinned generic array type.
     *
     * @return erased JVM type descriptor
     */
    @Benchmark
    @NotNull
    public String typeOnly() {
        return this.defaults.type(TYPE).valueOrThrow().descriptor();
    }

    /**
     * Compiles the pinned non-static inner-class constructor shape.
     *
     * @return constructor descriptor including the synthetic enclosing-instance parameter
     */
    @Benchmark
    @NotNull
    public String constructorInner() {
        return this.defaults.constructor(this.innerInput, this.innerContext).valueOrThrow().descriptor();
    }

    /**
     * Compiles imported names through a freshly empty answer cache.
     * The JMH lifecycle supplies non-null thread-local state and invokes its setup immediately before measurement.
     *
     * @param cold thread-local compiler with a fresh kit answer cache
     * @return erased JVM method descriptor
     */
    @Benchmark
    @NotNull
    public String withPlatformOracleColdCache(@NotNull final ColdOracle cold) {
        return cold.compiler().method(IMPORTED).valueOrThrow().descriptor();
    }

    /**
     * Compiles imported names through the shared platform oracle, which JMH warm-up populates before measurement.
     *
     * @return erased JVM method descriptor
     */
    @Benchmark
    @NotNull
    public String withPlatformOracleWarm() {
        return this.imported.method(IMPORTED).valueOrThrow().descriptor();
    }

    /**
     * Compiles one declaration with a missing qualified type through an uncached loader oracle.
     * The returned value retains the assumed descriptor and its warning so both outcomes are consumed.
     *
     * @return successful assumed method model with one warning
     */
    @Benchmark
    @NotNull
    public SignatureResult<CompiledMethod> negativeLookup() {
        return this.uncached.method(MISSING);
    }

    /**
     * Parses the pinned erased descriptor through the JDK constant API.
     *
     * @return JDK method-type descriptor
     */
    @Benchmark
    @NotNull
    public MethodTypeDesc jdkOfDescriptor() {
        return MethodTypeDesc.ofDescriptor(DESCRIPTOR);
    }

    /**
     * Parses the pinned generic attribute through the JDK class-file API.
     *
     * @return JDK method-signature model
     */
    @Benchmark
    @NotNull
    public MethodSignature jdkMethodSignatureParse() {
        return MethodSignature.parseFrom(GENERIC_ATTRIBUTE);
    }

    /**
     * Returns the warm imported-name compiler for deterministic smoke-test inspection.
     *
     * @return compiler backed by the shared platform oracle
     */
    @NotNull
    SignatureCompiler imported() {
        return this.imported;
    }

    /**
     * Returns the missing-type compiler for deterministic smoke-test inspection.
     *
     * @return compiler backed directly by the platform class loader
     */
    @NotNull
    SignatureCompiler uncached() {
        return this.uncached;
    }

    /**
     * Builds the context for a constructor of a non-static inner class.
     *
     * @return inner-constructor context with enclosing class and class type parameters
     */
    @NotNull
    private static SignatureContext innerContext() {
        return SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lcom/example/E$Inner;"))
                .classTypeParameters("<V>", "<K>")
                .constructorShape(ConstructorShape.INNER)
                .outerClass(ClassDesc.ofDescriptor("Lcom/example/E;"))
                .build();
    }

    /**
     * Holds the imported-name compiler whose answer cache is recreated before one benchmark invocation.
     * The state is thread-confined, so replacing the compiler cannot race another measured invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #withPlatformOracleColdCache(ColdOracle)
     */
    @State(Scope.Thread)
    public static class ColdOracle {

        /**
         * Compiler carrying the fresh answer cache for the next invocation.
         */
        @NotNull
        private SignatureCompiler compiler = SignatureCompiler.defaults();

        /**
         * Creates benchmark state for JMH.
         */
        public ColdOracle() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Replaces the compiler with one backed by a new empty bounded cache.
         */
        @Setup(Level.Invocation)
        public void fresh() {
            this.compiler = SignatureCompiler.builder()
                    .imports(Imports.builder().onDemand("java.util").build())
                    .oracle(ClassOracle.caching(
                            ClassOracle.classLoader(ClassLoader.getPlatformClassLoader()),
                            4_096))
                    .build();
        }

        /**
         * Returns the compiler prepared for the current invocation.
         *
         * @return compiler with a fresh answer cache
         */
        @NotNull
        SignatureCompiler compiler() {
            return this.compiler;
        }
    }
}
