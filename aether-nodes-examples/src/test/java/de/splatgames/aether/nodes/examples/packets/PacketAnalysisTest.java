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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies packet middle-end depth, continuation, cancellation and naming boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PacketAnalysisTest {

    @Test
    @DisplayName("a 201-link layout chain reports the query depth limit once at the first root")
    void reportsQueryDepthOnce() {
        final PacketCompiler.Compilation compilation = PacketCompiler.compile(
                "handshake.packets", chain(200), "generated.packets");
        final String rendered = compilation.render();

        assertAll(
                () -> assertEquals(1, occurrences(rendered, "error[AN0512]")),
                () -> assertTrue(rendered.contains(
                        "query nesting exceeded the limit of 128 while computing the size of S127")),
                () -> assertTrue(rendered.contains(" --> handshake.packets:1:8")),
                () -> assertEquals(1, compilation.diagnostics().size()),
                () -> assertEquals(null, compilation.java()));
    }

    @Test
    @DisplayName("a layout exceeding Java record component slots reports a packet diagnostic")
    void rejectsTooManyRecordComponentSlots() {
        final PacketCompiler.Compilation atLimit = PacketCompiler.compile(
                "wide.packets", longFields(127), "generated.packets");
        final PacketCompiler.Compilation compilation = PacketCompiler.compile(
                "wide.packets", longFields(128), "generated.packets");

        assertAll(
                () -> assertTrue(atLimit.diagnostics().isEmpty()),
                () -> assertNotNull(atLimit.java()),
                () -> assertTrue(compilation.render().contains("error[PC0006]")),
                () -> assertTrue(compilation.render().contains("Wide has more than 254 record component slots")),
                () -> assertEquals(null, compilation.java()));
    }

    @Test
    @DisplayName("layout equality identifies a declaration without hashing its fields")
    void layoutEqualityUsesDeclarationIdentity() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("layouts.packets", "A i32 first i64 second"));
        final Span name = unit.span(0, 1);
        final Field first = new Field(Name.of("i32"), unit.span(2, 5), Name.of("first"), unit.span(6, 11));
        final Field second = new Field(Name.of("i64"), unit.span(12, 15), Name.of("second"), unit.span(16, 22));
        final Layout beforeResolution = new Layout(Name.of("A"), name, false, -1, name, List.of(first));
        final Layout afterResolution = new Layout(Name.of("A"), name, false, -1, name, List.of(second));

        assertAll(
                () -> assertEquals(beforeResolution, afterResolution),
                () -> assertEquals(beforeResolution.hashCode(), afterResolution.hashCode()));
    }

    @Test
    @DisplayName("a layout chain within the query depth emits every fixed size")
    void compilesChainWithinDepth() {
        final PacketCompiler.Compilation compilation = PacketCompiler.compile(
                "handshake.packets", chain(100), "generated.packets");
        assertNotNull(compilation.java());
        final String java = Objects.requireNonNull(compilation.java());

        assertAll(
                () -> assertTrue(compilation.diagnostics().isEmpty()),
                () -> assertEquals(101, occurrences(java, "FIXED_SIZE = 4")));
    }

    @Test
    @DisplayName("resolve errors do not suppress an independent fixed-size cycle")
    void continuesAfterResolveErrors() {
        final String text = """
                struct Position { i32 x; }
                struct Player { Postion at; }
                struct A { B b; }
                struct B { A a; }
                """;
        final String rendered = PacketCompiler.compile(
                "handshake.packets", text, "generated.packets").render();

        assertAll(
                () -> assertEquals(1, occurrences(rendered, "error[AN0521]")),
                () -> assertEquals(1, occurrences(rendered, "error[AN0510]")));
    }

    @Test
    @DisplayName("cancellation before translation propagates the cancellation exception")
    void cancelledTranslationThrows() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("cancel.packets", "struct A {}"));
        final Diagnostics diagnostics = PacketCompiler.LANGUAGE.newDiagnostics();
        try (final CancellationSource cancellation = CancellationSource.create()) {
            assertTrue(cancellation.cancel());
            assertThrows(CancelledException.class, () -> PacketCompiler.translate(
                    unit,
                    "cancel.packets",
                    "generated.packets",
                    diagnostics,
                    cancellation.token()));
        }
    }

    @Test
    @DisplayName("holder and package names escape stems and directory segments injectively")
    void holderAndPackageNames() {
        assertAll(
                () -> assertEquals("HandshakePackets", PacketJava.holderName("net/handshake.packets")),
                () -> assertEquals("$32$faPackets", PacketJava.holderName("2fa.packets")),
                () -> assertEquals("Login$2D$flowPackets", PacketJava.holderName("login-flow.packets")),
                () -> assertEquals("Packets", PacketJava.holderName(".packets")),
                () -> assertEquals("NoextPackets", PacketJava.holderName("noext")),
                () -> assertEquals(
                        "generated.packets.a.my$2D$dir",
                        PacketJava.packageName("generated.packets", "a/my-dir/x.packets")),
                () -> assertEquals(
                        "generated.packets.HandshakePackets$package",
                        PacketJava.packageName("generated.packets", "HandshakePackets/x.packets")));
    }

    @Test
    @DisplayName("the in-memory compiler rejects null arguments and invalid Java packages")
    void compileRejectsNullsAndBadPackage() {
        final NullPointerException unitPath = assertThrows(
                NullPointerException.class,
                () -> PacketCompiler.compile(null, "", "generated.packets"));
        final NullPointerException text = assertThrows(
                NullPointerException.class,
                () -> PacketCompiler.compile("x.packets", null, "generated.packets"));
        final NullPointerException packageName = assertThrows(
                NullPointerException.class,
                () -> PacketCompiler.compile("x.packets", "", null));

        assertAll(
                () -> assertEquals("unitPath", unitPath.getMessage()),
                () -> assertEquals("text", text.getMessage()),
                () -> assertEquals("basePackage", packageName.getMessage()),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> PacketCompiler.compile("x.packets", "", "1bad")));
    }

    /**
     * Builds a source-ordered chain from {@code S0} through {@code Sdepth}.
     *
     * @param depth number of nested links before the primitive leaf
     * @return complete packet source with one declaration per line
     */
    @NotNull
    private static String chain(final int depth) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < depth; index++) {
            text.append("struct S")
                    .append(index)
                    .append(" { S")
                    .append(index + 1)
                    .append(" next; }\n");
        }
        return text.append("struct S").append(depth).append(" { i32 value; }\n").toString();
    }

    /**
     * Builds one structure with signed-long fields to consume two Java parameter slots each.
     *
     * @param count number of signed-long fields
     * @return complete one-line structure declaration
     */
    @NotNull
    private static String longFields(final int count) {
        final StringBuilder text = new StringBuilder("struct Wide {");
        for (int index = 0; index < count; index++) {
            text.append(" i64 f").append(index).append(';');
        }
        return text.append(" }\n").toString();
    }

    /**
     * Counts non-overlapping literal occurrences without reproducing production logic.
     *
     * @param text text to inspect
     * @param needle non-empty literal to count
     * @return number of non-overlapping occurrences
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }
}
