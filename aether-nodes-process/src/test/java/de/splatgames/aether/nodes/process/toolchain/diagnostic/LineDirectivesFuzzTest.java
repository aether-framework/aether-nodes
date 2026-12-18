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
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes line-directive lookup against an independent regular-expression reference scan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineDirectivesFuzzTest {

    /**
     * Reference grammar for valid directives.
     */
    @NotNull
    private static final Pattern DIRECTIVE = Pattern.compile(
            "[ \\t]*#[ \\t]*line[ \\t]+([0-9]{1,10})(?:[ \\t]+\"([^\"\\\\]*)\")?[ \\t]*");

    @FuzzTest
    void lookupIsTotal(@NotNull final byte @NotNull [] input) {
        final String text = new String(input, StandardCharsets.UTF_8);
        final LineDirectives directives = new LineDirectives(text);
        final List<String> lines = splitLines(text);

        for (int presumedLine = 1; presumedLine <= 16; presumedLine++) {
            for (final int physicalLine : directives.candidates("k", presumedLine)) {
                assertThat(physicalLine).isBetween(0, lines.size() - 1);
                assertThat(referenceAt(lines, physicalLine)).isEqualTo(new Position("k", presumedLine));
            }
        }
    }

    /**
     * Recomputes one physical line's presumed position by scanning all preceding directives.
     *
     * @param lines physical line contents
     * @param target target physical line
     * @return presumed position or {@code null}
     */
    @Nullable
    private static Position referenceAt(@NotNull final List<String> lines, final int target) {
        String name = null;
        long line = 0;
        for (int physical = 0; physical <= target; physical++) {
            final Matcher matcher = DIRECTIVE.matcher(lines.get(physical));
            if (matcher.matches()) {
                final long parsed;
                try {
                    parsed = Long.parseLong(matcher.group(1));
                } catch (final NumberFormatException exception) {
                    name = null;
                    line = 0;
                    continue;
                }
                if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                    name = null;
                    line = 0;
                    continue;
                }
                if (matcher.group(2) != null) {
                    name = matcher.group(2);
                }
                line = name == null ? 0 : parsed;
                continue;
            }
            if (physical == target) {
                return name == null || line < 1 || line > Integer.MAX_VALUE
                        ? null
                        : new Position(name, (int) line);
            }
            if (name != null) {
                line++;
                if (line > Integer.MAX_VALUE) {
                    name = null;
                    line = 0;
                }
            }
        }
        return null;
    }

    /**
     * Splits LF, CRLF and lone-CR physical lines while retaining a final empty line.
     *
     * @param text complete generated source
     * @return physical line contents
     */
    @NotNull
    private static List<String> splitLines(@NotNull final String text) {
        final List<String> lines = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                lines.add(text.substring(start, index));
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
            index++;
        }
        lines.add(text.substring(start));
        return lines;
    }

    /**
     * Describes one independently recomputed presumed position.
     *
     * @param name presumed name
     * @param line one-based line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Position(@NotNull String name, int line) {
    }
}
