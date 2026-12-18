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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes every built-in diagnostic parser for totality and value invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GnuTextParserFuzzTest {

    @FuzzTest
    void parseIsTotal(@NotNull final byte @NotNull [] input) {
        final int selector = input.length == 0 ? 0 : Byte.toUnsignedInt(input[0]);
        final int offset = input.length == 0 ? 0 : 1;
        final String text = new String(input, offset, input.length - offset, StandardCharsets.UTF_8);
        final DiagnosticParser parser = switch (selector % 3) {
            case 1 -> DiagnosticParsers.gccJson();
            case 2 -> DiagnosticParsers.sarif();
            default -> DiagnosticParsers.gnuText();
        };

        final ParsedToolOutput first = parser.parse(text, null);
        final ParsedToolOutput second = parser.parse(text, null);

        assertThat(first).isEqualTo(second);
        assertThat(first.unparsedLines()).isBetween(0, physicalLineCount(text));
        assertInvariants(first);
    }

    /**
     * Checks every reachable location and the bounded diagnostic depth iteratively.
     *
     * @param output parsed fuzz result
     */
    private static void assertInvariants(@NotNull final ParsedToolOutput output) {
        final ArrayDeque<AtDepth> pending = new ArrayDeque<>();
        for (final ToolDiagnostic diagnostic : output.diagnostics()) {
            pending.addLast(new AtDepth(diagnostic, 1));
        }
        while (!pending.isEmpty()) {
            final AtDepth entry = pending.removeLast();
            assertThat(entry.depth()).isBetween(1, ToolDiagnostic.MAX_DEPTH);
            final ToolLocation location = entry.diagnostic().location();
            if (location != null) {
                assertThat(location.file()).isNotEmpty();
                assertThat(location.line()).isNotNegative();
                assertThat(location.column()).isNotNegative();
                assertThat(location.endLine()).isNotNegative();
                assertThat(location.endColumn()).isNotNegative();
                if (location.line() == 0) {
                    assertThat(location.column()).isZero();
                    assertThat(location.endLine()).isZero();
                    assertThat(location.endColumn()).isZero();
                }
            }
            for (final ToolDiagnostic child : entry.diagnostic().children()) {
                pending.addLast(new AtDepth(child, entry.depth() + 1));
            }
        }
    }

    /**
     * Counts the LF, CRLF and lone-CR lines seen by the parser.
     *
     * @param text decoded fuzz input
     * @return physical line count, with empty text having zero lines
     */
    private static int physicalLineCount(@NotNull final String text) {
        if (text.isEmpty()) {
            return 0;
        }
        int lines = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                lines++;
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
            }
            index++;
        }
        final char last = text.charAt(text.length() - 1);
        return last == '\n' || last == '\r' ? lines : lines + 1;
    }

    /**
     * Associates a parsed value with its one-based tree depth.
     *
     * @param diagnostic parsed value
     * @param depth one-based depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AtDepth(@NotNull ToolDiagnostic diagnostic, int depth) {
    }
}
