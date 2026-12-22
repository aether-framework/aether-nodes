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

package de.splatgames.aether.nodes.query.parity;

import de.splatgames.aether.nodes.pipeline.query.parity.CycleFixture;
import de.splatgames.aether.nodes.pipeline.query.parity.CycleParityFixtures;
import de.splatgames.aether.nodes.pipeline.query.parity.InputSeed;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.InputWriter;
import de.splatgames.aether.nodes.query.Snapshot;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Runs every shared cycle fixture against a fresh incremental engine and snapshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class IncrementalCycleParityTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    @DisplayName("incremental cycle recovery matches the shared parity contract")
    void verifiesFixture(@NotNull final CycleFixture fixture) {
        final ArrayList<Snapshot> snapshots = new ArrayList<>();
        final ArrayList<IncrementalQueryEngine> engines = new ArrayList<>();
        try {
            fixture.verify((inputs, executor) -> createSnapshot(inputs, executor, snapshots, engines));
        } finally {
            for (int index = snapshots.size() - 1; index >= 0; index--) {
                snapshots.get(index).close();
            }
            for (int index = engines.size() - 1; index >= 0; index--) {
                engines.get(index).close();
            }
        }
    }

    /**
     * Returns every shared fixture in its fixed parity order.
     *
     * @return the reusable fixture stream
     */
    @NotNull
    private static Stream<CycleFixture> fixtures() {
        return CycleParityFixtures.all().stream();
    }

    /**
     * Builds, seeds and retains one engine and snapshot for method-level cleanup.
     *
     * @param inputs the fixed input seeds
     * @param executor the caller-owned child executor, or {@code null}
     * @param snapshots the snapshots retained for cleanup
     * @param engines the engines retained for cleanup
     * @return the fresh open snapshot
     */
    @NotNull
    private static Snapshot createSnapshot(@NotNull final List<InputSeed<?, ?>> inputs,
                                           @Nullable final Executor executor,
                                           @NotNull final List<Snapshot> snapshots,
                                           @NotNull final List<IncrementalQueryEngine> engines) {
        final IncrementalQueryEngine.Builder builder = IncrementalQueryEngine.builder();
        if (executor != null) {
            builder.executor(executor);
        }
        final IncrementalQueryEngine engine = builder.build();
        engines.add(engine);
        if (!inputs.isEmpty()) {
            engine.update(writer -> {
                for (final InputSeed<?, ?> input : inputs) {
                    addSeed(writer, input);
                }
            });
        }
        final Snapshot snapshot = engine.snapshot();
        snapshots.add(snapshot);
        return snapshot;
    }

    /**
     * Captures one seed's key and value types for the typed writer call.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param writer the active incremental writer
     * @param seed the typed input seed
     */
    private static <K, V> void addSeed(@NotNull final InputWriter writer,
                                       @NotNull final InputSeed<K, V> seed) {
        writer.set(seed.input(), seed.key(), seed.value());
    }
}
