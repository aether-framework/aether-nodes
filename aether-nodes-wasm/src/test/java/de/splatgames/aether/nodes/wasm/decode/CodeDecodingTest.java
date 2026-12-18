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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies function locals, expression framing, instruction immediates and instruction feature gates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeDecodingTest {

    @Test
    @DisplayName("local groups retain counts without expansion and enforce grammar before configured limits")
    void decodesAndLimitsLocalGroups() {
        final byte[] maxLocals = concat(bytes(1), u32(0xFFFF_FFFFL), bytes(0x7F, 0x0B));
        final DecodedModule maximum = WasmReader.read(
                functionBodyModule(maxLocals),
                WasmFeatures.wasm3(),
                DecodeLimits.defaults().withMaxFunctionLocals(0xFFFF_FFFFL),
                de.splatgames.aether.nodes.control.Cancellation.NONE).moduleOrThrow();
        final DecodeResult defaultLimit = WasmReader.read(functionBodyModule(maxLocals), WasmFeatures.wasm3());
        final DecodeResult overflow = WasmReader.read(
                functionBodyModule(concat(
                        bytes(2), u32(0xFFFF_FFFFL), bytes(0x7F), u32(2), bytes(0x7E, 0x0B))),
                WasmFeatures.wasm3());
        final DecodeLimits three = DecodeLimits.defaults().withMaxFunctionLocals(3);
        final DecodeResult exact = WasmReader.read(
                functionBodyModule(bytes(1, 3, 0x7F, 0x0B)), WasmFeatures.wasm3(), three,
                de.splatgames.aether.nodes.control.Cancellation.NONE);
        final DecodeResult oneOver = WasmReader.read(
                functionBodyModule(bytes(1, 4, 0x7F, 0x0B)), WasmFeatures.wasm3(), three,
                de.splatgames.aether.nodes.control.Cancellation.NONE);

        assertAll(
                () -> assertThat(maximum.functions().getFirst().localCount()).isEqualTo(4_294_967_295L),
                () -> assertThat(maximum.functions().getFirst().localGroups())
                        .containsExactly(new DecodedFunction.LocalGroup(4_294_967_295L, NumType.I32)),
                () -> assertThat(defaultLimit.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.DECODE_LIMIT_EXCEEDED),
                () -> assertThat(overflow.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.MALFORMED_MODULE),
                () -> assertThat(overflow.findError().message()).contains("too many locals: 4294967297 declared"),
                () -> assertThat(exact.isSuccess()).isTrue(),
                () -> assertThat(oneOver.findError().message())
                        .contains("number of locals in a function (4)", "configured limit of 3"));
    }

    @Test
    @DisplayName("code entry sizes and final end delimiters reject every incomplete or trailing body")
    void checksCodeEntryBoundaries() {
        final DecodeResult emptyBody = WasmReader.read(functionBodyModule(bytes()), WasmFeatures.wasm3());
        final DecodeResult missingEnd = WasmReader.read(functionBodyModule(bytes(0)), WasmFeatures.wasm3());
        final DecodeResult trailing = WasmReader.read(functionBodyModule(bytes(0, 0x0B, 1)), WasmFeatures.wasm3());
        final byte[] type = section(1, bytes(1, 0x60, 0, 0));
        final byte[] function = section(3, bytes(1, 0));
        final DecodeResult oversized = WasmReader.read(
                module(type, function, section(10, bytes(1, 10, 0, 0x0B))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(emptyBody.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH),
                () -> assertThat(missingEnd.findError().message()).contains("ends before its final end"),
                () -> assertThat(trailing.findError().message())
                        .contains("unexpected bytes after the final end of code entry 0"),
                () -> assertThat(oversized.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH));
    }

    @Test
    @DisplayName("else belongs to one enclosing if and end closes frames iteratively")
    void checksElseAndEndPlacement() {
        final DecodeResult topLevel = WasmReader.read(functionModule(bytes(0x05, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult insideBlock = WasmReader.read(
                functionModule(bytes(0x02, 0x40, 0x05, 0x0B, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult repeated = WasmReader.read(
                functionModule(bytes(0x04, 0x40, 0x05, 0x05, 0x0B, 0x0B)), WasmFeatures.wasm3());
        final DecodedExpression valid = WasmReader.read(
                functionModule(bytes(0x04, 0x40, 0x05, 0x0B, 0x0B)), WasmFeatures.wasm3())
                .moduleOrThrow().functions().getFirst().body();

        assertAll(
                () -> assertThat(topLevel.findError().message()).contains("else without an enclosing if"),
                () -> assertThat(insideBlock.findError().message()).contains("else without an enclosing if"),
                () -> assertThat(repeated.findError().message()).contains("second else in one if"),
                () -> assertThat(valid.instructionCount()).isEqualTo(4),
                () -> assertThat(valid).extracting(DecodedInstruction::name)
                        .containsExactly("if", "else", "end", "end"));
    }

    @Test
    @DisplayName("configured and default control-depth boundaries accept exactly the limit")
    void enforcesControlDepthIteratively() {
        final DecodeLimits sixtyFour = DecodeLimits.defaults().withMaxControlDepth(64);
        final DecodeResult exact = WasmReader.read(
                functionModule(nestedBlocks(64)), WasmFeatures.wasm3(), sixtyFour,
                de.splatgames.aether.nodes.control.Cancellation.NONE);
        final DecodeResult oneOver = WasmReader.read(
                functionModule(nestedBlocks(65)), WasmFeatures.wasm3(), sixtyFour,
                de.splatgames.aether.nodes.control.Cancellation.NONE);
        final DecodeResult defaultExact = WasmReader.read(
                functionModule(nestedBlocks(65_536)), WasmFeatures.wasm3());
        final DecodeResult defaultOver = WasmReader.read(
                functionModule(nestedBlocks(65_537)), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(exact.isSuccess()).isTrue(),
                () -> assertThat(oneOver.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.DECODE_LIMIT_EXCEEDED),
                () -> assertThat(oneOver.findError().message()).contains("control nesting depth (65)"),
                () -> assertThat(defaultExact.isSuccess()).isTrue(),
                () -> assertThat(defaultOver.findError().message()).contains("control nesting depth (65537)"));
    }

    @Test
    @DisplayName("all five legacy exception opcodes use AN0763 and unassigned opcodes use AN0750")
    void distinguishesLegacyAndIllegalOpcodes() {
        final int[] legacy = {0x06, 0x07, 0x09, 0x18, 0x19};
        final String[] names = {"try", "catch", "rethrow", "delegate", "catch_all"};
        for (int index = 0; index < legacy.length; index++) {
            final DecodeResult result = WasmReader.read(
                    functionModule(bytes(legacy[index], 0x0B)), WasmFeatures.wasm3());
            assertThat(result.findError().code()).as(names[index]).isEqualTo(WasmCodes.LEGACY_EXCEPTION_OPCODE);
            assertThat(result.findError().message()).as(names[index]).contains(names[index]);
        }
        final DecodeResult oneByte = WasmReader.read(functionModule(bytes(0x27, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult threads = WasmReader.read(functionModule(bytes(0xFE, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult misc = WasmReader.read(functionModule(bytes(0xFC, 18, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult gc = WasmReader.read(functionModule(bytes(0xFB, 31, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult simd = WasmReader.read(functionModule(bytes(0xFD, 0x9A, 1, 0x0B)), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(oneByte.findError().message()).contains("illegal opcode 0x27"),
                () -> assertThat(threads.findError().message()).contains("illegal opcode 0xfe"),
                () -> assertThat(misc.findError().message()).contains("illegal opcode 0xfc 18"),
                () -> assertThat(gc.findError().message()).contains("illegal opcode 0xfb 31"),
                () -> assertThat(simd.findError().message()).contains("illegal opcode 0xfd 154"));
    }

    @Test
    @DisplayName("padded prefixed opcodes decode and re-encode minimally")
    void canonicalizesPrefixedSubopcode() {
        final byte[] input = functionModule(bytes(0xFC, 0x80, 0, 0x0B));
        final DecodedModule decoded = WasmReader.read(input, WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedInstruction instruction = decoded.functions().getFirst().body().iterator().next();

        assertAll(
                () -> assertThat(instruction.name()).isEqualTo("i32.trunc_sat_f32_s"),
                () -> assertThat(instruction.code()).isZero(),
                () -> assertThat(decoded.encode().length).isEqualTo(input.length - 1),
                () -> assertThat(WasmReader.read(decoded.encode(), WasmFeatures.wasm3()).isSuccess()).isTrue());
    }

    @Test
    @DisplayName("memory arguments normalize flags, memory index and unsigned offset")
    void decodesMemoryArguments() {
        final byte[] maxOffset = bytes(
                0x28, 0x42, 0,
                0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 1,
                0x0B);
        final DecodedModule decoded = WasmReader.read(functionModule(maxOffset), WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedInstruction load = decoded.functions().getFirst().body().iterator().next();
        final DecodeResult gated = WasmReader.read(functionModule(maxOffset), WasmFeatures.wasm2());
        final DecodeResult badFlags = WasmReader.read(
                functionModule(bytes(0x28, 0x80, 1, 0, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult badOffset = WasmReader.read(functionModule(bytes(
                0x28, 0,
                0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 2,
                0x0B)), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(load.immediates()).containsExactly(2, 0, -1),
                () -> assertThat(gated.findError().message()).contains("MULTI_MEMORY"),
                () -> assertThat(badFlags.findError().message()).contains("malformed memory argument flags 128"),
                () -> assertThat(badOffset.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.MALFORMED_INTEGER),
                () -> assertThat(decoded.encode().length).isEqualTo(functionModule(bytes(
                        0x28, 2,
                        0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 1,
                        0x0B)).length));
    }

    @Test
    @DisplayName("call-indirect table indices and return-call-ref indices retain their immediates")
    void decodesCallIndices() {
        final byte[] overlong = functionModule(bytes(0x11, 0, 0x80, 0, 0x0B));
        final DecodedInstruction indirect = firstInstruction(
                WasmReader.read(overlong, WasmFeatures.wasm3()).moduleOrThrow());
        final DecodeResult wasm1Overlong = WasmReader.read(overlong, WasmFeatures.wasm1());
        final DecodeResult wasm1NonZero = WasmReader.read(
                functionModule(bytes(0x11, 0, 1, 0x0B)), WasmFeatures.wasm1());
        final DecodedModule returned = WasmReader.read(
                functionModule(bytes(0x15, 7, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow();
        final List<DecodedInstruction> returnedInstructions = instructions(returned);

        assertAll(
                () -> assertThat(indirect.immediates()).containsExactly(0, 0),
                () -> assertThat(wasm1Overlong.findError().message()).contains("CALL_INDIRECT_OVERLONG"),
                () -> assertThat(wasm1NonZero.findError().message()).contains("CALL_INDIRECT_OVERLONG"),
                () -> assertThat(returnedInstructions).extracting(DecodedInstruction::name)
                        .containsExactly("return_call_ref", "end"),
                () -> assertThat(returnedInstructions.getFirst().immediates()).containsExactly(7),
                () -> assertThat(WasmReader.read(returned.encode(), WasmFeatures.wasm3()).isSuccess()).isTrue());
    }

    @Test
    @DisplayName("block types distinguish empty, value, reference and indexed forms")
    void decodesBlockTypes() {
        final DecodedInstruction empty = firstInstruction(WasmReader.read(
                functionModule(bytes(0x02, 0x40, 0x0B, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodedInstruction scalar = firstInstruction(WasmReader.read(
                functionModule(bytes(0x02, 0x7F, 0x0B, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodedInstruction reference = firstInstruction(WasmReader.read(
                functionModule(bytes(0x02, 0x70, 0x0B, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodedModule indexedModule = WasmReader.read(
                functionModule(concat(bytes(0x02), u32(0xFFFF_FFFFL), bytes(0x0B, 0x0B))),
                WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedInstruction indexed = firstInstruction(indexedModule);
        final DecodeResult malformed = WasmReader.read(
                functionModule(bytes(0x02, 0x60, 0x0B, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult unusedBits = WasmReader.read(
                functionModule(bytes(0x02, 0x80, 0x80, 0x80, 0x80, 0x10, 0x0B, 0x0B)),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(empty.blockType()).isEqualTo(BlockType.empty()),
                () -> assertThat(scalar.blockType()).isEqualTo(BlockType.of(NumType.I32)),
                () -> assertThat(((BlockType.Single) reference.blockType()).type())
                        .isEqualTo(new RefType(true, AbsHeapType.FUNC)),
                () -> assertThat(indexedModule.typeIndex(((BlockType.Typed) indexed.blockType()).type()))
                        .isEqualTo(4_294_967_295L),
                () -> assertThat(malformed.findError().message()).contains("malformed block type 0x60"),
                () -> assertThat(unusedBits.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.MALFORMED_INTEGER));
    }

    @Test
    @DisplayName("heap types and cast flags enforce their binary forms and features")
    void decodesHeapTypesAndCasts() {
        final DecodedInstruction nullable = firstInstruction(WasmReader.read(
                functionModule(bytes(0xD0, 0x70, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodeResult gcGate = WasmReader.read(
                functionModule(bytes(0xD0, 0x6E, 0x0B)), WasmFeatures.wasm2());
        final DecodeResult malformedHeap = WasmReader.read(
                functionModule(bytes(0xD0, 0x60, 0x0B)), WasmFeatures.wasm3());
        final DecodeResult indexedGate = WasmReader.read(
                functionModule(bytes(0xD0, 5, 0x0B)), WasmFeatures.wasm2());
        final DecodeResult badCast = WasmReader.read(
                functionModule(bytes(0xFB, 24, 4, 0, 0x70, 0x70, 0x0B)), WasmFeatures.wasm3());
        final DecodedInstruction cast = firstInstruction(WasmReader.read(
                functionModule(bytes(0xFB, 24, 3, 2, 0x70, 0x6F, 0x0B)), WasmFeatures.wasm3())
                .moduleOrThrow());

        assertAll(
                () -> assertThat(nullable.types()).containsExactly(new RefType(true, AbsHeapType.FUNC)),
                () -> assertThat(gcGate.findError().message()).contains("GC"),
                () -> assertThat(malformedHeap.findError().message()).contains("malformed heap type 0x60"),
                () -> assertThat(indexedGate.findError().message()).contains("FUNCTION_REFERENCES"),
                () -> assertThat(badCast.findError().message()).contains("malformed cast flags 0x04"),
                () -> assertThat(cast.immediates()).containsExactly(3, 2),
                () -> assertThat(cast.types()).extracting(type -> ((RefType) type).nullable())
                        .containsExactly(true, true));
    }

    @Test
    @DisplayName("counted branch and typed-select immediates retain literal order without validation arity")
    void decodesCountedInstructionImmediates() {
        final DecodedInstruction table = firstInstruction(WasmReader.read(
                functionModule(bytes(0x0E, 3, 4, 5, 6, 7, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodedInstruction emptySelect = firstInstruction(WasmReader.read(
                functionModule(bytes(0x1C, 0, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodedInstruction twoSelect = firstInstruction(WasmReader.read(
                functionModule(bytes(0x1C, 2, 0x7F, 0x7E, 0x0B)), WasmFeatures.wasm3()).moduleOrThrow());
        final DecodeResult bomb = WasmReader.read(
                functionModule(concat(bytes(0x0E), u32(0xFFFF_FFFFL), bytes(0x0B))),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(table.immediates()).containsExactly(4, 5, 6, 7),
                () -> assertThat(emptySelect.types()).isEmpty(),
                () -> assertThat(twoSelect.types()).containsExactly(NumType.I32, NumType.I64),
                () -> assertThat(bomb.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH));
    }

    @Test
    @DisplayName("integer, floating-point and vector constants preserve exact raw bits")
    void decodesConstantBits() {
        final byte[] vector = bytes(
                0, 1, 2, 3, 4, 5, 6, 7,
                8, 9, 10, 11, 12, 13, 14, 15);
        final DecodedModule decoded = WasmReader.read(functionModule(concat(
                bytes(0x41, 0x80, 0x80, 0x80, 0x80, 0x78),
                bytes(0x43, 0x01, 0x00, 0x80, 0x7F),
                bytes(0xFD, 12), vector,
                bytes(0x0B))), WasmFeatures.wasm3()).moduleOrThrow();
        final List<DecodedInstruction> body = instructions(decoded);
        final DecodeResult malformedI32 = WasmReader.read(
                functionModule(bytes(0x41, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F, 0x0B)),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(body.get(0).immediates()).containsExactly(Integer.MIN_VALUE),
                () -> assertThat(body.get(1).immediates()).containsExactly(0x7F80_0001L),
                () -> assertThat(body.get(2).immediates())
                        .containsExactly(0x0706_0504_0302_0100L, 0x0F0E_0D0C_0B0A_0908L),
                () -> assertThat(malformedI32.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.MALFORMED_INTEGER),
                () -> assertThat(decoded.encode()).containsExactly(functionModule(concat(
                        bytes(0x41, 0x80, 0x80, 0x80, 0x80, 0x78),
                        bytes(0x43, 0x01, 0x00, 0x80, 0x7F),
                        bytes(0xFD, 12), vector,
                        bytes(0x0B)))));
    }

    /**
     * Wraps an exact locals-vector-plus-expression body in one defined function.
     *
     * @param body code-entry bytes beginning with the locals vector
     * @return a complete module
     */
    private static byte @NotNull [] functionBodyModule(@NotNull final byte @NotNull [] body) {
        final byte[] type = section(1, bytes(1, 0x60, 0, 0));
        final byte[] function = section(3, bytes(1, 0));
        final byte[] code = section(10, concat(bytes(1), u32(body.length), body));
        return module(type, function, code);
    }

    /**
     * Builds one expression with the requested number of nested empty blocks.
     *
     * @param depth the non-negative block depth
     * @return instructions including every closing end and the expression end
     */
    private static byte @NotNull [] nestedBlocks(final int depth) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(depth * 3 + 1);
        for (int index = 0; index < depth; index++) {
            bytes.write(0x02);
            bytes.write(0x40);
        }
        for (int index = 0; index <= depth; index++) {
            bytes.write(0x0B);
        }
        return bytes.toByteArray();
    }

    /**
     * Returns the first instruction of the only defined function.
     *
     * @param module the decoded one-function module
     * @return the first lazy instruction value
     */
    @NotNull
    private static DecodedInstruction firstInstruction(@NotNull final DecodedModule module) {
        return module.functions().getFirst().body().iterator().next();
    }

    /**
     * Materializes the only function body for literal test assertions.
     *
     * @param module the decoded one-function module
     * @return instructions including the final end
     */
    @NotNull
    private static List<DecodedInstruction> instructions(@NotNull final DecodedModule module) {
        final java.util.ArrayList<DecodedInstruction> result = new java.util.ArrayList<>();
        module.functions().getFirst().body().forEach(result::add);
        return List.copyOf(result);
    }
}
