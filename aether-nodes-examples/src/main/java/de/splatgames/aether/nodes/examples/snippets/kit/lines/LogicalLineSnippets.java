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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Provides compiled snippets for reading logical lines and mapping their offsets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LogicalLineSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private LogicalLineSnippets() {
    }

    /**
     * Reads lines joined by terminal backslashes.
     *
     * @return the two logical texts in source order
     */
    @NotNull
    public static @Unmodifiable List<String> logicalLineBackslash() {
        // @formatter:off
        // @start region="logicalLineBackslash"
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("app.conf", "path = /usr/\\\n    local\nname = x\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
        final List<String> texts = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            texts.add(line.text());
        }
        // texts -> ["path = /usr/    local", "name = x"]
        // @end
        // @formatter:on
        return List.copyOf(texts);
    }

    /**
     * Reads deeper physical lines as stripped indentation-continuation pieces.
     *
     * @return the two logical texts in source order
     */
    @NotNull
    public static @Unmodifiable List<String> logicalLineIndentation() {
        // @formatter:off
        // @start region="logicalLineIndentation"
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("app.conf", "message = first\n  second\nnext = value\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .headPredicate((@NotNull final String text, final int start, final int end) -> {
                    final int equals = text.indexOf('=', start);
                    return equals >= 0 && equals < end;
                })
                .build();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, continuation, LineLimits.defaults(), diagnostics);
        final List<String> texts = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            texts.add(line.text());
        }
        // texts -> ["message = first\nsecond", "next = value"]
        // @end
        // @formatter:on
        return List.copyOf(texts);
    }

    /**
     * Maps a joined logical range and inspects its two copied source pieces.
     *
     * @return the line, two piece ranges and mapped span in the order shown
     */
    @NotNull
    public static @Unmodifiable List<Object> logicalLineOffsets() {
        // @formatter:off
        // @start region="logicalLineOffsets"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("value.conf", "a\\\nb"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
        final LogicalLine line = reader.next();
        final TextRange first = line.piece(0);
        final TextRange second = line.piece(1);
        final Span whole = line.toSourceSpan(0, line.length());
        // line.text()                  -> "ab"
        // first.start(), first.end()   -> 0, 1
        // second.start(), second.end() -> 3, 4
        // whole.start(), whole.end()   -> 0, 4
        // @end
        // @formatter:on
        return List.of(line, first, second, whole);
    }
}
