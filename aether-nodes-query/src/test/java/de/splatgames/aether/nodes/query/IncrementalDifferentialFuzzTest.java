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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially checks edit scripts against a fresh batch evaluator after every commit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalDifferentialFuzzTest {

    /**
     * Number of structural keys exercised by every script.
     */
    private static final int KEY_COUNT = 8;

    /**
     * Number of external disk cells read by the loader.
     */
    private static final int DISK_KEY_COUNT = 4;

    /**
     * Maximum script bytes interpreted in one invocation.
     */
    private static final int MAX_SCRIPT_BYTES = 256;

    /**
     * Bit mask that selects every structural root key.
     */
    private static final int ALL_ROOTS_MASK = (1 << KEY_COUNT) - 1;

    /**
     * External disk marker that makes the loader fail.
     */
    private static final int DISK_FAILURE = Integer.MIN_VALUE;

    /**
     * External disk marker that makes the loader return an absence.
     */
    private static final int DISK_ABSENCE = Integer.MIN_VALUE + 1;

    /**
     * Direct host values.
     */
    private static final InputDef<Integer, Integer> VALUE = InputDef.of("fuzzValue");

    /**
     * Dynamic acyclic dependency masks.
     */
    private static final InputDef<Integer, Integer> EDGES = InputDef.of("fuzzEdges");

    /**
     * Loader-backed external values.
     */
    private static final InputDef<Integer, Integer> DISK = InputDef.<Integer, Integer>builder("fuzzDisk")
            .loader(IncrementalDifferentialFuzzTest::loadDisk)
            .build();

    /**
     * Ordered side-channel values compared between engines.
     */
    private static final Accumulator<String> TRACE = Accumulator.of("fuzzTrace");

    /**
     * Dynamic query whose dependencies are controlled by {@link #EDGES}.
     */
    private static final QueryDef<Integer, Integer> NODE = QueryDef.of(
            "fuzzNode", IncrementalDifferentialFuzzTest::evaluateNode);

    /**
     * Non-backdating caller used to exercise a second memo policy.
     */
    private static final QueryDef<Integer, Integer> SHADOW = QueryDef.<Integer, Integer>builder(
                    "fuzzShadow", (context, key) -> context.get(NODE, key) * 31 + key)
            .noBackdate()
            .build();

    /**
     * External disk image replaced atomically by script operations.
     */
    @NotNull
    private static volatile int[] disk = emptyDisk();

    /**
     * Counters enabled only while the incremental engine invokes the shared loader.
     */
    @Nullable
    private static volatile LoadCounters activeLoadCounters;

    /**
     * Loader failures observed while interpreting one complete script.
     */
    @NotNull
    private static final AtomicInteger scriptLoaderFailures = new AtomicInteger();

    @FuzzTest
    @DisplayName("incremental edit scripts stay equivalent to fresh batch evaluation")
    void fuzzEditScripts(@NotNull final byte[] input) {
        runScript(input);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("named edit scripts reach LRU, reload, failure and dynamic-edge states")
    void replaysNamedScenarios() {
        // 05 00 00 81 00 00 01 82 00 07 00 00 83 00 0f 00 00 84 00 0f:
        // LRU(1), sweep(1), a full read then two key-0-only reads that sweep earlier memo slots.
        final ScriptResult lruSweep = runScript(new byte[]{
                0x05,
                0x00, 0x00, (byte) 0x81, 0x00,
                0x00, 0x01, (byte) 0x82, 0x00,
                0x07,
                0x00, 0x00, (byte) 0x83, 0x00, 0x0f,
                0x00, 0x00, (byte) 0x84, 0x00, 0x0f
        });
        // 00 04 00 81 07 04 00 82 07 05 00 07: two disk writes and one explicit reload.
        final ScriptResult reloadDisk = runScript(new byte[]{
                0x00,
                0x04, 0x00, (byte) 0x81, 0x07,
                0x04, 0x00, (byte) 0x82, 0x07,
                0x05, 0x00, 0x07
        });
        // 00 04 00 00 07 04 00 81 07: failing disk cell followed by a successful replacement.
        final ScriptResult diskFailure = runScript(new byte[]{
                0x00,
                0x04, 0x00, 0x00, 0x07,
                0x04, 0x00, (byte) 0x81, 0x07
        });
        // 00 04 01 00 07 04 01 81 07: odd-node caught failure followed by disk repair and reload.
        final ScriptResult caughtFailureReload = runScript(new byte[]{
                0x00,
                0x04, 0x01, 0x00, 0x07,
                0x04, 0x01, (byte) 0x81, 0x07
        });
        // 00 02 00 06 07 02 00 08 07: dependency mask changes from nodes 1/2 to node 3.
        final ScriptResult dynamicEdges = runScript(new byte[]{
                0x00,
                0x02, 0x00, 0x06, 0x07,
                0x02, 0x00, 0x08, 0x07
        });
        // Empty input still performs the mandatory end-of-script commit and oracle pass.
        final ScriptResult empty = runScript(new byte[0]);

        assertAll(
                () -> assertThat(lruSweep.evictions()).isPositive(),
                () -> assertThat(lruSweep.sweptMemoSlots()).isPositive(),
                () -> assertThat(reloadDisk.reloadChanges()).isPositive(),
                () -> assertThat(diskFailure.queryFailures()).isPositive(),
                () -> assertThat(caughtFailureReload.reloadChanges()).isPositive(),
                () -> assertThat(caughtFailureReload.loaderFailures()).isPositive(),
                () -> assertThat(caughtFailureReload.queryFailures()).isZero(),
                () -> assertThat(dynamicEdges.commits()).isGreaterThanOrEqualTo(3),
                () -> assertThat(empty.commits()).isEqualTo(1));
    }

    /**
     * Interprets one bounded script and applies its edits to one fresh incremental engine.
     *
     * @param input arbitrary script bytes
     * @return shape evidence from the completed replay
     */
    @NotNull
    private static ScriptResult runScript(@NotNull final byte[] input) {
        final byte[] script = Arrays.copyOf(input, Math.min(input.length, MAX_SCRIPT_BYTES));
        final ByteCursor cursor = new ByteCursor(script);
        final int configuration = cursor.hasRemaining() ? cursor.nextUnsigned() : 0;
        final int lruCapacity = configuration & 0x03;
        final int sweepAfter = configuration >>> 2 & 0x03;
        final int loaderOrdinal = configuration >>> 4 & 0x03;
        final Durability loaderDurability = loaderOrdinal == 3
                ? Durability.LOW : Durability.values()[loaderOrdinal];
        final IncrementalQueryEngine.Builder builder = IncrementalQueryEngine.builder()
                .loaderDurability(DISK, loaderDurability);
        if (lruCapacity > 0) {
            builder.lru(NODE, lruCapacity);
        }
        if (sweepAfter > 0) {
            builder.sweepAfter(sweepAfter);
        }

        final Integer[] values = new Integer[KEY_COUNT];
        final Integer[] edges = new Integer[KEY_COUNT];
        final Integer[] diskOverrides = new Integer[KEY_COUNT];
        final ArrayList<Edit> edits = new ArrayList<>();
        final ScriptProgress progress = new ScriptProgress();
        disk = emptyDisk();
        activeLoadCounters = null;
        scriptLoaderFailures.set(0);
        try (IncrementalQueryEngine engine = builder.build()) {
            while (cursor.hasRemaining()) {
                final int encodedOperation = cursor.nextUnsigned();
                final int operation = encodedOperation & 0x07;
                final int required = requiredOperands(operation);
                if (!cursor.has(required)) {
                    break;
                }
                if (operation == 7) {
                    progress.record(commit(
                            engine, edits, values, edges, diskOverrides, lruCapacity, sweepAfter,
                            rootMask(encodedOperation), progress.evictions));
                    edits.clear();
                } else {
                    parseEdit(operation, cursor, edits, values, edges, diskOverrides);
                }
            }
            progress.record(commit(
                    engine, edits, values, edges, diskOverrides, lruCapacity, sweepAfter, ALL_ROOTS_MASK,
                    progress.evictions));
            return new ScriptResult(
                    progress.evictions, progress.sweptMemoSlots, progress.reloadChanges, progress.queryFailures,
                    scriptLoaderFailures.get(), progress.commits);
        } finally {
            activeLoadCounters = null;
        }
    }

    /**
     * Decodes a commit's root-read selection from the high operation bits.
     *
     * <p>Zero preserves all-root coverage. Non-zero values select one root, allowing later commits to leave retained
     * memos old enough for sweep maintenance to remove.
     *
     * @param encodedOperation the full commit operation byte
     * @return a non-empty structural-key bit mask
     */
    private static int rootMask(final int encodedOperation) {
        final int selector = encodedOperation >>> 3;
        if (selector == 0) {
            return ALL_ROOTS_MASK;
        }
        return 1 << ((selector - 1) % KEY_COUNT);
    }

    /**
     * Counts every query-table entry before or after writer maintenance.
     *
     * @param engine the engine whose tables are observed while no snapshot is open
     * @return the aggregate retained query-slot count
     */
    private static long querySlotCount(@NotNull final IncrementalQueryEngine engine) {
        return engine.querySlotCount(NODE) + engine.querySlotCount(SHADOW);
    }

    /**
     * Samples which definition-key pairs retain a memo before writer maintenance.
     *
     * @param engine the engine whose tables are observed while no snapshot is open
     * @return memo presence ordered by {@code NODE}, {@code SHADOW}, then structural key
     */
    @NotNull
    private static boolean[] memoSlots(@NotNull final IncrementalQueryEngine engine) {
        final boolean[] result = new boolean[KEY_COUNT * 2];
        int index = 0;
        for (final QueryDef<Integer, Integer> query : List.of(NODE, SHADOW)) {
            for (int key = 0; key < KEY_COUNT; key++) {
                final String state = engine.inspect(query, key).state();
                result[index++] = "MEMO".equals(state) || "EVICTED".equals(state);
            }
        }
        return result;
    }

    /**
     * Counts memo-bearing pairs from the pre-maintenance sample whose slots are absent after maintenance.
     *
     * @param engine the engine observed after maintenance and before root reads
     * @param before memo presence sampled before the update
     * @return the number of memo slots removed by age sweeping
     */
    private static int removedMemoSlots(@NotNull final IncrementalQueryEngine engine,
                                        @NotNull final boolean[] before) {
        int result = 0;
        int index = 0;
        for (final QueryDef<Integer, Integer> query : List.of(NODE, SHADOW)) {
            for (int key = 0; key < KEY_COUNT; key++) {
                if (before[index] && "EMPTY".equals(engine.inspect(query, key).state())) {
                    result++;
                }
                index++;
            }
        }
        return result;
    }

    /**
     * Returns the number of bytes needed after one operation byte.
     *
     * @param operation the normalized operation number
     * @return the required operand count
     */
    private static int requiredOperands(final int operation) {
        return switch (operation) {
            case 0 -> 3;
            case 1, 3, 5 -> 1;
            case 2, 4, 6 -> 2;
            case 7 -> 0;
            default -> throw new IllegalStateException("unknown operation: " + operation);
        };
    }

    /**
     * Applies one complete non-commit instruction to the reference model and pending writer buffer.
     *
     * @param operation the normalized operation number
     * @param cursor the positioned operand cursor
     * @param edits pending update operations
     * @param values modeled direct values
     * @param edges modeled dependency masks
     * @param diskOverrides modeled loader overrides
     * @throws IllegalStateException if {@code operation} is not a non-commit instruction
     */
    private static void parseEdit(final int operation, @NotNull final ByteCursor cursor,
                                  @NotNull final ArrayList<Edit> edits, @NotNull final Integer[] values,
                                  @NotNull final Integer[] edges, @NotNull final Integer[] diskOverrides) {
        final int key = cursor.nextUnsigned() % KEY_COUNT;
        switch (operation) {
            case 0 -> {
                final int value = cursor.nextUnsigned() - 128;
                final int durability = cursor.nextUnsigned() % Durability.values().length;
                values[key] = value;
                edits.add(new Edit(operation, key, value, durability));
            }
            case 1 -> {
                values[key] = null;
                edits.add(new Edit(operation, key, 0, 0));
            }
            case 2 -> {
                final int mask = cursor.nextUnsigned();
                edges[key] = mask;
                edits.add(new Edit(operation, key, mask, 0));
            }
            case 3 -> {
                edges[key] = null;
                edits.add(new Edit(operation, key, 0, 0));
            }
            case 4 -> {
                final int encoded = cursor.nextUnsigned() - 128;
                final int external = encoded == -128
                        ? DISK_FAILURE : encoded == -127 ? DISK_ABSENCE : encoded;
                replaceDiskCell(key, external);
                diskOverrides[key] = null;
                edits.add(new Edit(5, key, 0, 0));
            }
            case 5 -> {
                diskOverrides[key] = null;
                edits.add(new Edit(operation, key, 0, 0));
            }
            case 6 -> {
                final int value = cursor.nextUnsigned() - 128;
                diskOverrides[key] = value;
                edits.add(new Edit(operation, key, value, 0));
            }
            default -> throw new IllegalStateException("unknown edit operation: " + operation);
        }
    }

    /**
     * Commits pending edits, checks maintenance invariants, and compares selected roots with a fresh batch evaluator.
     *
     * @param engine the incremental engine
     * @param edits pending ordered writer operations
     * @param values modeled direct values
     * @param edges modeled dependency masks
     * @param diskOverrides modeled loader overrides
     * @param lruCapacity the configured NODE capacity, or zero
     * @param sweepAfter the configured sweep age, or zero
     * @param rootMask keys read after this commit
     * @param previousEvictions the prior cumulative eviction count
     * @return one commit's cumulative and shape observations
     */
    @NotNull
    private static CommitObservation commit(@NotNull final IncrementalQueryEngine engine,
            @NotNull final List<Edit> edits,
            @NotNull final Integer[] values, @NotNull final Integer[] edges,
            @NotNull final Integer[] diskOverrides, final int lruCapacity, final int sweepAfter, final int rootMask,
            final long previousEvictions) {
        boolean containsReload = false;
        for (final Edit edit : edits) {
            if (edit.operation() == 5) {
                containsReload = true;
            }
        }
        final long beforeRevision = engine.revision();
        final long beforeSlotCount = querySlotCount(engine);
        final boolean[] memoSlotsBefore = memoSlots(engine);
        engine.update(writer -> {
            for (final Edit edit : edits) {
                applyEdit(writer, edit);
            }
        });
        final long revision = engine.revision();
        final boolean advanced = revision > beforeRevision;

        assertMaintenanceBounds(engine, lruCapacity, sweepAfter, advanced, revision);
        final long afterMaintenanceSlotCount = querySlotCount(engine);
        final long removedSlots = Math.max(0L, beforeSlotCount - afterMaintenanceSlotCount);
        final int sweptMemoSlots = sweepAfter > 0 && advanced && removedSlots > 0L
                ? removedMemoSlots(engine, memoSlotsBefore) : 0;
        final LoadCounters counters = new LoadCounters();
        final QueryEvaluator batch = freshBatch(values, edges, diskOverrides);
        int queryFailures = 0;
        try (Snapshot snapshot = engine.snapshot()) {
            for (int key = 0; key < KEY_COUNT; key++) {
                if ((rootMask & 1 << key) == 0) {
                    continue;
                }
                queryFailures += compareRoot(snapshot, batch, NODE, key, counters);
                queryFailures += compareRoot(snapshot, batch, SHADOW, key, counters);
            }
        }
        assertMetadataAndStatistics(engine, revision, previousEvictions);
        for (int key = 0; key < KEY_COUNT; key++) {
            assertThat(counters.calls().get(key))
                    .as("loader calls for disk key %s", key)
                    .isLessThanOrEqualTo(1 + counters.failures().get(key));
        }
        return new CommitObservation(
                engine.statistics().evictions(), sweptMemoSlots, containsReload && advanced ? 1 : 0, queryFailures);
    }

    /**
     * Applies one parsed writer operation.
     *
     * @param writer active buffered writer
     * @param edit parsed operation
     * @throws IllegalStateException if the parsed operation is unknown
     */
    private static void applyEdit(@NotNull final InputWriter writer, @NotNull final Edit edit) {
        switch (edit.operation()) {
            case 0 -> writer.set(VALUE, edit.key(), edit.value(), Durability.values()[edit.durability()]);
            case 1 -> writer.remove(VALUE, edit.key());
            case 2 -> writer.set(EDGES, edit.key(), edit.value());
            case 3 -> writer.remove(EDGES, edit.key());
            case 5 -> writer.reload(DISK, edit.key());
            case 6 -> writer.set(DISK, edit.key(), edit.value());
            default -> throw new IllegalStateException("unknown buffered operation: " + edit.operation());
        }
    }

    /**
     * Checks update-time LRU and sweep postconditions before root reads repopulate slots.
     *
     * @param engine the maintained engine
     * @param lruCapacity the configured NODE capacity, or zero
     * @param sweepAfter the configured sweep age, or zero
     * @param advanced whether the commit advanced the revision
     * @param revision the post-commit revision
     */
    private static void assertMaintenanceBounds(@NotNull final IncrementalQueryEngine engine,
                                                final int lruCapacity, final int sweepAfter,
                                                final boolean advanced, final long revision) {
        int liveNodes = 0;
        for (int key = 0; key < KEY_COUNT; key++) {
            if ("MEMO".equals(engine.inspect(NODE, key).state())) {
                liveNodes++;
            }
        }
        if (lruCapacity > 0) {
            assertThat(liveNodes).isLessThanOrEqualTo(lruCapacity);
        }
        if (sweepAfter > 0 && advanced) {
            final long threshold = revision - sweepAfter;
            assertNotOlderThan(engine, NODE, threshold);
            assertNotOlderThan(engine, SHADOW, threshold);
        }
    }

    /**
     * Checks that retained memo metadata satisfies one sweep threshold.
     *
     * @param engine the maintained engine
     * @param query the inspected definition
     * @param threshold the oldest permitted verification revision
     */
    private static void assertNotOlderThan(@NotNull final IncrementalQueryEngine engine,
                                           @NotNull final QueryDef<Integer, Integer> query,
                                           final long threshold) {
        for (int key = 0; key < KEY_COUNT; key++) {
            final MemoInfo info = engine.inspect(query, key);
            if ("MEMO".equals(info.state()) || "EVICTED".equals(info.state())) {
                assertThat(info.verifiedAt()).isGreaterThanOrEqualTo(threshold);
            }
        }
    }

    /**
     * Compares one value read and its ordered accumulation between the two engines.
     *
     * @param snapshot the incremental snapshot
     * @param batch the fresh batch evaluator
     * @param query the root definition
     * @param key the root key
     * @param counters incremental loader counters
     * @return one when the root query failed, otherwise zero
     */
    private static int compareRoot(@NotNull final Snapshot snapshot, @NotNull final QueryEvaluator batch,
                                   @NotNull final QueryDef<Integer, Integer> query, final int key,
                                   @NotNull final LoadCounters counters) {
        final Outcome incremental = captureIncremental(counters, () -> snapshot.get(query, key));
        final Outcome expected = capture(() -> batch.get(query, key));
        assertThat(incremental)
                .as("value for %s(%s)", query.name(), key)
                .isEqualTo(expected);

        final Outcome incrementalTrace = captureIncremental(
                counters, () -> snapshot.accumulated(query, key, TRACE));
        final Outcome expectedTrace = capture(() -> batch.accumulated(query, key, TRACE));
        assertThat(incrementalTrace)
                .as("trace for %s(%s)", query.name(), key)
                .isEqualTo(expectedTrace);
        return incremental.failed() ? 1 : 0;
    }

    /**
     * Captures one incremental read while enabling only its loader counters.
     *
     * @param counters counters for the current commit interval
     * @param supplier the read operation
     * @return a comparable success or query-failure value
     */
    @NotNull
    private static Outcome captureIncremental(@NotNull final LoadCounters counters,
                                              @NotNull final Supplier<?> supplier) {
        activeLoadCounters = counters;
        try {
            return capture(supplier);
        } finally {
            activeLoadCounters = null;
        }
    }

    /**
     * Converts a successful read or provider failure to a comparison value.
     *
     * @param supplier the read operation
     * @return the comparable outcome
     */
    @NotNull
    private static Outcome capture(@NotNull final Supplier<?> supplier) {
        try {
            return new Outcome(supplier.get(), null, null);
        } catch (final QueryFailedException failure) {
            final Throwable cause = failure.getCause();
            return new Outcome(null, cause.getClass().getName(), cause.getMessage());
        }
    }

    /**
     * Verifies memo metadata and exact live-value accounting after all root reads complete.
     *
     * @param engine the incremental engine
     * @param revision the current revision
     * @param previousEvictions the previous cumulative eviction count
     */
    private static void assertMetadataAndStatistics(@NotNull final IncrementalQueryEngine engine,
                                                    final long revision, final long previousEvictions) {
        long live = 0L;
        for (final QueryDef<Integer, Integer> query : List.of(NODE, SHADOW)) {
            for (int key = 0; key < KEY_COUNT; key++) {
                final MemoInfo info = engine.inspect(query, key);
                if ("MEMO".equals(info.state()) || "EVICTED".equals(info.state())) {
                    assertThat(info.changedAt()).isLessThanOrEqualTo(info.verifiedAt());
                    assertThat(info.verifiedAt()).isLessThanOrEqualTo(revision);
                }
                if ("MEMO".equals(info.state())) {
                    live++;
                }
            }
        }
        assertThat(engine.statistics().liveMemos()).isEqualTo(live);
        assertThat(engine.statistics().evictions()).isGreaterThanOrEqualTo(previousEvictions);
    }

    /**
     * Builds one fresh batch evaluator from the script's current set pairs.
     *
     * @param values modeled direct values
     * @param edges modeled dependency masks
     * @param diskOverrides modeled loader overrides
     * @return a fresh evaluator sharing only the immutable definitions and external disk image
     */
    @NotNull
    private static QueryEvaluator freshBatch(@NotNull final Integer[] values, @NotNull final Integer[] edges,
                                             @NotNull final Integer[] diskOverrides) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        for (int key = 0; key < KEY_COUNT; key++) {
            if (values[key] != null) {
                builder.input(VALUE, key, values[key]);
            }
            if (edges[key] != null) {
                builder.input(EDGES, key, edges[key]);
            }
            if (diskOverrides[key] != null) {
                builder.input(DISK, key, diskOverrides[key]);
            }
        }
        return builder.build();
    }

    /**
     * Evaluates one acyclic dynamic node with sequential and fan-out dependency paths.
     *
     * @param context the active query context
     * @param key the node key
     * @return the wrapped integer sum
     */
    private static int evaluateNode(@NotNull final QueryContext context, final int key) {
        final Integer direct = context.inputOrNull(VALUE, key);
        final Integer diskValue;
        try {
            diskValue = context.inputOrNull(DISK, key % DISK_KEY_COUNT);
        } catch (final IllegalStateException failure) {
            if ((key & 1) == 0) {
                throw failure;
            }
            return evaluateChildren(context, key, key + (direct == null ? 0 : direct));
        }
        return evaluateChildren(
                context, key, key + (direct == null ? 0 : direct) + (diskValue == null ? 0 : diskValue));
    }

    /**
     * Adds dynamic children and records the final odd sum.
     *
     * @param context the active query context
     * @param key the node key
     * @param base the local input contribution
     * @return the wrapped total
     */
    private static int evaluateChildren(@NotNull final QueryContext context, final int key, final int base) {
        final Integer encodedMask = context.inputOrNull(EDGES, key);
        final int mask = encodedMask == null ? 0 : encodedMask;
        final ArrayList<Integer> children = new ArrayList<>();
        for (int child = key + 1; child < KEY_COUNT; child++) {
            if ((mask & 1 << child) != 0) {
                children.add(child);
            }
        }
        int sum = base;
        if (key >= 4) {
            for (final Integer value : context.forkAll(NODE, children)) {
                sum += value;
            }
        } else {
            for (final Integer child : children) {
                sum += context.get(NODE, child);
            }
        }
        if ((sum & 1) != 0) {
            context.accumulate(TRACE, "n" + key + ":" + sum);
        }
        return sum;
    }

    /**
     * Loads one external disk cell and records only incremental-engine calls.
     *
     * @param key the disk key
     * @return the value or {@code null} for a modeled absence
     * @throws IllegalStateException for the modeled failing cell
     */
    @Nullable
    private static Integer loadDisk(@NotNull final Integer key) {
        final LoadCounters counters = activeLoadCounters;
        if (counters != null) {
            counters.calls().incrementAndGet(key);
        }
        final int value = disk[key];
        if (value == DISK_FAILURE) {
            scriptLoaderFailures.incrementAndGet();
            if (counters != null) {
                counters.failures().incrementAndGet(key);
            }
            throw new IllegalStateException("disk " + key);
        }
        return value == DISK_ABSENCE ? null : value;
    }

    /**
     * Replaces one external cell by publishing a fresh disk image.
     *
     * @param key the external disk key
     * @param value the encoded external value
     */
    private static void replaceDiskCell(final int key, final int value) {
        final int[] next = disk.clone();
        next[key] = value;
        disk = next;
    }

    /**
     * Creates an all-absent external disk image.
     *
     * @return a fresh image with one cell per script key
     */
    @NotNull
    private static int[] emptyDisk() {
        final int[] result = new int[KEY_COUNT];
        Arrays.fill(result, DISK_ABSENCE);
        return result;
    }

    /**
     * Reads a bounded byte script from front to back without Jazzer driver state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteCursor {

        /**
         * Bounded script bytes.
         */
        @NotNull
        private final byte[] input;

        /**
         * Next unread offset.
         */
        private int index;

        /**
         * Creates a cursor over one already bounded script.
         *
         * @param input the script bytes
         */
        private ByteCursor(@NotNull final byte[] input) {
            this.input = input;
        }

        /**
         * Reports whether one byte remains.
         *
         * @return {@code true} when another byte can be read
         */
        private boolean hasRemaining() {
            return this.has(1);
        }

        /**
         * Reports whether a complete operand group remains.
         *
         * @param count required bytes
         * @return {@code true} when the group can be read
         */
        private boolean has(final int count) {
            return count <= this.input.length - this.index;
        }

        /**
         * Reads one unsigned byte and advances the cursor.
         *
         * @return the next value in {@code 0..255}
         * @throws IllegalStateException if no byte remains
         */
        private int nextUnsigned() {
            if (!this.hasRemaining()) {
                throw new IllegalStateException("script cursor exhausted");
            }
            return Byte.toUnsignedInt(this.input[this.index++]);
        }
    }

    /**
     * Stores one normalized pending writer operation.
     *
     * @param operation operation number; disk writes are normalized to reload
     * @param key structural key
     * @param value value or mask for set operations
     * @param durability durability ordinal for VALUE sets
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Edit(int operation, int key, int value, int durability) {
    }

    /**
     * Stores comparable success or provider-failure data.
     *
     * @param value successful value, or {@code null}
     * @param causeType failure cause class name, or {@code null}
     * @param causeMessage failure cause message, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@Nullable Object value, @Nullable String causeType, @Nullable String causeMessage) {

        /**
         * Reports whether the captured read failed.
         *
         * @return {@code true} when a failure cause was captured
         */
        private boolean failed() {
            return this.causeType != null;
        }
    }

    /**
     * Owns loader-call and loader-failure counts for one commit interval.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LoadCounters {

        /**
         * Calls indexed by external disk key.
         */
        @NotNull
        private final AtomicIntegerArray calls = new AtomicIntegerArray(KEY_COUNT);

        /**
         * Failures indexed by external disk key.
         */
        @NotNull
        private final AtomicIntegerArray failures = new AtomicIntegerArray(KEY_COUNT);

        /**
         * Creates empty counters.
         */
        private LoadCounters() {
        }

        /**
         * Returns per-key loader calls.
         *
         * @return mutable atomic counters confined to one replay
         */
        @NotNull
        private AtomicIntegerArray calls() {
            return this.calls;
        }

        /**
         * Returns per-key loader failures.
         *
         * @return mutable atomic counters confined to one replay
         */
        @NotNull
        private AtomicIntegerArray failures() {
            return this.failures;
        }
    }

    /**
     * Carries cumulative observations between commits without mutable local variables.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScriptProgress {

        /**
         * Latest cumulative eviction count.
         */
        private long evictions;

        /**
         * Number of memo-bearing query slots removed by age sweeping.
         */
        private int sweptMemoSlots;

        /**
         * Number of advancing commits that contained a reload.
         */
        private int reloadChanges;

        /**
         * Number of compared root reads that failed.
         */
        private int queryFailures;

        /**
         * Number of explicit and end-of-script commits.
         */
        private int commits;

        /**
         * Creates zeroed progress.
         */
        private ScriptProgress() {
        }

        /**
         * Incorporates one completed commit.
         *
         * @param observation the commit result
         */
        private void record(@NotNull final CommitObservation observation) {
            this.evictions = observation.evictions();
            this.sweptMemoSlots += observation.sweptMemoSlots();
            this.reloadChanges += observation.reloadChanges();
            this.queryFailures += observation.queryFailures();
            this.commits++;
        }
    }

    /**
     * Returns one commit's cumulative eviction count and new shape evidence.
     *
     * @param evictions cumulative engine evictions
     * @param sweptMemoSlots memo-bearing query slots removed by this sweep
     * @param reloadChanges one when a reload-bearing commit advanced
     * @param queryFailures failed root reads observed by this commit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CommitObservation(long evictions, int sweptMemoSlots, int reloadChanges, int queryFailures) {
    }

    /**
     * Reports the shapes reached by one complete script replay.
     *
     * @param evictions final cumulative eviction count
     * @param sweptMemoSlots memo-bearing slots removed by age sweeping
     * @param reloadChanges reload-bearing commits that advanced
     * @param queryFailures failed root reads
     * @param loaderFailures loader failures observed during the script
     * @param commits total commits including the end-of-script commit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScriptResult(long evictions, int sweptMemoSlots, int reloadChanges, int queryFailures,
                                int loaderFailures, int commits) {
    }
}
