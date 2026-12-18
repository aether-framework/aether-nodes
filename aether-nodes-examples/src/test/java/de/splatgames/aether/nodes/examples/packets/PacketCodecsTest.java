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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.jvm.trace.GuestTraceTranslator;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.pipeline.PipelineResult;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.constant.ClassDesc;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Resolved;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies packet leaf flattening and all three runtime reader delivery patterns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PacketCodecsTest {

    /**
     * Shared nested layout used by reader agreement and failure mapping.
     */
    @NotNull
    private static final String CODEC_SOURCE = """
            struct Position { i32 x; i32 y; i32 z; }
            packet Handshake = 0 { i32 protocol; u16 port; Position spawn; u8 flags; i64 time; }
            """;

    @Test
    @DisplayName("interpreter, trampoline and emitted reader agree on nested signed and unsigned leaves")
    void allReadersAgree() {
        final Fixture fixture = fixture(CODEC_SOURCE);
        final Layout root = fixture.layout("Handshake");
        final List<PacketCodecs.Leaf> leaves = PacketCodecs.leaves(fixture.resolved(), root);
        final GuestTraceTranslator traces = GuestTraceTranslator.create();
        final List<PacketReader> readers = readers(leaves, traces, "generated.packets.AgreementReader");
        final ByteBuffer buffer = codecBuffer();
        final long[] expected = {767L, 65535L, 1L, -2L, 3L, 128L, Long.MIN_VALUE};

        assertAll(
                () -> assertEquals(
                        List.of("0:i32", "4:u16", "6:i32", "10:i32", "14:i32", "18:u8", "19:i64"),
                        leaves.stream().map(leaf -> leaf.offset() + ":" + leaf.type()).toList()),
                () -> assertArrayEquals(expected, readers.get(0).read(buffer, 4)),
                () -> assertArrayEquals(expected, readers.get(1).read(buffer, 4)),
                () -> assertArrayEquals(expected, readers.get(2).read(buffer, 4)),
                () -> assertEquals(0, buffer.position()));
    }

    @Test
    @DisplayName("an emitted reader maps a short buffer failure to the primitive field being read")
    void mapsFailureToField() {
        final Fixture fixture = fixture(CODEC_SOURCE);
        final List<PacketCodecs.Leaf> leaves = PacketCodecs.leaves(
                fixture.resolved(), fixture.layout("Handshake"));
        final GuestTraceTranslator traces = GuestTraceTranslator.create();
        final PacketReader interpreted = PacketCodecs.interpreter(leaves);
        final PacketReader trampoline = PacketCodecs.trampoline(leaves);
        final PacketReader compiled = PacketCodecs.compiled(
                ClassDesc.of("generated.packets.FailingReader"), leaves, traces);
        final ByteBuffer buffer = codecBuffer();

        final IndexOutOfBoundsException failure = assertThrows(
                IndexOutOfBoundsException.class, () -> compiled.read(buffer, 20));
        final Span mapped = PacketCodecs.failedField(traces, failure);
        assertNotNull(mapped);
        final Span span = Objects.requireNonNull(mapped);
        assertAll(
                () -> assertEquals("time", fixture.sources().text(span)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> interpreted.read(buffer, 20)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> trampoline.read(buffer, 20)),
                () -> assertEquals(0, buffer.position()),
                () -> assertNull(PacketCodecs.failedField(GuestTraceTranslator.create(), failure)));
    }

    @Test
    @DisplayName("readers reject negative base offsets even when a leaf displacement reaches the buffer")
    void rejectsNegativeBaseOffsets() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("offset.packets", "value"));
        final List<PacketCodecs.Leaf> leaves = List.of(new PacketCodecs.Leaf(4, "i32", unit.span()));
        final ByteBuffer buffer = ByteBuffer.allocate(8);
        buffer.putInt(0, 42);
        final List<PacketReader> readers = readers(
                leaves, GuestTraceTranslator.create(), "generated.packets.NegativeOffsetReader");
        final List<PacketReader> emptyReaders = readers(
                List.of(), GuestTraceTranslator.create(), "generated.packets.EmptyNegativeOffsetReader");

        assertAll(
                () -> assertThrows(IndexOutOfBoundsException.class, () -> readers.get(0).read(buffer, -4)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> readers.get(1).read(buffer, -4)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> readers.get(2).read(buffer, -4)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> emptyReaders.get(0).read(buffer, -1)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> emptyReaders.get(1).read(buffer, -1)),
                () -> assertThrows(IndexOutOfBoundsException.class, () -> emptyReaders.get(2).read(buffer, -1)));
    }

    @Test
    @DisplayName("exactly 64 leaves and empty nested layouts work while a 65th leaf is rejected")
    void boundsLeaves() {
        final String source = fields("Many", 64)
                + "struct Bigger { Many many; u8 extra; }\n"
                + "struct Empty {}\n"
                + "struct Holder { Empty e; Empty f; }\n";
        final Fixture fixture = fixture(source);
        final List<PacketCodecs.Leaf> many = PacketCodecs.leaves(
                fixture.resolved(), fixture.layout("Many"));
        final GuestTraceTranslator traces = GuestTraceTranslator.create();
        final List<PacketReader> readers = readers(many, traces, "generated.packets.BoundedReader");
        final ByteBuffer buffer = ByteBuffer.allocate(65);
        for (int index = 0; index < 64; index++) {
            buffer.put(index + 1, (byte) ((index + 1) * 3));
        }
        final long[] interpreted = readers.get(0).read(buffer, 1);
        final long[] trampoline = readers.get(1).read(buffer, 1);
        final long[] compiled = readers.get(2).read(buffer, 1);
        final List<PacketCodecs.Leaf> empty = PacketCodecs.leaves(
                fixture.resolved(), fixture.layout("Holder"));
        final List<PacketReader> emptyReaders = readers(
                empty, GuestTraceTranslator.create(), "generated.packets.EmptyReader");
        final IllegalArgumentException tooMany = assertThrows(
                IllegalArgumentException.class,
                () -> PacketCodecs.leaves(fixture.resolved(), fixture.layout("Bigger")));

        assertAll(
                () -> assertEquals(64, interpreted.length),
                () -> assertEquals(3L, interpreted[0]),
                () -> assertEquals(192L, interpreted[63]),
                () -> assertArrayEquals(interpreted, trampoline),
                () -> assertArrayEquals(interpreted, compiled),
                () -> assertEquals(0, buffer.position()),
                () -> assertEquals("Bigger has more than 64 primitive fields", tooMany.getMessage()),
                () -> assertEquals(0, emptyReaders.get(0).read(ByteBuffer.allocate(0), 0).length),
                () -> assertEquals(0, emptyReaders.get(1).read(ByteBuffer.allocate(0), 0).length),
                () -> assertEquals(0, emptyReaders.get(2).read(ByteBuffer.allocate(0), 0).length),
                () -> assertThrows(NullPointerException.class, () -> emptyReaders.get(0).read(null, 0)),
                () -> assertThrows(NullPointerException.class, () -> emptyReaders.get(1).read(null, 0)),
                () -> assertThrows(NullPointerException.class, () -> emptyReaders.get(2).read(null, 0)));
    }

    @Test
    @Timeout(60)
    @DisplayName("leaf flattening skips repeated zero-size nested layouts")
    void skipsRepeatedZeroSizeNestedLayouts() {
        final Fixture fixture = fixture(emptyDiamond(24));
        final List<PacketCodecs.Leaf> leaves = PacketCodecs.leaves(fixture.resolved(), fixture.layout("T0"));

        assertEquals(List.of(), leaves);
    }

    @Test
    @DisplayName("leaf flattening rejects cyclic, poisoned and overflowing layouts")
    void rejectsUnsizedLayouts() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("unsized.packets", "A a Missing value T0"));
        final Field self = new Field(Name.of("A"), unit.span(0, 1), Name.of("a"), unit.span(2, 3));
        final Layout cyclicLayout = new Layout(
                Name.of("A"), unit.span(0, 1), false, -1, unit.span(0, 1), List.of(self));
        final Resolved cyclic = new Resolved(
                List.of(cyclicLayout),
                Map.of(cyclicLayout, List.of(new PacketAnalysis.Nested(cyclicLayout))),
                Map.of(cyclicLayout, PacketAnalysis.UNKNOWN));

        final Field missing = new Field(
                Name.of("Missing"), unit.span(4, 11), Name.of("value"), unit.span(12, 17));
        final Layout poisonedLayout = new Layout(
                Name.of("P"), unit.span(0, 1), false, -1, unit.span(0, 1), List.of(missing));
        final Diagnostics diagnostics = PacketCompiler.LANGUAGE.newDiagnostics();
        final ErrorReported proof = diagnostics.error(missing.typeSpan(), "unresolved test field");
        final DiagnosticList reported = diagnostics.finish();
        final Resolved poisoned = new Resolved(
                List.of(poisonedLayout),
                Map.of(poisonedLayout, List.of(new PacketAnalysis.Poison(proof))),
                Map.of(poisonedLayout, 0));

        final Layout tooLargeLayout = new Layout(
                Name.of("T0"), unit.span(18, 20), false, -1, unit.span(18, 20), List.of());
        final Resolved tooLarge = new Resolved(
                List.of(tooLargeLayout),
                Map.of(tooLargeLayout, List.of()),
                Map.of(tooLargeLayout, PacketAnalysis.TOO_LARGE));

        assertAll(
                () -> assertTrue(reported.hasErrors()),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> PacketCodecs.leaves(cyclic, cyclicLayout)),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> PacketCodecs.leaves(poisoned, poisonedLayout)),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> PacketCodecs.leaves(tooLarge, tooLargeLayout)));
    }

    @Test
    @DisplayName("leaf values reject negative offsets and unknown primitive types")
    void leafValidation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("leaf.packets", "x"));
        final Span span = unit.span();

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new PacketCodecs.Leaf(-1, "u8", span)),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new PacketCodecs.Leaf(0, "u32", span)),
                () -> assertThrows(NullPointerException.class, () -> new PacketCodecs.Leaf(0, null, span)),
                () -> assertThrows(NullPointerException.class, () -> new PacketCodecs.Leaf(0, "u8", null)),
                () -> assertThrows(NullPointerException.class, () -> PacketCodecs.interpreter(null)),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.interpreter(Collections.singletonList(null))),
                () -> assertThrows(NullPointerException.class, () -> PacketCodecs.trampoline(null)),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.compiled(null, List.of(), GuestTraceTranslator.create())),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.compiled(
                                ClassDesc.of("generated.packets.NullLeavesReader"), null,
                                GuestTraceTranslator.create())),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.compiled(
                                ClassDesc.of("generated.packets.NullTracesReader"), List.of(), null)),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.failedField(null, new IllegalStateException())),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> PacketCodecs.failedField(GuestTraceTranslator.create(), null)));
    }

    /**
     * Creates all three reader variants for one plan.
     *
     * @param leaves primitive leaf plan
     * @param traces translator receiving the compiled reader
     * @param className nominal compiled-reader class name
     * @return interpreted, trampoline and compiled readers in that order
     */
    @NotNull
    private static List<PacketReader> readers(@NotNull final List<PacketCodecs.Leaf> leaves,
                                              @NotNull final GuestTraceTranslator traces,
                                              @NotNull final String className) {
        return List.of(
                PacketCodecs.interpreter(leaves),
                PacketCodecs.trampoline(leaves),
                PacketCodecs.compiled(ClassDesc.of(className), leaves, traces));
    }

    /**
     * Creates the seven-leaf packet probe buffer with a four-byte prefix.
     *
     * @return big-endian buffer whose position remains zero
     */
    @NotNull
    private static ByteBuffer codecBuffer() {
        final ByteBuffer buffer = ByteBuffer.allocate(40);
        buffer.putInt(4, 767);
        buffer.putShort(8, (short) 0xFFFF);
        buffer.putInt(10, 1);
        buffer.putInt(14, -2);
        buffer.putInt(18, 3);
        buffer.put(22, (byte) 0x80);
        buffer.putLong(23, Long.MIN_VALUE);
        return buffer;
    }

    /**
     * Builds a shared-child diamond ending in an empty structure.
     *
     * @param depth number of two-reference layouts before the empty target
     * @return complete packet source
     */
    @NotNull
    private static String emptyDiamond(final int depth) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < depth; index++) {
            text.append("struct T")
                    .append(index)
                    .append(" { T")
                    .append(index + 1)
                    .append(" left; T")
                    .append(index + 1)
                    .append(" right; }\n");
        }
        return text.append("struct T").append(depth).append(" {}\n").toString();
    }

    /**
     * Creates one structure with a literal number of unsigned-byte fields.
     *
     * @param name structure name
     * @param count field count
     * @return complete one-line structure declaration
     */
    @NotNull
    private static String fields(@NotNull final String name, final int count) {
        final StringBuilder text = new StringBuilder("struct ").append(name).append(" {");
        for (int index = 0; index < count; index++) {
            text.append(" u8 f").append(index).append(';');
        }
        return text.append(" }\n").toString();
    }

    /**
     * Parses and analyzes a clean source fixture.
     *
     * @param text packet source
     * @return source map and completed analysis
     */
    @NotNull
    private static Fixture fixture(@NotNull final String text) {
        final Fixture fixture = analyze(text);
        assertTrue(fixture.diagnostics().isEmpty(), fixture.diagnostics().toString());
        return fixture;
    }

    /**
     * Runs parser and both analysis phases without suppressing poison-aware output.
     *
     * @param text packet source
     * @return complete fixture
     */
    @NotNull
    private static Fixture analyze(@NotNull final String text) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("codec.packets", text));
        final Diagnostics diagnostics = PacketCompiler.LANGUAGE.newDiagnostics();
        final ParseResult<List<Layout>> parsed = PacketCompiler.LANGUAGE.parseValue(
                unit, diagnostics, Cancellation.NONE, PacketParser::new, PacketParser::file);
        final PipelineResult<Resolved> analyzed = PacketAnalysis.analyze(
                Objects.requireNonNullElse(parsed.value(), List.of()),
                "CodecPackets",
                diagnostics,
                Cancellation.NONE);
        final Resolved resolved = analyzed.outputOrThrow();
        return new Fixture(sources, diagnostics.finish(), resolved);
    }

    /**
     * Retains source text, diagnostics and analysis for codec assertions.
     *
     * @param sources source map owning field spans
     * @param diagnostics finished diagnostics
     * @param resolved completed poison-aware analysis
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull SourceMap sources,
                           @NotNull de.splatgames.aether.nodes.diagnostic.DiagnosticList diagnostics,
                           @NotNull Resolved resolved) {

        /**
         * Finds one layout by exact source name.
         *
         * @param name layout name text
         * @return matching layout
         * @throws java.util.NoSuchElementException if the fixture has no matching layout
         */
        @NotNull
        private Layout layout(@NotNull final String name) {
            return this.resolved.layouts().stream()
                    .filter(layout -> layout.name().text().equals(name))
                    .findFirst()
                    .orElseThrow();
        }
    }
}
