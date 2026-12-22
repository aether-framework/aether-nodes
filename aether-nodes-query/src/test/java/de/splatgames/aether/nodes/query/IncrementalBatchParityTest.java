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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Compares seeded random incremental DAGs with fresh batch evaluators after every update.
 * The deterministic work counts bound execution and verification independently of machine load; the test timeout is
 * only a preemptive hang backstop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalBatchParityTest {

    /**
     * Number of structural input keys.
     */
    private static final int KEY_COUNT = 4;

    /**
     * Number of input definitions.
     */
    private static final int INPUT_COUNT = 8;

    /**
     * Number of randomly shaped query definitions.
     */
    private static final int QUERY_COUNT = 10;

    /**
     * Number of updates per deterministic seed.
     */
    private static final int ROUND_COUNT = 25;

    @Test
    @DisplayName("incremental values, accumulations and metadata match fresh batch evaluation")
    @Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void matchesBatchAcrossSeededUpdates() {
        long executions = 0L;
        long deepVerifications = 0L;
        long shallowVerifications = 0L;
        long reads = 0L;
        for (int seed = 1; seed <= 12; seed++) {
            final SeedWork work = runSeed(seed);
            executions += work.executions();
            deepVerifications += work.deepVerifications();
            shallowVerifications += work.shallowVerifications();
            reads += work.reads();
        }

        final long totalExecutions = executions;
        final long totalDeepVerifications = deepVerifications;
        final long totalShallowVerifications = shallowVerifications;
        final long totalReads = reads;
        assertAll(
                () -> assertThat(totalExecutions).isEqualTo(4_995L),
                () -> assertThat(totalDeepVerifications).isEqualTo(7_732L),
                () -> assertThat(totalShallowVerifications).isEqualTo(34L),
                () -> assertThat(totalReads).isEqualTo(6_378L));
    }

    /**
     * Runs one deterministic update and parity sequence.
     *
     * @param seed the random seed
     * @return the counted engine work and root reads
     */
    @NotNull
    @SuppressWarnings("EnumOrdinal") // Every frozen durability constant must be sampled by declaration order.
    private static SeedWork runSeed(final int seed) {
        final Random random = new Random(seed);
        final ArrayList<InputDef<Integer, Integer>> mutableInputs = new ArrayList<>(INPUT_COUNT);
        for (int inputIndex = 0; inputIndex < INPUT_COUNT; inputIndex++) {
            mutableInputs.add(InputDef.of("input" + seed + "-" + inputIndex));
        }
        final List<InputDef<Integer, Integer>> inputs = List.copyOf(mutableInputs);
        final Integer[][] values = new Integer[INPUT_COUNT][KEY_COUNT];
        final Durability[][] durabilities = new Durability[INPUT_COUNT][KEY_COUNT];
        final Accumulator<String> trace = Accumulator.of("trace-" + seed);
        final List<QueryDef<Integer, Integer>> queries = buildQueries(random, inputs, trace, seed);
        long executions = 0L;
        long deepVerifications = 0L;
        long shallowVerifications = 0L;
        long totalReads = 0L;

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            for (int round = 0; round < ROUND_COUNT; round++) {
                final int operationCount = 1 + random.nextInt(3);
                final int[] inputIndices = new int[operationCount];
                final int[] keys = new int[operationCount];
                final Integer[] nextValues = new Integer[operationCount];
                final Durability[] nextDurabilities = new Durability[operationCount];
                for (int operationIndex = 0; operationIndex < operationCount; operationIndex++) {
                    final int inputIndex = random.nextInt(INPUT_COUNT);
                    final int key = random.nextInt(KEY_COUNT);
                    final Integer oldValue = values[inputIndex][key];
                    final Durability oldDurability = durabilities[inputIndex][key];
                    final int operation = random.nextInt(4);
                    final Integer nextValue;
                    final Durability nextDurability;
                    if (operation == 0) {
                        nextValue = null;
                        nextDurability = null;
                    } else if (operation == 1 && oldValue != null) {
                        nextValue = oldValue;
                        nextDurability = oldDurability;
                    } else if (operation == 2 && oldValue != null) {
                        nextValue = oldValue;
                        nextDurability = nextDurability(oldDurability);
                    } else {
                        nextValue = random.nextInt(21) - 10;
                        nextDurability = Durability.values()[random.nextInt(Durability.values().length)];
                    }
                    inputIndices[operationIndex] = inputIndex;
                    keys[operationIndex] = key;
                    nextValues[operationIndex] = nextValue;
                    nextDurabilities[operationIndex] = nextDurability;
                    values[inputIndex][key] = nextValue;
                    durabilities[inputIndex][key] = nextDurability;
                }
                engine.update(writer -> {
                    for (int operationIndex = 0; operationIndex < operationCount; operationIndex++) {
                        if (nextValues[operationIndex] == null) {
                            writer.remove(inputs.get(inputIndices[operationIndex]), keys[operationIndex]);
                        } else {
                            writer.set(inputs.get(inputIndices[operationIndex]), keys[operationIndex],
                                    nextValues[operationIndex], nextDurabilities[operationIndex]);
                        }
                    }
                });
                final QueryStatistics before = engine.statistics();

                final QueryEvaluator batch = freshEvaluator(inputs, values);
                final int reads = 1 + random.nextInt(QUERY_COUNT * KEY_COUNT);
                try (Snapshot snapshot = engine.snapshot()) {
                    for (int read = 0; read < reads; read++) {
                        final QueryDef<Integer, Integer> query = queries.get(random.nextInt(QUERY_COUNT));
                        final int rootKey = random.nextInt(KEY_COUNT);
                        final int expected = batch.get(query, rootKey);
                        assertThat(snapshot.get(query, rootKey))
                                .as("seed %s round %s query %s key %s", seed, round, query.name(), rootKey)
                                .isEqualTo(expected);
                        assertThat(snapshot.accumulated(query, rootKey, trace))
                                .as("trace seed %s round %s query %s key %s", seed, round, query.name(), rootKey)
                                .isEqualTo(batch.accumulated(query, rootKey, trace));
                        assertKnownMemoMetadata(engine, queries, snapshot.revision());
                    }
                }
                final QueryStatistics after = engine.statistics();
                final long roundExecutions = after.executions() - before.executions();
                final long roundDeepVerifications = after.deepVerifications() - before.deepVerifications();
                assertThat(roundExecutions)
                        .as("seed %s round %s executions", seed, round)
                        .isLessThanOrEqualTo(QUERY_COUNT * KEY_COUNT);
                assertThat(roundDeepVerifications)
                        .as("seed %s round %s deep verifications", seed, round)
                        .isLessThanOrEqualTo(QUERY_COUNT * KEY_COUNT);
                executions += roundExecutions;
                deepVerifications += roundDeepVerifications;
                shallowVerifications += after.shallowVerifications() - before.shallowVerifications();
                totalReads += reads;
            }
        }
        return new SeedWork(executions, deepVerifications, shallowVerifications, totalReads);
    }

    /**
     * Verifies revision metadata for every memo currently retained by the sampled query tables.
     *
     * @param engine the incremental engine under test
     * @param queries every query definition used by the sampled graph
     * @param revision the revision of the open snapshot
     */
    private static void assertKnownMemoMetadata(@NotNull final IncrementalQueryEngine engine,
                                                @NotNull final List<QueryDef<Integer, Integer>> queries,
                                                final long revision) {
        for (final QueryDef<Integer, Integer> query : queries) {
            for (int key = 0; key < KEY_COUNT; key++) {
                final MemoInfo info = engine.inspect(query, key);
                if ("MEMO".equals(info.state())) {
                    assertThat(info.changedAt()).isLessThanOrEqualTo(info.verifiedAt());
                    assertThat(info.verifiedAt()).isLessThanOrEqualTo(revision);
                }
            }
        }
    }

    /**
     * Builds a deterministic acyclic graph whose providers mix cross-key inputs, conditional earlier queries and side
     * channels.
     *
     * @param random the seeded shape source
     * @param inputs the input definitions
     * @param trace the side-channel family
     * @param seed the seed used in unique names
     * @return ten definitions in topological order
     */
    @NotNull
    private static List<QueryDef<Integer, Integer>> buildQueries(@NotNull final Random random,
            @NotNull final List<InputDef<Integer, Integer>> inputs,
            @NotNull final Accumulator<String> trace,
            final int seed) {
        final ArrayList<QueryDef<Integer, Integer>> queries = new ArrayList<>();
        for (int queryIndex = 0; queryIndex < QUERY_COUNT; queryIndex++) {
            final int current = queryIndex;
            final int inputMask = 1 + random.nextInt((1 << INPUT_COUNT) - 1);
            final int dependencyMask = queryIndex == 0 ? 0 : random.nextInt(1 << queryIndex);
            final int[] inputOffsets = new int[INPUT_COUNT];
            final int[] dependencyOffsets = new int[queryIndex];
            for (int inputIndex = 0; inputIndex < INPUT_COUNT; inputIndex++) {
                inputOffsets[inputIndex] = random.nextInt(KEY_COUNT);
            }
            for (int dependency = 0; dependency < queryIndex; dependency++) {
                dependencyOffsets[dependency] = random.nextInt(KEY_COUNT);
            }
            final int conditionalDependency = queryIndex == 0 ? -1 : random.nextInt(queryIndex);
            final int conditionalOffset = random.nextInt(KEY_COUNT);
            final QueryDef.Builder<Integer, Integer> builder = QueryDef.builder(
                    "q" + seed + "-" + queryIndex, (context, key) -> {
                        int sum = current + key;
                        for (int inputIndex = 0; inputIndex < INPUT_COUNT; inputIndex++) {
                            if ((inputMask & 1 << inputIndex) != 0) {
                                final int inputKey = Math.floorMod(key + inputOffsets[inputIndex], KEY_COUNT);
                                final Integer value = context.inputOrNull(inputs.get(inputIndex), inputKey);
                                sum += value == null ? 0 : value;
                            }
                        }
                        for (int dependency = 0; dependency < current; dependency++) {
                            if ((dependencyMask & 1 << dependency) != 0) {
                                final int dependencyKey = Math.floorMod(
                                        key + dependencyOffsets[dependency], KEY_COUNT);
                                sum += context.get(queries.get(dependency), dependencyKey);
                            }
                        }
                        if (conditionalDependency >= 0 && (sum & 1) == 0) {
                            final int dependencyKey = Math.floorMod(key + conditionalOffset, KEY_COUNT);
                            sum += context.get(queries.get(conditionalDependency), dependencyKey);
                        }
                        if ((sum & 1) != 0) {
                            context.accumulate(trace, "q" + current + ":" + key + ":" + sum);
                        }
                        return sum;
                    });
            if ((queryIndex % 3) == 0) {
                builder.noBackdate();
            }
            queries.add(builder.build());
        }
        return List.copyOf(queries);
    }

    /**
     * Builds one batch evaluator from the current present input pairs.
     *
     * @param inputs the input definitions
     * @param values the current nullable value matrix
     * @return a fresh evaluator
     */
    @NotNull
    private static QueryEvaluator freshEvaluator(@NotNull final List<InputDef<Integer, Integer>> inputs,
                                                 @NotNull final Integer[][] values) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        for (int inputIndex = 0; inputIndex < INPUT_COUNT; inputIndex++) {
            for (int key = 0; key < KEY_COUNT; key++) {
                final Integer value = values[inputIndex][key];
                if (value != null) {
                    builder.input(inputs.get(inputIndex), key, value);
                }
            }
        }
        return builder.build();
    }

    /**
     * Counts the deterministic work performed for one seed.
     *
     * @param executions the number of query provider executions
     * @param deepVerifications the number of deep memo verifications
     * @param shallowVerifications the number of shallow memo verifications
     * @param reads the number of root reads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SeedWork(long executions, long deepVerifications, long shallowVerifications, long reads) {
    }

    /**
     * Selects a different durability in cyclic declaration order.
     *
     * @param current the current non-null durability
     * @return the next durability
     */
    @NotNull
    private static Durability nextDurability(@NotNull final Durability current) {
        return switch (current) {
            case LOW -> Durability.MEDIUM;
            case MEDIUM -> Durability.HIGH;
            case HIGH -> Durability.LOW;
        };
    }
}
