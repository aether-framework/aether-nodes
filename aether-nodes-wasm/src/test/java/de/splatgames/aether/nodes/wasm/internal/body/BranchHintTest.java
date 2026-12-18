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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.internal.section.BranchHintSection;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies branch-hint placement, body offsets and module metadata layout.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BranchHintTest {

    @Test
    @DisplayName("matches wasm-tools for the documented branch-hint snippet")
    void matchesWasmToolsForSnippet() {
        final byte[] bytes = classify(WasmFeatures.wasm3(), true).bytes();

        assertThat(bytes).containsExactly(bytes(
                "00 61 73 6d 01 00 00 00 01 06 01 60 01 7f 01 7f "
                        + "03 02 01 00 07 0c 01 08 63 6c 61 73 73 69 66 79 00 00 "
                        + "00 20 19 6d 65 74 61 64 61 74 61 2e 63 6f 64 65 2e 62 72 61 6e 63 68 5f 68 69 6e 74 "
                        + "01 00 01 05 01 00 "
                        + "0a 10 01 0e 00 02 40 20 00 0d 00 41 01 0f 0b 41 02 0b"));
    }

    @Test
    @DisplayName("matches wasm-tools with memory global export data and two functions")
    void matchesWasmToolsForSeveralSections() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.memory("memory", new MemoryType(Limits.of(1)));
        module.global(
                "global",
                new GlobalType(NumType.I32, Mutability.CONST),
                init -> init.i32Const(0));
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of());
        final FuncHandle first = module.function(
                "first", type,
                code -> code.block(BlockType.empty(), block -> block.localGet(block.param(0))
                        .branchHint(true).brIf(block.breakLabel())));
        module.exportFunction("f", first);
        module.passiveData(new byte[]{'x'});
        module.function("second", type, code -> {
            code.newLocal(NumType.I32, "temporary");
            code.localGet(code.param(0)).branchHint(true).beginIf(BlockType.empty());
            code.end();
        });

        final byte[] bytes = module.build().bytes();

        assertThat(bytes).containsExactly(bytes(
                "00 61 73 6d 01 00 00 00 "
                        + "01 05 01 60 01 7f 00 03 03 02 00 00 05 03 01 00 01 "
                        + "06 06 01 7f 00 41 00 0b 07 05 01 01 66 00 00 "
                        + "00 25 19 6d 65 74 61 64 61 74 61 2e 63 6f 64 65 2e 62 72 61 6e 63 68 5f 68 69 6e 74 "
                        + "02 00 01 05 01 01 01 01 05 01 01 "
                        + "0a 15 02 09 00 02 40 20 00 0d 00 0b 0b 09 01 01 7f 20 00 04 40 0b 0b "
                        + "0b 04 01 01 01 78"));
    }

    @Test
    @DisplayName("checks hints but omits their section when branch hinting is disabled")
    void omitsSectionWithoutFeature() {
        final byte[] hinted = classify(WasmFeatures.wasm2(), true).bytes();
        final byte[] plain = classify(WasmFeatures.wasm2(), false).bytes();
        final byte[] expected = bytes(
                "00 61 73 6d 01 00 00 00 01 06 01 60 01 7f 01 7f "
                        + "03 02 01 00 07 0c 01 08 63 6c 61 73 73 69 66 79 00 00 "
                        + "0a 10 01 0e 00 02 40 20 00 0d 00 41 01 0f 0b 41 02 0b");

        assertAll(
                () -> assertThat(hinted).containsExactly(expected),
                () -> assertThat(hinted).containsExactly(plain));
    }

    @Test
    @DisplayName("writes no branch-hint section when no body records a hint")
    void writesNoSectionWithoutHints() {
        final byte[] bytes = classify(WasmFeatures.wasm3(), false).bytes();

        assertThat(sectionOrder(bytes)).doesNotContain(BranchHintSection.NAME);
    }

    @Test
    @DisplayName("places generated metadata after user customs and data count but before code")
    void placesSectionAfterUserCustomsBeforeCode() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", new MemoryType(Limits.of(1)));
        final DataHandle data = module.passiveData(new byte[]{1});
        module.customSection("user", CustomPlacement.AFTER_DATA_COUNT, new byte[]{0x55});
        module.function("f", FuncType.empty(), code -> {
            code.block(BlockType.empty(), block -> block.i32Const(0).branchHint(true)
                    .brIf(block.breakLabel()));
            code.i32Const(0).i32Const(0).i32Const(0).memoryInit(memory, data);
        });

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(sectionOrder(bytes)).containsSubsequence(
                        "12", "user", BranchHintSection.NAME, "10", "11"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("orders hinted deferred bodies by function index rather than encode order")
    void ordersFunctionsByIndex() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final DeferredFunction first = module.deferredFunction("first", FuncType.empty());
        final DeferredFunction second = module.deferredFunction("second", FuncType.empty());
        encodeHintedBranch(second, true);
        encodeHintedBranch(first, false);

        final byte[] payload = customPayload(module.build().bytes(), BranchHintSection.NAME);

        assertThat(hex(payload)).isEqualTo("0200010301000101030101");
    }

    @Test
    @DisplayName("counts imported functions in branch-hint function indices")
    void countsImportedFunctions() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.importFunction("env", "imported", FuncType.empty());
        module.function("defined", FuncType.empty(), code -> code.i32Const(1)
                .branchHint(false).brIf(functionLabel(code)));

        final byte[] payload = customPayload(module.build().bytes(), BranchHintSection.NAME);

        assertThat(hex(payload)).isEqualTo("010101030100");
    }

    @Test
    @DisplayName("rejects a hint before another instruction atomically and keeps it pending")
    void rejectsHintBeforeOtherInstruction() {
        final BodyEncoder scalar = encoder(FuncType.empty());
        scalar.i32Const(1);
        scalar.branchHint(true);
        final int offset = scalar.bodyOffset();

        assertThatThrownBy(() -> scalar.i32Const(2))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "branchHint() must be followed directly by br_if or if, but i32.const follows it",
                        "instruction i32.const");
        assertAll(
                () -> assertThat(scalar.bodyOffset()).isEqualTo(offset),
                () -> assertThat(scalar.stack()).containsExactly(NumType.I32));
        scalar.brIf(scalar.functionLabel());
        assertThat(scalar.finish().hints()).containsExactly(new EncodedBody.BranchHint(3, true));

        assertStructuredHintFailure("block", encoder -> encoder.beginBlock(BlockType.empty()));
        assertStructuredHintFailure(
                "block", encoder -> encoder.block(BlockType.empty(), CodeBuilder::nop));
        assertStructuredHintFailure(
                "try_table",
                encoder -> encoder.tryTable(BlockType.empty(), List.of(), CodeBuilder::nop));
    }

    @Test
    @DisplayName("rejects a second pending branch hint without replacing the first")
    void rejectsSecondPendingHint() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.i32Const(1);
        encoder.branchHint(false);

        assertThatThrownBy(() -> encoder.branchHint(true))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "branchHint() was called again before the pending hint reached a br_if or if");
        encoder.brIf(encoder.functionLabel());

        assertThat(encoder.finish().hints())
                .containsExactly(new EncodedBody.BranchHint(3, false));
    }

    @Test
    @DisplayName("rejects pending hints at callback and function-body ends")
    void rejectsPendingHintAtCallbackAndBodyEnd() {
        final BodyEncoder callback = encoder(FuncType.empty());
        assertThatThrownBy(() -> callback.block(
                        BlockType.empty(), block -> block.branchHint(true)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "branchHint() must be followed directly by br_if or if, but end follows it",
                        "instruction end");
        assertThatThrownBy(callback::nop)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unusable because the structured instruction");

        final BodyEncoder function = encoder(FuncType.empty());
        function.branchHint(false);
        assertThatThrownBy(function::finish)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "the body of function $f returned with a branch hint that no br_if or if follows",
                        "instruction end");
    }

    @Test
    @DisplayName("allows a source mark between a branch hint and its target")
    void allowsMarkBetweenHintAndBranch() {
        final Span span = Span.of(0, 3, 7);
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.i32Const(1);
        encoder.branchHint(true);
        encoder.mark(span);
        encoder.brIf(encoder.functionLabel());

        final EncodedBody body = encoder.finish();

        assertAll(
                () -> assertThat(body.marks()).containsExactly(new OffsetMark(3, span)),
                () -> assertThat(body.hints())
                        .containsExactly(new EncodedBody.BranchHint(3, true)));
    }

    @Test
    @DisplayName("records begin-form and callback-form hints at the if opcode")
    void recordsHintAtIfOpcode() {
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of());
        final BodyEncoder begin = encoder(type);
        final CodeBuilder beginCode = begin.builder();
        beginCode.newLocal(NumType.I32, "temporary");
        beginCode.localGet(beginCode.param(0)).branchHint(true).beginIf(BlockType.empty());
        beginCode.end();
        final EncodedBody beginBody = begin.finish();

        final AtomicBoolean callbackRan = new AtomicBoolean();
        final BodyEncoder callback = encoder(type);
        final CodeBuilder callbackCode = callback.builder();
        callbackCode.localGet(callbackCode.param(0)).branchHint(false).ifThenElse(
                BlockType.empty(), thenCode -> {
                    callbackRan.set(true);
                    thenCode.i32Const(1).branchHint(true).brIf(thenCode.breakLabel());
                }, null);
        final EncodedBody callbackBody = callback.finish();

        assertAll(
                () -> assertThat(beginBody.hints())
                        .containsExactly(new EncodedBody.BranchHint(5, true)),
                () -> assertThat(callbackRan).isTrue(),
                () -> assertThat(callbackBody.hints()).containsExactly(
                        new EncodedBody.BranchHint(3, false),
                        new EncodedBody.BranchHint(7, true)));
    }

    @Test
    @DisplayName("keeps function layouts and source lookup consistent after metadata insertion")
    void keepsLayoutConsistent() {
        final Span span = Span.of(0, 4, 8);
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("f", FuncType.empty(), code -> {
            code.i32Const(1);
            code.branchHint(true).mark(span).brIf(functionLabel(code));
        });

        final WasmBinary binary = module.build();
        final FunctionLayout layout = binary.functions().getFirst();
        final OffsetMark mark = layout.marks().getFirst();
        final byte[] bytes = binary.bytes();

        assertAll(
                () -> assertThat(binary.codeSectionPayloadStart()).isPositive(),
                () -> assertThat(Byte.toUnsignedInt(bytes[Math.toIntExact(layout.bodyStart() - 1)]))
                        .isEqualTo(layout.bodyEnd() - layout.bodyStart()),
                () -> assertThat(bytes[Math.toIntExact(layout.moduleOffset(mark))])
                        .isEqualTo((byte) 0x0D),
                () -> assertThat(binary.spanAt(layout.moduleOffset(mark))).isEqualTo(span),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("executes a module carrying branch-hint metadata")
    void executesHintedModule() {
        final byte[] bytes = classify(WasmFeatures.wasm3(), true).bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "classify", 0L)).containsExactly(1L),
                () -> assertThat(ChicoryOracle.run(bytes, "classify", 5L)).containsExactly(2L));
    }

    /**
     * Builds the documented classification function.
     *
     * @param features module feature profile
     * @param hinted whether to request the branch hint
     * @return complete binary
     */
    @NotNull
    private static WasmBinary classify(@NotNull final WasmFeatures features,
            final boolean hinted) {
        final WasmModuleBuilder module = WasmModuleBuilder.create(features);
        final FuncHandle classify = module.function(
                "classify",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> {
                    code.block(BlockType.empty(), rare -> {
                        rare.localGet(rare.param(0));
                        if (hinted) {
                            rare.branchHint(false);
                        }
                        rare.brIf(rare.breakLabel()).i32Const(1).returnValue();
                    });
                    code.i32Const(2);
                });
        module.exportFunction("classify", classify);
        return module.build();
    }

    /**
     * Encodes one empty-signature deferred body with a hinted branch.
     *
     * @param function deferred function
     * @param likely hint value
     */
    private static void encodeHintedBranch(@NotNull final DeferredFunction function,
            final boolean likely) {
        function.encode(code -> code.i32Const(1).branchHint(likely).brIf(functionLabel(code)));
    }

    /**
     * Verifies one structured opening is rejected without consuming the pending hint.
     *
     * @param instruction expected structured instruction name
     * @param opening attempted structured opening
     */
    private static void assertStructuredHintFailure(@NotNull final String instruction,
            @NotNull final java.util.function.Consumer<BodyEncoder> opening) {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.i32Const(1);
        encoder.branchHint(true);
        final int offset = encoder.bodyOffset();

        assertThatThrownBy(() -> opening.accept(encoder))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "branchHint() must be followed directly by br_if or if, but "
                                + instruction + " follows it",
                        "instruction " + instruction);
        assertThat(encoder.bodyOffset()).isEqualTo(offset);
        encoder.brIf(encoder.functionLabel());
        assertThat(encoder.finish().hints()).hasSize(1);
    }

    /**
     * Returns the function label exposed by a top-level view.
     *
     * @param code top-level code view
     * @return function label
     */
    @NotNull
    private static de.splatgames.aether.nodes.wasm.code.Label functionLabel(@NotNull final CodeBuilder code) {
        return ((BlockCodeBuilder) code).breakLabel();
    }

    /**
     * Creates an owner-thread-confined encoder with the selected signature.
     *
     * @param type function signature
     * @return empty encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final FuncType type) {
        return new BodyEncoder(new FakeBodyContext(WasmFeatures.wasm3()), 0, "f", type);
    }

    /**
     * Finds one named custom-section payload.
     *
     * @param module complete module bytes
     * @param wantedName custom-section name
     * @return bytes after the custom-section name
     */
    private static byte @NotNull [] customPayload(@NotNull final byte @NotNull [] module,
            @NotNull final String wantedName) {
        int offset = 8;
        while (offset < module.length) {
            final int id = Byte.toUnsignedInt(module[offset++]);
            final Leb size = readU32(module, offset);
            final int payloadStart = size.next();
            final int payloadEnd = payloadStart + size.value();
            if (id == 0) {
                final Leb nameSize = readU32(module, payloadStart);
                final int nameEnd = nameSize.next() + nameSize.value();
                final String name = new String(
                        module, nameSize.next(), nameSize.value(), StandardCharsets.UTF_8);
                if (name.equals(wantedName)) {
                    return Arrays.copyOfRange(module, nameEnd, payloadEnd);
                }
            }
            offset = payloadEnd;
        }
        throw new AssertionError("custom section " + wantedName + " is absent");
    }

    /**
     * Returns standard section identifiers and custom names in module order.
     *
     * @param module complete module bytes
     * @return immutable section labels
     */
    @NotNull
    private static List<String> sectionOrder(@NotNull final byte @NotNull [] module) {
        final List<String> order = new ArrayList<>();
        int offset = 8;
        while (offset < module.length) {
            final int id = Byte.toUnsignedInt(module[offset++]);
            final Leb size = readU32(module, offset);
            final int payloadStart = size.next();
            if (id == 0) {
                final Leb nameSize = readU32(module, payloadStart);
                order.add(new String(
                        module, nameSize.next(), nameSize.value(), StandardCharsets.UTF_8));
            } else {
                order.add(Integer.toString(id));
            }
            offset = payloadStart + size.value();
        }
        return List.copyOf(order);
    }

    /**
     * Reads one unsigned 32-bit LEB from test bytes.
     *
     * @param bytes source bytes
     * @param start first LEB byte
     * @return decoded value and first following offset
     */
    @NotNull
    private static Leb readU32(@NotNull final byte @NotNull [] bytes, final int start) {
        int result = 0;
        int shift = 0;
        int offset = start;
        while (true) {
            final int value = Byte.toUnsignedInt(bytes[offset++]);
            result |= (value & 0x7F) << shift;
            if ((value & 0x80) == 0) {
                return new Leb(result, offset);
            }
            shift += 7;
        }
    }

    /**
     * Parses whitespace-separated hexadecimal bytes.
     *
     * @param text hexadecimal bytes
     * @return parsed bytes
     */
    private static byte @NotNull [] bytes(@NotNull final String text) {
        return HexFormat.of().parseHex(text.replace(" ", ""));
    }

    /**
     * Renders bytes as lower-case hexadecimal text.
     *
     * @param bytes bytes to render
     * @return hexadecimal text
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * Carries a decoded unsigned LEB value and next offset.
     *
     * @param value decoded value
     * @param next first byte after the LEB
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Leb(int value, int next) {
    }
}
