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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies normalized instruction values and repeatable lazy expression iteration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodedInstructionTest {

    @Test
    @DisplayName("one-byte, prefixed, block, typed and enum-backed instruction metadata is normalized")
    void exposesNormalizedMetadata() {
        final DecodedInstruction block = first(bytes(0x02, 0x40, 0x0B, 0x0B));
        final DecodedInstruction constant = first(bytes(0x41, 5, 0x0B));
        final DecodedInstruction load = first(bytes(0x28, 2, 9, 0x0B));
        final DecodedInstruction numeric = first(bytes(0x6A, 0x0B));
        final DecodedInstruction vector = first(concat(bytes(0xFD, 12), new byte[16], bytes(0x0B)));
        final DecodedInstruction lane = first(bytes(0xFD, 21, 7, 0x0B));
        final DecodedInstruction reference = first(bytes(0xD0, 0x70, 0x0B));

        assertAll(
                () -> assertThat(block.prefix()).isZero(),
                () -> assertThat(block.code()).isEqualTo(2),
                () -> assertThat(block.blockType()).isEqualTo(BlockType.empty()),
                () -> assertThat(constant.name()).isEqualTo("i32.const"),
                () -> assertThat(constant.immediates()).containsExactly(5),
                () -> assertThat(constant.numericOp()).isNull(),
                () -> assertThat(load.memoryOp()).isSameAs(MemoryOp.I32_LOAD),
                () -> assertThat(load.immediates()).containsExactly(2, 0, 9),
                () -> assertThat(numeric.numericOp()).isSameAs(NumericOp.I32_ADD),
                () -> assertThat(vector.prefix()).isEqualTo(0xFD),
                () -> assertThat(vector.code()).isEqualTo(12),
                () -> assertThat(vector.simdOp()).isNull(),
                () -> assertThat(vector.immediates()).containsExactly(0, 0),
                () -> assertThat(lane.simdOp()).isSameAs(SimdOp.I8X16_EXTRACT_LANE_S),
                () -> assertThat(lane.immediates()).containsExactly(7),
                () -> assertThat(reference.types()).containsExactly(new RefType(true, AbsHeapType.FUNC)));
    }

    @Test
    @DisplayName("counted and multi-index layouts retain values in encoding order")
    void retainsImmediateLayoutOrder() {
        final DecodedInstruction branchTable = first(bytes(0x0E, 2, 3, 4, 5, 0x0B));
        final DecodedInstruction indirect = first(bytes(0x11, 6, 7, 0x0B));
        final DecodedInstruction field = first(bytes(0xFB, 2, 8, 9, 0x0B));
        final DecodedInstruction fixed = first(bytes(0xFB, 8, 10, 11, 0x0B));
        final DecodedInstruction copy = first(bytes(0xFB, 17, 12, 13, 0x0B));
        final DecodedInstruction cast = first(bytes(0xFB, 24, 3, 14, 0x70, 0x6F, 0x0B));
        final DecodedInstruction catches = first(bytes(
                0x1F, 0x40, 2,
                0, 15, 16,
                3, 17,
                0x0B, 0x0B));

        assertAll(
                () -> assertThat(branchTable.immediates()).containsExactly(3, 4, 5),
                () -> assertThat(indirect.immediates()).containsExactly(6, 7),
                () -> assertThat(field.immediates()).containsExactly(8, 9),
                () -> assertThat(fixed.immediates()).containsExactly(10, 11),
                () -> assertThat(copy.immediates()).containsExactly(12, 13),
                () -> assertThat(cast.immediates()).containsExactly(3, 14),
                () -> assertThat(cast.types()).extracting(type -> ((RefType) type).nullable())
                        .containsExactly(true, true),
                () -> assertThat(catches.immediates()).containsExactly(0, 15, 16, 3, -1, 17));
    }

    @Test
    @DisplayName("offsets increase strictly and the final end occupies expression end minus one")
    void preservesInstructionOffsetsAndLengths() {
        final DecodedExpression expression = WasmReader.read(
                functionModule(bytes(0x01, 0x41, 5, 0xFC, 0, 0x0B)), WasmFeatures.wasm3())
                .moduleOrThrow().functions().getFirst().body();
        final List<DecodedInstruction> instructions = materialize(expression);

        assertAll(
                () -> assertThat(instructions).extracting(DecodedInstruction::name)
                        .containsExactly("nop", "i32.const", "i32.trunc_sat_f32_s", "end"),
                () -> assertThat(instructions).extracting(DecodedInstruction::length)
                        .containsExactly(1, 2, 2, 1),
                () -> assertThat(instructions.get(0).offset()).isEqualTo(expression.offset()),
                () -> assertThat(instructions.get(1).offset()).isGreaterThan(instructions.get(0).offset()),
                () -> assertThat(instructions.get(2).offset()).isGreaterThan(instructions.get(1).offset()),
                () -> assertThat(instructions.getLast().offset()).isEqualTo(expression.end() - 1),
                () -> assertThat(expression.instructionCount()).isEqualTo(instructions.size()));
    }

    @Test
    @DisplayName("immediate arrays are copied and indexed access rejects both sides")
    void protectsImmediateStorage() {
        final DecodedInstruction instruction = first(bytes(0x0E, 2, 3, 4, 5, 0x0B));
        final long[] copy = instruction.immediates();
        copy[0] = 99;

        assertAll(
                () -> assertThat(instruction.immediateCount()).isEqualTo(3),
                () -> assertThat(instruction.immediate(0)).isEqualTo(3),
                () -> assertThat(instruction.immediates()).containsExactly(3, 4, 5),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> instruction.immediate(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> instruction.immediate(3)));
    }

    @Test
    @DisplayName("independent iterators are repeatable and eight threads observe identical instruction sequences")
    void iteratesRepeatablyAndConcurrently() throws InterruptedException {
        final ByteArrayOutputStream expressionBytes = new ByteArrayOutputStream();
        for (int index = 0; index < 100; index++) {
            expressionBytes.write(0x01);
        }
        expressionBytes.write(0x0B);
        final DecodedExpression expression = WasmReader.read(
                functionModule(expressionBytes.toByteArray()), WasmFeatures.wasm3())
                .moduleOrThrow().functions().getFirst().body();
        final List<String> expected = names(expression);
        final ConcurrentLinkedQueue<List<String>> results = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final CountDownLatch done = new CountDownLatch(8);
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            final Thread thread = Thread.ofPlatform().name("wasm-decoder-iterator-" + index).unstarted(() -> {
                try {
                    results.add(names(expression));
                } catch (final Throwable failure) {
                    failures.add(failure);
                } finally {
                    done.countDown();
                }
            });
            threads.add(thread);
            thread.start();
        }

        final boolean completed = done.await(60, TimeUnit.SECONDS);
        for (final Thread thread : threads) {
            thread.join(10);
        }

        assertAll(
                () -> assertThat(completed).as("all iterator threads completed within two seconds").isTrue(),
                () -> assertThat(threads).allMatch(thread -> !thread.isAlive()),
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(results).hasSize(8).allSatisfy(result -> assertThat(result).isEqualTo(expected)),
                () -> assertThat(names(expression)).isEqualTo(expected),
                () -> assertThatThrownBy(() -> expression.iterator().remove())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("concurrent indexed-type iteration preserves shared type-table caches")
    void iteratesIndexedTypesConcurrentlyWithoutMutatingTypeCaches() throws InterruptedException {
        final DecodedModule module = WasmReader.read(functionModule(bytes(
                0x02, 12, 0x0B,
                0x02, 0x63, 12, 0x0B,
                0xD0, 7,
                0xFB, 20, 9,
                0x1C, 1, 0x64, 2,
                0x0B)), WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedExpression expression = module.functions().getFirst().body();
        final List<String> expected = names(expression);
        final int[] before = module.typeTableCacheSizes();
        final ConcurrentLinkedQueue<List<String>> results = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final CountDownLatch done = new CountDownLatch(8);
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            final Thread thread = Thread.ofPlatform().name("wasm-decoder-indexed-iterator-" + index).unstarted(() -> {
                try {
                    results.add(names(expression));
                } catch (final Throwable failure) {
                    failures.add(failure);
                } finally {
                    done.countDown();
                }
            });
            threads.add(thread);
            thread.start();
        }

        final boolean completed = done.await(60, TimeUnit.SECONDS);
        for (final Thread thread : threads) {
            thread.join(60_000);
        }

        assertAll(
                () -> assertThat(completed).as("all indexed iterator threads completed within one minute").isTrue(),
                () -> assertThat(threads).allMatch(thread -> !thread.isAlive()),
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(results).hasSize(8).allSatisfy(result -> assertThat(result).isEqualTo(expected)),
                () -> assertThat(module.typeTableCacheSizes()).containsExactly(before),
                () -> assertThat(names(expression)).isEqualTo(expected),
                () -> assertThat(module.typeTableCacheSizes()).containsExactly(before));
    }

    @Test
    @DisplayName("large branch tables retain a bounded disassembly string")
    void boundsInstructionToString() {
        final ByteArrayOutputStream expression = new ByteArrayOutputStream();
        expression.write(0x0E);
        expression.writeBytes(u32(1_000));
        for (int index = 0; index <= 1_000; index++) {
            expression.writeBytes(u32(index));
        }
        expression.write(0x0B);
        final DecodedInstruction table = first(expression.toByteArray());
        final DecodedInstruction constant = first(bytes(0x41, 5, 0x0B));

        assertAll(
                () -> assertThat(table.immediateCount()).isEqualTo(1_001),
                () -> assertThat(table.toString()).hasSizeLessThanOrEqualTo(256).endsWith("..."),
                () -> assertThat(constant.toString()).matches("@0x[0-9a-f]+ i32\\.const 5"));
    }

    /**
     * Decodes the first instruction from one complete expression.
     *
     * @param expression instructions including the final end
     * @return the first decoded instruction
     */
    @NotNull
    private static DecodedInstruction first(@NotNull final byte @NotNull [] expression) {
        return WasmReader.read(functionModule(expression), WasmFeatures.wasm3())
                .moduleOrThrow().functions().getFirst().body().iterator().next();
    }

    /**
     * Materializes one checked expression for literal assertions.
     *
     * @param expression the immutable lazy expression
     * @return instructions in byte order
     */
    @NotNull
    private static List<DecodedInstruction> materialize(@NotNull final DecodedExpression expression) {
        final List<DecodedInstruction> result = new ArrayList<>();
        expression.forEach(result::add);
        return List.copyOf(result);
    }

    /**
     * Materializes canonical instruction names from one checked expression.
     *
     * @param expression the immutable lazy expression
     * @return names in byte order
     */
    @NotNull
    private static List<String> names(@NotNull final DecodedExpression expression) {
        return materialize(expression).stream().map(DecodedInstruction::name).toList();
    }
}
