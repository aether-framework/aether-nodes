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

package de.splatgames.aether.nodes.process.toolchain;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes version-output parsing for totality and bounded retained values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolVersionFuzzTest {

    /**
     * Built-in identities plus one generic-parser identity.
     */
    @NotNull
    private static final List<ToolKind> KINDS;

    static {
        final List<ToolKind> kinds = new ArrayList<>(ToolKind.builtIn());
        kinds.add(ToolKind.custom("fuzz-tool"));
        KINDS = List.copyOf(kinds);
    }

    @FuzzTest
    void parseIsTotal(@NotNull final byte @NotNull [] input) {
        final int selector = input.length == 0 ? 0 : Byte.toUnsignedInt(input[0]);
        final ToolKind kind = KINDS.get(selector % KINDS.size());
        final int textStart = input.length == 0 ? 0 : 1;
        final String output = new String(input, textStart, input.length - textStart, StandardCharsets.UTF_8);

        final ToolVersion version = ToolVersion.parse(kind, output);

        if (version != null) {
            assertThat(version.major()).isBetween(0, 999_999_999);
            assertThat(version.minor()).isBetween(0, 999_999_999);
            assertThat(version.patch()).isBetween(0, 999_999_999);
            assertThat(version.versionLine()).hasSizeLessThanOrEqualTo(ToolVersion.MAX_LINE);
            assertThat(version.versionLine()).doesNotContain("\r", "\n");
            assertThat(version.vendorLabel()).hasSizeLessThanOrEqualTo(ToolVersion.MAX_LINE);
            assertThat(retainedLines(output)).contains(version.versionLine());
        }
    }

    /**
     * Produces the contract's trimmed and surrogate-safe bounded form of every input line.
     *
     * @param text arbitrary version output
     * @return retained forms in input order
     */
    @NotNull
    private static List<String> retainedLines(@NotNull final String text) {
        final List<String> lines = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= text.length(); index++) {
            final boolean end = index == text.length();
            final char character = end ? '\0' : text.charAt(index);
            if (end || character == '\n' || character == '\r') {
                lines.add(retain(text.substring(start, index).trim()));
                if (!end && character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
        }
        return List.copyOf(lines);
    }

    /**
     * Applies the public UTF-16 bound without keeping a trailing high surrogate.
     *
     * @param line trimmed input line
     * @return bounded retained form
     */
    @NotNull
    private static String retain(@NotNull final String line) {
        if (line.length() <= ToolVersion.MAX_LINE) {
            return line;
        }
        final int end = Character.isHighSurrogate(line.charAt(ToolVersion.MAX_LINE - 1))
                ? ToolVersion.MAX_LINE - 1
                : ToolVersion.MAX_LINE;
        return line.substring(0, end);
    }
}
