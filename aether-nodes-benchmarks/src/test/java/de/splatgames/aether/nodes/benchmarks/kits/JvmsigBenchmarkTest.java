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
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic JVM-signature benchmark results and oracle state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JvmsigBenchmarkTest {

    @Test
    @DisplayName("compiles every pinned signature")
    void compilesEveryPinnedSignature() {
        final JvmsigBenchmark benchmark = new JvmsigBenchmark();
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.simpleMethod()).isEqualTo("(Ljava/lang/String;[I)V"),
                () -> assertThat(benchmark.genericMethod()).isEqualTo(
                        "<T:Ljava/lang/Object;>(Ljava/util/Map<Ljava/lang/String;"
                                + "Ljava/util/List<+TT;>;>;[I)V"),
                () -> assertThat(benchmark.typeOnly()).isEqualTo("[Ljava/util/Map;"),
                () -> assertThat(benchmark.constructorInner()).isEqualTo("(Lcom/example/E;I)V"),
                () -> assertThat(benchmark.withPlatformOracleWarm()).isEqualTo(
                        "(Ljava/util/Set;Ljava/util/Locale;)Ljava/util/Map;"));
    }

    @Test
    @DisplayName("cold state builds a fresh compiler backed by a private empty cache")
    void coldStateBuildsAFreshUncachedCompiler() {
        final JvmsigBenchmark benchmark = new JvmsigBenchmark();
        benchmark.setUp();
        final JvmsigBenchmark.ColdOracle cold = new JvmsigBenchmark.ColdOracle();
        cold.fresh();
        final SignatureCompiler first = cold.compiler();
        cold.fresh();
        final SignatureCompiler second = cold.compiler();

        assertAll(
                () -> assertThat(second).isNotSameAs(first),
                () -> assertThat(first.oracle()).isNotSameAs(ClassOracle.platform()),
                () -> assertThat(second.oracle()).isNotSameAs(ClassOracle.platform()),
                () -> assertThat(second.oracle()).isNotSameAs(first.oracle()),
                () -> assertThat(benchmark.withPlatformOracleColdCache(cold)).isEqualTo(
                        "(Ljava/util/Set;Ljava/util/Locale;)Ljava/util/Map;"));
    }

    @Test
    @DisplayName("negative lookup assumes the missing class with one warning through an uncached oracle")
    void negativeLookupAssumesTheClassWithOneWarning() {
        final JvmsigBenchmark benchmark = new JvmsigBenchmark();
        benchmark.setUp();

        final SignatureResult<CompiledMethod> first = benchmark.negativeLookup();
        final SignatureResult<CompiledMethod> second = benchmark.negativeLookup();

        assertAll(
                () -> assertThat(first.hasErrors()).isFalse(),
                () -> assertThat(first.hasWarnings()).isTrue(),
                () -> assertThat(first.diagnostics()).hasSize(1),
                () -> assertThat(first.valueOrThrow().descriptor())
                        .isEqualTo("(Lcom/example/missing/Payload;)V"),
                () -> assertThat(second.valueOrThrow().descriptor())
                        .isEqualTo(first.valueOrThrow().descriptor()),
                () -> assertThat(benchmark.uncached().oracle()).isNotSameAs(ClassOracle.platform()),
                () -> assertThat(benchmark.imported().oracle()).isSameAs(ClassOracle.platform()));
    }

    @Test
    @DisplayName("JDK references parse the pinned descriptor and generic signature")
    void jdkReferencesParseThePinnedTexts() {
        final JvmsigBenchmark benchmark = new JvmsigBenchmark();
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.jdkOfDescriptor().descriptorString())
                        .isEqualTo("(Ljava/lang/String;[I)V"),
                () -> assertThat(benchmark.jdkMethodSignatureParse().signatureString()).isEqualTo(
                        "<T:Ljava/lang/Object;>(Ljava/util/Map<Ljava/lang/String;"
                                + "Ljava/util/List<+TT;>;>;[I)V"));
    }
}
