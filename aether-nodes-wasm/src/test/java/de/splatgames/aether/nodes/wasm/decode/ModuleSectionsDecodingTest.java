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
import de.splatgames.aether.nodes.wasm.decode.module.DecodedData;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedImport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.decode.module.SegmentMode;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u64;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.vector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies imports, declarations, segments and binary module side conditions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleSectionsDecodingTest {

    @Test
    @DisplayName("imports of every external kind retain exactly one matching descriptor")
    void decodesEveryImportKind() {
        final byte[] imports = vector(
                concat(name("mod"), name("fun"), bytes(0, 0)),
                concat(name("mod"), name("table"), bytes(1, 0x70, 0, 1)),
                concat(name("mod"), name("memory"), bytes(2, 1, 2, 3)),
                concat(name("mod"), name("global"), bytes(3, 0x7F, 1)),
                concat(name("mod"), name("tag"), bytes(4, 0, 0)));
        final DecodedModule decoded = WasmReader.read(
                module(section(1, bytes(1, 0x60, 0, 0)), section(2, imports)),
                WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedImport function = decoded.imports().get(0);
        final DecodedImport table = decoded.imports().get(1);
        final DecodedImport memory = decoded.imports().get(2);
        final DecodedImport global = decoded.imports().get(3);
        final DecodedImport tag = decoded.imports().get(4);

        assertAll(
                () -> assertThat(decoded.imports()).hasSize(5),
                () -> assertThat(decoded.importCount(ExternKind.FUNC)).isOne(),
                () -> assertThat(decoded.importCount(ExternKind.TABLE)).isOne(),
                () -> assertThat(decoded.importCount(ExternKind.MEMORY)).isOne(),
                () -> assertThat(decoded.importCount(ExternKind.GLOBAL)).isOne(),
                () -> assertThat(decoded.importCount(ExternKind.TAG)).isOne(),
                () -> assertThat(function.module()).isEqualTo("mod"),
                () -> assertThat(function.name()).isEqualTo("fun"),
                () -> assertThat(function.kind()).isSameAs(ExternKind.FUNC),
                () -> assertThat(function.typeIndex()).isZero(),
                () -> assertThat(function.table()).isNull(),
                () -> assertThat(table.table().element().heapType()).isSameAs(AbsHeapType.FUNC),
                () -> assertThat(table.table().limits().min()).isOne(),
                () -> assertThat(memory.memory().limits().min()).isEqualTo(2),
                () -> assertThat(memory.memory().limits().max()).isEqualTo(3),
                () -> assertThat(global.global().type()).isSameAs(NumType.I32),
                () -> assertThat(global.global().mutability()).isSameAs(Mutability.VAR),
                () -> assertThat(tag.kind()).isSameAs(ExternKind.TAG),
                () -> assertThat(tag.typeIndex()).isZero());
    }

    @Test
    @DisplayName("defined sections retain declarations, expressions, exports and start index")
    void decodesDefinedSections() {
        final byte[] type = section(1, bytes(1, 0x60, 0, 0));
        final byte[] function = section(3, bytes(1, 0));
        final byte[] tables = section(4, vector(
                bytes(0x70, 0, 1),
                bytes(0x40, 0, 0x64, 0x70, 0, 1, 0xD2, 0, 0x0B)));
        final byte[] memories = section(5, vector(bytes(0, 1), bytes(4, 2)));
        final byte[] tags = section(13, bytes(1, 0, 0));
        final byte[] globals = section(6, bytes(1, 0x7F, 0, 0x41, 0x7F, 0x0B));
        final byte[] exports = section(7, vector(
                concat(name("f"), bytes(0, 0)),
                concat(name("t"), bytes(1, 1)),
                concat(name("m"), bytes(2, 1)),
                concat(name("g"), bytes(3, 0)),
                concat(name("e"), bytes(4, 0))));
        final byte[] start = section(8, bytes(0));
        final byte[] code = section(10, bytes(1, 2, 0, 0x0B));
        final DecodedModule decoded = WasmReader.read(
                module(type, function, tables, memories, tags, globals, exports, start, code),
                WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(decoded.functions()).hasSize(1),
                () -> assertThat(decoded.functions().getFirst().typeIndex()).isZero(),
                () -> assertThat(decoded.functions().getFirst().body().iterator().next().name()).isEqualTo("end"),
                () -> assertThat(decoded.tables()).hasSize(2),
                () -> assertThat(decoded.tables().get(0).init()).isNull(),
                () -> assertThat(decoded.tables().get(1).init()).isNotNull(),
                () -> assertThat(decoded.tables().get(1).init().iterator().next().name()).isEqualTo("ref.func"),
                () -> assertThat(decoded.memories()).hasSize(2),
                () -> assertThat(decoded.memories().get(0).type().limits().address()).isSameAs(AddressType.I32),
                () -> assertThat(decoded.memories().get(1).type().limits().address()).isSameAs(AddressType.I64),
                () -> assertThat(decoded.tags()).hasSize(1),
                () -> assertThat(decoded.tags().getFirst().typeIndex()).isZero(),
                () -> assertThat(decoded.globals()).hasSize(1),
                () -> assertThat(decoded.globals().getFirst().type().type()).isSameAs(NumType.I32),
                () -> assertThat(decoded.globals().getFirst().init().iterator().next().immediate(0)).isEqualTo(-1),
                () -> assertThat(decoded.exports()).extracting(DecodedExport::name)
                        .containsExactly("f", "t", "m", "g", "e"),
                () -> assertThat(decoded.startFunction()).isZero());
    }

    @Test
    @DisplayName("all eight element forms preserve mode, table, type and representation")
    void decodesEveryElementForm() {
        final byte[] offset = bytes(0x41, 0, 0x0B);
        final byte[] elements = section(9, vector(
                concat(bytes(0), offset, bytes(0)),
                bytes(1, 0, 0),
                concat(bytes(2, 2), offset, bytes(0, 0)),
                bytes(3, 0, 0),
                concat(bytes(4), offset, bytes(0)),
                bytes(5, 0x70, 0),
                concat(bytes(6, 2), offset, bytes(0x70, 0)),
                bytes(7, 0x70, 0)));
        final DecodedModule decoded = WasmReader.read(module(elements), WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(decoded.elements()).extracting(DecodedElement::flags)
                        .containsExactly(0, 1, 2, 3, 4, 5, 6, 7),
                () -> assertThat(decoded.elements()).extracting(DecodedElement::mode)
                        .containsExactly(
                                SegmentMode.ACTIVE, SegmentMode.PASSIVE, SegmentMode.ACTIVE, SegmentMode.DECLARATIVE,
                                SegmentMode.ACTIVE, SegmentMode.PASSIVE, SegmentMode.ACTIVE, SegmentMode.DECLARATIVE),
                () -> assertThat(decoded.elements().get(2).tableIndex()).isEqualTo(2),
                () -> assertThat(decoded.elements().get(6).tableIndex()).isEqualTo(2),
                () -> assertThat(decoded.elements().get(0).type().nullable()).isFalse(),
                () -> assertThat(decoded.elements().get(3).type().nullable()).isFalse(),
                () -> assertThat(decoded.elements().get(4).type().nullable()).isTrue(),
                () -> assertThat(decoded.elements().get(3).usesExpressions()).isFalse(),
                () -> assertThat(decoded.elements().get(4).usesExpressions()).isTrue(),
                () -> assertThat(decoded.elements()).allMatch(element -> element.itemCount() == 0));
    }

    @Test
    @DisplayName("all three data forms preserve payload offsets, bytes and optional memory indices")
    void decodesEveryDataForm() {
        final byte[] offsetZero = bytes(0x41, 0, 0x0B);
        final byte[] offsetOne = bytes(0x41, 1, 0x0B);
        final byte[] data = section(11, vector(
                concat(bytes(0), offsetZero, bytes(1, 0x61)),
                bytes(1, 2, 0x62, 0x63),
                concat(bytes(2, 2), offsetOne, bytes(0))));
        final DecodedModule decoded = WasmReader.read(
                module(section(12, bytes(3)), data), WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(decoded.dataCount()).isEqualTo(3),
                () -> assertThat(decoded.data()).extracting(DecodedData::flags).containsExactly(0, 1, 2),
                () -> assertThat(decoded.data()).extracting(DecodedData::mode)
                        .containsExactly(SegmentMode.ACTIVE, SegmentMode.PASSIVE, SegmentMode.ACTIVE),
                () -> assertThat(decoded.data().get(0).bytes()).containsExactly(0x61),
                () -> assertThat(decoded.data().get(1).bytes()).containsExactly(0x62, 0x63),
                () -> assertThat(decoded.data().get(2).bytes()).isEmpty(),
                () -> assertThat(decoded.data().get(2).memoryIndex()).isEqualTo(2),
                () -> assertThat(decoded.data().get(1).offsetExpression()).isNull(),
                () -> assertThat(decoded.data().get(0).payloadOffset()).isPositive());
    }

    @Test
    @DisplayName("function-code and data-count side conditions are malformed binary errors")
    void enforcesModuleSideConditions() {
        final byte[] type = section(1, bytes(1, 0x60, 0, 0));
        final DecodeResult tooFewBodies = WasmReader.read(
                module(type, section(3, bytes(2, 0, 0)), section(10, bytes(1, 2, 0, 0x0B))),
                WasmFeatures.wasm3());
        final DecodeResult absentCode = WasmReader.read(
                module(type, section(3, bytes(1, 0))), WasmFeatures.wasm3());
        final DecodeResult codeOnly = WasmReader.read(
                module(section(10, bytes(1, 2, 0, 0x0B))), WasmFeatures.wasm3());
        final DecodeResult wrongDataCount = WasmReader.read(
                module(section(12, bytes(2)), section(11, bytes(1, 1, 0))), WasmFeatures.wasm3());
        final DecodeResult dataCountWithoutData = WasmReader.read(
                module(section(12, bytes(1))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(tooFewBodies.findError().message())
                        .contains("2 declarations, 1 bodies"),
                () -> assertThat(absentCode.findError().message())
                        .contains("1 declarations, 0 bodies"),
                () -> assertThat(codeOnly.findError().message())
                        .contains("0 declarations, 1 bodies"),
                () -> assertThat(wrongDataCount.findError().message())
                        .contains("2 declared, 1 segments"),
                () -> assertThat(dataCountWithoutData.findError().message())
                        .contains("1 declared, 0 segments"));
    }

    @Test
    @DisplayName("kind, attribute, flag and limits bytes reject every out-of-grammar form")
    void rejectsMalformedSectionFields() {
        final DecodeResult importKind = WasmReader.read(
                module(section(2, concat(bytes(1), name(""), name(""), bytes(5)))), WasmFeatures.wasm3());
        final DecodeResult exportKind = WasmReader.read(
                module(section(7, concat(bytes(1), name(""), bytes(5, 0)))), WasmFeatures.wasm3());
        final DecodeResult tagAttribute = WasmReader.read(
                module(section(13, bytes(1, 1, 0))), WasmFeatures.wasm3());
        final DecodeResult limitsFlag = WasmReader.read(
                module(section(5, bytes(1, 2, 0))), WasmFeatures.wasm3());
        final DecodeResult elementFlag = WasmReader.read(
                module(section(9, bytes(1, 8))), WasmFeatures.wasm3());
        final DecodeResult elementKind = WasmReader.read(
                module(section(9, bytes(1, 1, 1, 0))), WasmFeatures.wasm3());
        final DecodeResult dataFlag = WasmReader.read(
                module(section(11, bytes(1, 3))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(importKind.findError().message()).contains("malformed import kind 0x05"),
                () -> assertThat(exportKind.findError().message()).contains("malformed export kind 0x05"),
                () -> assertThat(tagAttribute.findError().message()).contains("malformed tag attribute 0x01"),
                () -> assertThat(limitsFlag.findError().message()).contains("malformed limits flags 0x02"),
                () -> assertThat(elementFlag.findError().message()).contains("malformed element segment flags 8"),
                () -> assertThat(elementKind.findError().message()).contains("malformed element kind 0x01"),
                () -> assertThat(dataFlag.findError().message()).contains("malformed data segment flags 3"));
    }

    @Test
    @DisplayName("section-level features gate tags, memory64 and passive segments only where introduced")
    void enforcesSectionFeatureGates() {
        final DecodeResult tag = WasmReader.read(
                module(section(13, bytes(0))), WasmFeatures.wasm2());
        final DecodeResult memory64 = WasmReader.read(
                module(section(5, bytes(1, 4, 0))), WasmFeatures.wasm2());
        final DecodeResult passiveElement = WasmReader.read(
                module(section(9, bytes(1, 1, 0, 0))), WasmFeatures.wasm1());
        final DecodeResult passiveData = WasmReader.read(
                module(section(11, bytes(1, 1, 0))), WasmFeatures.wasm1());
        final DecodeResult dataCount = WasmReader.read(
                module(section(12, bytes(0))), WasmFeatures.wasm1());

        assertAll(
                () -> assertThat(tag.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(memory64.findError().message()).contains("64-bit memory limits", "MEMORY64"),
                () -> assertThat(passiveElement.findError().message()).contains("BULK_MEMORY"),
                () -> assertThat(passiveData.findError().message()).contains("BULK_MEMORY"),
                () -> assertThat(dataCount.isSuccess()).isTrue());
    }

    @Test
    @DisplayName("long-form references and expression element segments require their encoding features")
    void gatesProfileSpecificReferenceEncodings() {
        final DecodeResult longFormTable = WasmReader.read(
                module(section(4, bytes(1, 0x63, 0x70, 0, 0))), WasmFeatures.wasm1());
        final DecodeResult longFormGlobal = WasmReader.read(
                module(section(6, bytes(1, 0x63, 0x6F, 0, 0x0B))), WasmFeatures.wasm2());
        final DecodeResult expressionElements = WasmReader.read(
                module(section(9, bytes(1, 4, 0x0B, 0))), WasmFeatures.wasm1());

        assertAll(
                () -> assertThat(longFormTable.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(longFormTable.findError().message())
                        .contains("long-form reference type", "FUNCTION_REFERENCES"),
                () -> assertThat(longFormGlobal.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(longFormGlobal.findError().message())
                        .contains("long-form reference type", "FUNCTION_REFERENCES"),
                () -> assertThat(expressionElements.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(expressionElements.findError().message())
                        .contains("element segment flags 4", "REFERENCE_TYPES"));
    }

    @Test
    @DisplayName("limits consume raw u64 values for both address widths")
    void decodesUnsigned64BitLimits() {
        final byte[] i32 = concat(bytes(0), u64(-1L));
        final byte[] i64 = concat(bytes(4), u64(Long.MIN_VALUE));
        final DecodedModule decoded = WasmReader.read(
                module(section(5, vector(i32, i64))), WasmFeatures.wasm3()).moduleOrThrow();
        final DecodeResult tooLong = WasmReader.read(
                module(section(5, concat(bytes(1, 0), bytes(
                        0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0)))),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(decoded.memories().get(0).type().limits().min()).isEqualTo(-1L),
                () -> assertThat(decoded.memories().get(1).type().limits().min()).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(tooLong.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.MALFORMED_INTEGER));
    }
}
