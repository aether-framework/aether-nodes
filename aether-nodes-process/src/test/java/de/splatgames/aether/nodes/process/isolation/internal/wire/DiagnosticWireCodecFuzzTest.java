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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes strict diagnostic decoding and accepted-value fixpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticWireCodecFuzzTest {

    /**
     * First bounded source.
     */
    @NotNull
    private static final SourceUnit FIRST;

    /**
     * Second bounded source.
     */
    @NotNull
    private static final SourceUnit SECOND;

    /**
     * Codec over both source keys.
     */
    @NotNull
    private static final JsonCodec<Diagnostic> CODEC;

    static {
        final SourceMap map = SourceMap.create();
        FIRST = map.addRoot(SourceText.of("first", "abcdefghij"));
        SECOND = map.addRoot(SourceText.of("second", "0123456789"));
        final Map<String, SourceUnit> sources = new LinkedHashMap<>();
        sources.put("first", FIRST);
        sources.put("second", SECOND);
        CODEC = IsolationProtocol.diagnosticCodec(sources, CodeRegistry.empty());
    }

    @FuzzTest
    void decodingIsTotalAndAcceptedDiagnosticsAreFixpoints(@NotNull final byte @NotNull [] input) {
        final JsonParseResult parsed = Json.readUtf8(input);
        if (parsed.value() == null) {
            return;
        }
        try {
            final Diagnostic diagnostic = CODEC.decode(parsed.value());
            assertSpansBounded(diagnostic);
            assertThat(CODEC.decode(CODEC.encode(diagnostic))).isEqualTo(diagnostic);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path()).isNotNull();
        }
    }

    private static void assertSpansBounded(@NotNull final Diagnostic diagnostic) {
        for (final Label label : diagnostic.labels()) {
            assertSpanBounded(label.span());
        }
        for (final Note note : diagnostic.notes()) {
            for (final Label label : note.labels()) {
                assertSpanBounded(label.span());
            }
        }
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            for (final TextEdit edit : suggestion.edits()) {
                assertSpanBounded(edit.span());
            }
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            if (frame.span() != null) {
                assertSpanBounded(frame.span());
            }
        }
    }

    private static void assertSpanBounded(@NotNull final de.splatgames.aether.nodes.source.Span span) {
        final SourceUnit unit = span.unit().equals(FIRST.id()) ? FIRST : SECOND;
        assertAll(
                () -> assertThat(span.start()).isBetween(0, unit.length()),
                () -> assertThat(span.end()).isBetween(span.start(), unit.length()));
    }
}
