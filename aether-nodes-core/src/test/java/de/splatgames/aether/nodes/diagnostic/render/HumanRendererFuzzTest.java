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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes annotated and prose rendering totality, terminal safety, width bounds and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HumanRendererFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary source labels messages and one suggestion render safely and deterministically")
    void neverThrows(@NotNull final FuzzedDataProvider data) {
        final String source = data.consumeString(2_048);
        final String message = data.consumeString(1_024);
        final int labelCount = data.consumeInt(0, 8);
        final boolean unicode = data.consumeBoolean();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fuzz", source));
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text(message));
        for (int index = 0; index < labelCount; index++) {
            final int first = data.consumeInt(0, source.length() + 128);
            final int second = data.consumeInt(0, source.length() + 128);
            final Span span = Span.of(unit.id(), Math.min(first, second), Math.max(first, second));
            final Diagnostic.Builder configured = index == 0
                    ? builder.primary(span, data.consumeString(64))
                    : builder.secondary(span, data.consumeString(64));
            if (configured != builder) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        if (labelCount == 0 && builder.primary(unit.span(0, 0), null) != builder) {
            throw new AssertionError("diagnostic builder stopped returning itself");
        }
        final String replacement = data.consumeRemainingAsString();
        if (!replacement.isEmpty()
                && builder.suggest(Suggestion.replace(unit.span(0, 0), replacement, "insert text")) != builder) {
            throw new AssertionError("diagnostic builder stopped returning itself");
        }
        final Diagnostic diagnostic = builder.build();
        final HumanRenderer renderer = HumanRenderer.builder()
                .glyphs(unicode ? GlyphSet.UNICODE : GlyphSet.ASCII)
                .maxWidth(80)
                .build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));

        final String first = renderer.renderToString(diagnostics, sources);
        final String second = renderer.renderToString(diagnostics, sources);

        if (!first.equals(second)) {
            throw new AssertionError("annotated output changed between identical renders");
        }
        if (!first.endsWith("\n") || first.indexOf('\r') >= 0) {
            throw new AssertionError("annotated output line endings changed");
        }
        for (int index = 0; index < first.length();) {
            final int codePoint = first.codePointAt(index);
            if ((codePoint < 0x20 && codePoint != '\n') || isBidiControl(codePoint)) {
                throw new AssertionError("annotated output retained unsafe control U+"
                        + Integer.toHexString(codePoint));
            }
            index += Character.charCount(codePoint);
        }
        final String[] rows = first.split("\\n", -1);
        final int primaryLocationRow = lastPrimaryLocationRow(rows);
        for (int index = 0; index < rows.length; index++) {
            final String line = rows[index];
            if (isSnippetRow(line, index > primaryLocationRow) && TextWidth.displayWidth(line, 0, line.length(), 4,
                    unicode ? GlyphSet.UNICODE : GlyphSet.ASCII) > 80) {
                throw new AssertionError("snippet row exceeded maxWidth: " + line.length());
            }
        }
    }

    @FuzzTest
    @DisplayName("arbitrary prose source labels messages and one suggestion render safely and deterministically")
    void proseNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String source = data.consumeString(2_048);
        final String message = data.consumeString(1_024);
        final int labelCount = data.consumeInt(0, 8);
        final boolean unicode = data.consumeBoolean();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fuzz", source));
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text(message));
        for (int index = 0; index < labelCount; index++) {
            final int firstOffset = data.consumeInt(0, source.length() + 128);
            final int secondOffset = data.consumeInt(0, source.length() + 128);
            final Span span = Span.of(unit.id(), Math.min(firstOffset, secondOffset),
                    Math.max(firstOffset, secondOffset));
            final Diagnostic.Builder configured = index == 0
                    ? builder.primary(span, data.consumeString(64))
                    : builder.secondary(span, data.consumeString(64));
            if (configured != builder) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        if (labelCount == 0 && builder.primary(unit.span(0, 0), null) != builder) {
            throw new AssertionError("diagnostic builder stopped returning itself");
        }
        final String replacement = data.consumeRemainingAsString();
        if (!replacement.isEmpty()
                && builder.suggest(Suggestion.replace(unit.span(0, 0), replacement, "insert text")) != builder) {
            throw new AssertionError("diagnostic builder stopped returning itself");
        }
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(builder.build()));
        final GlyphSet glyphs = unicode ? GlyphSet.UNICODE : GlyphSet.ASCII;
        final HumanRenderer renderer = HumanRenderer.builder()
                .layout(HumanLayout.PROSE)
                .glyphs(glyphs)
                .maxWidth(80)
                .build();

        final String first = renderer.renderToString(diagnostics, sources);
        final String second = renderer.renderToString(diagnostics, sources);

        if (!first.equals(second)) {
            throw new AssertionError("prose output changed between identical renders");
        }
        if (!first.endsWith("\n") || first.indexOf('\r') >= 0) {
            throw new AssertionError("prose output line endings changed");
        }
        for (int index = 0; index < first.length();) {
            final int codePoint = first.codePointAt(index);
            if ((codePoint < 0x20 && codePoint != '\n') || isBidiControl(codePoint)) {
                throw new AssertionError("prose output retained unsafe control U+"
                        + Integer.toHexString(codePoint));
            }
            index += Character.charCount(codePoint);
        }
        final String[] rows = first.split("\\n", -1);
        if (rows.length == 0 || !rows[0].startsWith("-- ")
                || TextWidth.displayWidth(rows[0], 0, rows[0].length(), 4, glyphs) != 80) {
            throw new AssertionError("prose title rule did not occupy 80 columns");
        }
        for (final String row : rows) {
            if (row.endsWith(" ")) {
                throw new AssertionError("prose row retained a trailing space");
            }
            if (isProseSourceRow(row)
                    && TextWidth.displayWidth(row, 0, row.length(), 4, glyphs) > 80) {
                throw new AssertionError("prose source row exceeded maxWidth: " + row.length());
            }
        }
    }

    @Test
    @DisplayName("does not classify a header continuation beginning with a gutter glyph as a snippet row")
    void ignoresHeaderContinuationBeginningWithGutterGlyph() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fuzz", "abc"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "head\n|" + "X".repeat(200));
        final String[] rows = HumanRenderer.builder().maxWidth(80).build()
                .renderToString(DiagnosticList.of(List.of(diagnostic)), sources)
                .split("\\n", -1);
        final int primaryLocationRow = lastPrimaryLocationRow(rows);

        assertThat(rows[1]).startsWith("       |");
        assertThat(TextWidth.displayWidth(rows[1], 0, rows[1].length(), 4, GlyphSet.ASCII)).isGreaterThan(80);
        assertThat(isSnippetRow(rows[1], 1 > primaryLocationRow)).isFalse();
        assertThat(isSnippetRow(rows[4], 4 > primaryLocationRow)).isTrue();
    }

    /**
     * Finds the last main-location row, after which the one diagnostic's snippets can begin.
     *
     * <p>Header continuations are literal text and can imitate an earlier location row, whereas the renderer's own
     * main location is necessarily the last primary-location row.
     *
     * @param rows rendered rows without terminators
     * @return zero-based main-location row, or {@code -1} when no main location was rendered
     */
    private static int lastPrimaryLocationRow(@NotNull final String[] rows) {
        int location = -1;
        for (int index = 0; index < rows.length; index++) {
            int indentation = 0;
            while (indentation < rows[index].length() && rows[index].charAt(indentation) == ' ') {
                indentation++;
            }
            if (rows[index].startsWith("--> ", indentation) || rows[index].startsWith("╭▸ ", indentation)) {
                location = index;
            }
        }
        return location;
    }

    /**
     * Recognizes numbered prose source rows without matching suggestion-diff rows.
     *
     * @param line one rendered line without its terminator
     * @return {@code true} when a decimal or anonymized number is followed by a gutter bar and space
     */
    private static boolean isProseSourceRow(@NotNull final String line) {
        int index = 0;
        while (index < line.length() && line.charAt(index) == ' ') {
            index++;
        }
        if (index + 2 <= line.length() && line.startsWith("LL", index)) {
            index += 2;
        } else {
            final int numberStart = index;
            while (index < line.length() && line.charAt(index) >= '0' && line.charAt(index) <= '9') {
                index++;
            }
            if (index == numberStart) {
                return false;
            }
        }
        return index + 1 < line.length() && (line.charAt(index) == '|' || line.charAt(index) == '│')
                && line.charAt(index + 1) == ' ';
    }

    /**
     * Recognizes source and annotation rows after the primary location without treating child notes as snippets.
     *
     * @param line one rendered line without its terminator
     * @param afterPrimaryLocation whether the row follows the renderer's primary location
     * @return {@code true} when a gutter bar carries source or annotation material
     */
    private static boolean isSnippetRow(@NotNull final String line, final boolean afterPrimaryLocation) {
        if (!afterPrimaryLocation) {
            return false;
        }
        final int ascii = line.indexOf('|');
        final int unicode = line.indexOf('│');
        final int bar;
        if (ascii < 0) {
            bar = unicode;
        } else if (unicode < 0) {
            bar = ascii;
        } else {
            bar = Math.min(ascii, unicode);
        }
        if (bar < 0) {
            return false;
        }
        for (int index = 0; index < bar; index++) {
            final char value = line.charAt(index);
            if (value != ' ' && (value < '0' || value > '9') && value != 'L') {
                return false;
            }
        }
        return !line.startsWith(" = note:", bar + 1) && !line.startsWith(" = help:", bar + 1);
    }

    /**
     * Reports whether one code point can reorder terminal text bidirectionally.
     *
     * @param codePoint Unicode scalar or isolated surrogate value
     * @return {@code true} for bidi embedding, override and isolate controls
     */
    private static boolean isBidiControl(final int codePoint) {
        return (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069);
    }
}
