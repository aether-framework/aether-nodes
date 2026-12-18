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

import de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.lang.constant.MethodTypeDesc;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures the first signature operation in a fresh JMH fork.
 * Each fork contributes one sample and executes no warm-up iteration. The harness has already loaded its own JDK
 * infrastructure, so each score is the cost of loading and first executing the selected kit and core front-end path,
 * and is a lower bound for an application's first call.
 *
 * <p>Scores are microseconds for one first invocation. The state has no mutable data and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaSignatures
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(20)
@Warmup(iterations = 0)
@Measurement(iterations = 1)
public class JvmsigFirstCallBenchmark {

    /**
     * Non-generic declaration compiled by the kit's first descriptor operation.
     */
    private static final String SIMPLE = "void foo(String s, int[] a)";

    /**
     * Generic declaration compiled by the kit's first generic-signature operation.
     */
    private static final String GENERIC =
            "<T> void foo(java.util.Map<String, java.util.List<? extends T>> m, int... a)";

    /**
     * Erased descriptor parsed by the JDK reference operation.
     */
    private static final String DESCRIPTOR = "(Ljava/lang/String;[I)V";

    /**
     * Creates benchmark state for JMH.
     */
    public JvmsigFirstCallBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Loads and first executes the kit's descriptor facade.
     *
     * @return compiled JVM method descriptor
     */
    @Benchmark
    @NotNull
    public String kitDescriptor() {
        return JavaSignatures.methodDescriptor(SIMPLE);
    }

    /**
     * Loads and first executes the kit path that creates a generic signature attribute.
     *
     * @return compiled generic method signature attribute
     */
    @Benchmark
    @NotNull
    public String kitGenericSignature() {
        return Objects.requireNonNull(
                JavaSignatures.method(GENERIC).signatureAttribute(),
                "generic signature attribute");
    }

    /**
     * Loads and first executes the matching JDK descriptor parser.
     *
     * @return parsed descriptor text
     */
    @Benchmark
    @NotNull
    public String jdkOfDescriptor() {
        return MethodTypeDesc.ofDescriptor(DESCRIPTOR).descriptorString();
    }
}
