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

package de.splatgames.aether.nodes.diagnostic.render;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes compact rendering totality and one-line output safety for malformed spans and arbitrary messages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShortRendererFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary source messages and legal malformed spans remain safe compact lines")
    void neverThrows(@NotNull final FuzzedDataProvider data) {
        final boolean includeNote = data.consumeBoolean();
        final String source = data.consumeString(2_048);
        final String message = data.consumeString(1_024);
        final int first = data.consumeInt(0, source.length() + 128);
        final int second = data.consumeInt(0, source.length() + 128);
        final String note = data.consumeRemainingAsString();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fuzz", source));
        final Span span = Span.of(unit.id(), Math.min(first, second), Math.max(first, second));
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text(message))
                .primary(span, null);
        final Diagnostic.Builder configured = includeNote ? builder.help(note) : builder;
        final Diagnostic diagnostic = configured.build();
        final ShortRenderer renderer = ShortRenderer.builder().includeNotes(includeNote).build();

        final String output = renderer.renderToString(
                DiagnosticList.of(List.of(diagnostic)), sources);
        final long lines = output.chars().filter(value -> value == '\n').count();
        if (lines != (includeNote ? 2L : 1L) || !output.endsWith("\n")) {
            throw new AssertionError("compact output line count changed");
        }
        for (int index = 0; index + 1 < output.length(); index++) {
            final int codePoint = output.codePointAt(index);
            if ((codePoint < 0x20 && codePoint != '\n') || isBidiControl(codePoint)) {
                throw new AssertionError("compact output retained unsafe control U+"
                        + Integer.toHexString(codePoint));
            }
            index += Character.charCount(codePoint) - 1;
        }
    }

    private static boolean isBidiControl(final int codePoint) {
        return (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069);
    }
}
