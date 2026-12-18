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

package de.splatgames.aether.nodes.emit;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

/**
 * Fuzzes writer programs against coordinate, nesting and lookup invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterFuzzTest {

    @FuzzTest
    @DisplayName("random writer programs preserve text positions nested mappings and source lookup")
    void randomPrograms(@NotNull final FuzzedDataProvider data) {
        final CodeWriterOptions options = CodeWriterOptions.defaults()
                .withIndentUnit(data.consumeBoolean() ? "  " : "\t")
                .withLineSeparator(data.consumeBoolean() ? "\n" : "\r\n");
        final CodeWriter writer = CodeWriter.create(options);
        final ArrayList<MappedRegion> open = new ArrayList<>();
        final int operations = data.consumeInt(0, 128);
        for (int operation = 0; operation < operations; operation++) {
            switch (data.consumeInt(0, 6)) {
                case 0 -> writer.write(data.consumeString(16));
                case 1 -> writer.newline();
                case 2 -> {
                    if (writer.indentLevel() < 64) {
                        writer.indent();
                    }
                }
                case 3 -> {
                    if (writer.indentLevel() > 0) {
                        writer.dedent();
                    }
                }
                case 4 -> open.add(writer.mapped(
                        Span.of(data.consumeInt(0, 3), data.consumeInt(0, 32), data.consumeInt(32, 64)),
                        data.consumeBoolean() ? data.consumeString(8) : null));
                case 5 -> {
                    if (!open.isEmpty()) {
                        open.removeLast().close();
                    }
                }
                default -> writer.append(data.consumeChar());
            }
            assertPosition(writer);
        }
        while (!open.isEmpty()) {
            open.removeLast().close();
        }

        final OutputSourceMap map = writer.sourceMap();
        if (map.text().length() != writer.length() || !map.text().equals(writer.toString())) {
            throw new AssertionError("writer text and source-map snapshot diverged");
        }
        for (final Mapping mapping : map.mappings()) {
            if (mapping.start() < 0 || mapping.start() > mapping.end() || mapping.end() > map.text().length()) {
                throw new AssertionError("mapping escaped generated text");
            }
        }
        if (options.lineSeparator().equals("\n") && map.text().indexOf('\r') >= 0) {
            throw new AssertionError("LF-normalized text retained a CR");
        }
        assertProperNesting(map.mappings());
        for (int offset = 0; offset < map.text().length(); offset++) {
            final Span expected = bruteOrigin(map.mappings(), offset);
            if (!java.util.Objects.equals(expected, map.originAt(offset))) {
                throw new AssertionError("flattened origin lookup disagreed with brute force");
            }
        }
    }

    @FuzzTest
    @DisplayName("exact maximum lengths accept normalized output and reject one character over atomically")
    void enforcesExactLengthLimits(@NotNull final FuzzedDataProvider data) {
        final CodeWriterOptions base = CodeWriterOptions.defaults()
                .withIndentUnit(data.consumeBoolean() ? " " : "\t")
                .withLineSeparator(data.consumeBoolean() ? "\n" : "\r\n");
        final int indentations = data.consumeInt(1, 8);
        final String suffix = switch (data.consumeInt(0, 3)) {
            case 0 -> "\n";
            case 1 -> "\r";
            case 2 -> "\r\n";
            default -> "";
        };
        final String input = "x" + data.consumeString(64) + suffix;
        final CodeWriter unlimited = CodeWriter.create(base);
        for (int indentation = 0; indentation < indentations; indentation++) {
            unlimited.indent();
        }
        unlimited.write(input);
        final String expected = unlimited.toString();

        final CodeWriter accepting = CodeWriter.create(base.withMaxLength(expected.length()));
        for (int indentation = 0; indentation < indentations; indentation++) {
            accepting.indent();
        }
        accepting.write(input);

        final CodeWriter rejecting = CodeWriter.create(base.withMaxLength(expected.length() - 1));
        for (int indentation = 0; indentation < indentations; indentation++) {
            rejecting.indent();
        }
        try {
            rejecting.write(input);
            throw new AssertionError("overlong write was accepted");
        } catch (final IllegalStateException _) {
            if (!rejecting.toString().isEmpty() || !rejecting.position().equals(new OutputPosition(0, 0, 0))) {
                throw new AssertionError("overlong write changed writer state");
            }
        }
        if (!accepting.toString().equals(expected) || accepting.length() != expected.length()) {
            throw new AssertionError("exact maximum length did not retain normalized output");
        }
    }

    /**
     * Checks that sorted non-empty regions only nest or meet at endpoints.
     *
     * @param mappings mappings in generated-range order
     */
    private static void assertProperNesting(@NotNull final List<Mapping> mappings) {
        final ArrayList<Mapping> open = new ArrayList<>();
        for (final Mapping mapping : mappings) {
            if (mapping.isEmpty()) {
                continue;
            }
            while (!open.isEmpty() && open.getLast().end() <= mapping.start()) {
                open.removeLast();
            }
            if (!open.isEmpty() && mapping.end() > open.getLast().end()) {
                throw new AssertionError("mappings overlap without nesting");
            }
            open.add(mapping);
        }
    }

    /**
     * Recounts the writer end using a direct scan independent of writer coordinates.
     *
     * @param writer the writer whose end is checked
     */
    private static void assertPosition(@NotNull final CodeWriter writer) {
        final String text = writer.toString();
        int line = 0;
        int lineStart = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                line++;
                lineStart = index + 1;
            } else if (character == '\n') {
                line++;
                lineStart = index + 1;
            }
        }
        final OutputPosition position = writer.position();
        if (position.offset() != text.length()
                || position.line() != line
                || position.column() != text.length() - lineStart) {
            throw new AssertionError("writer position disagreed with naive recount");
        }
    }

    /**
     * Chooses the covering mapping with the greatest nesting value.
     *
     * @param mappings mappings in deterministic generated order
     * @param offset queried generated offset
     * @return the innermost covering span, or {@code null}
     */
    @Nullable
    private static Span bruteOrigin(@NotNull final List<Mapping> mappings, final int offset) {
        Mapping best = null;
        for (final Mapping mapping : mappings) {
            if (!mapping.isEmpty() && mapping.start() <= offset && offset < mapping.end()
                    && (best == null || mapping.nesting() >= best.nesting())) {
                best = mapping;
            }
        }
        return best == null ? null : best.span();
    }
}
