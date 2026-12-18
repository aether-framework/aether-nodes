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

package de.splatgames.aether.nodes.pipeline.query.parity;

import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * Runs every engine-neutral cycle fixture against the batch evaluator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BatchCycleParityTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    @DisplayName("batch cycle recovery matches the shared parity contract")
    void verifiesFixture(@NotNull final CycleFixture fixture) {
        fixture.verify(BatchCycleParityTest::createEvaluator);
    }

    /**
     * Returns the fixed fixture stream in parity order.
     *
     * @return every reusable cycle fixture
     */
    @NotNull
    private static Stream<CycleFixture> fixtures() {
        return CycleParityFixtures.all().stream();
    }

    /**
     * Builds a batch evaluator from engine-neutral input seeds.
     *
     * @param inputs the fixed input seeds
     * @param executor the child executor, or {@code null} for inline fan-out
     * @return the fresh batch evaluator
     */
    @NotNull
    private static QueryEngine createEvaluator(@NotNull final List<InputSeed<?, ?>> inputs,
                                               @Nullable final Executor executor) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        for (final InputSeed<?, ?> input : inputs) {
            addSeed(builder, input);
        }
        if (executor != null) {
            builder.executor(executor);
        }
        return builder.build();
    }

    /**
     * Captures one seed's key and value types for the typed builder call.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param builder the evaluator builder
     * @param seed the typed input seed
     */
    private static <K, V> void addSeed(@NotNull final QueryEvaluator.Builder builder,
                                       @NotNull final InputSeed<K, V> seed) {
        builder.input(seed.input(), seed.key(), seed.value());
    }
}
