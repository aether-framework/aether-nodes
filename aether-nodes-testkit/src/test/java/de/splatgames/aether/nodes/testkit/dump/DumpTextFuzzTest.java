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

package de.splatgames.aether.nodes.testkit.dump;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises dump escaping against arbitrary UTF-16 strings and an independent round-trip decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpTextFuzzTest {

    @FuzzTest
    @DisplayName("escaping arbitrary UTF-16 is total, safe and round-trippable")
    void escapeIsTotal(@NotNull final FuzzedDataProvider data) {
        final String input = utf16Units(data.consumeRemainingAsBytes());

        final String escaped = DumpText.escape(input);

        assertAll(
                () -> assertThat(escaped).isNotNull(),
                () -> assertThat(hasRawUnsafeUnit(escaped)).isFalse(),
                () -> assertThat(hasUnpairedSurrogate(escaped)).isFalse(),
                () -> assertThat(unescape(escaped)).isEqualTo(input));
    }

    /**
     * Packs raw fuzz bytes into every possible UTF-16 code unit.
     *
     * <p>Pairs form big-endian code units. A final unpaired byte forms the low eight bits of one unit. Unlike the
     * provider's string decoder, this mapping can supply unpaired surrogates to the production escaper.
     *
     * @param bytes the complete raw fuzzer input
     * @return a string containing the mapped code units in input order
     */
    @NotNull
    private static String utf16Units(@NotNull final byte[] bytes) {
        final StringBuilder result = new StringBuilder((bytes.length + 1) / 2);
        int index = 0;
        while (index + 1 < bytes.length) {
            final int value = Byte.toUnsignedInt(bytes[index]) << 8 | Byte.toUnsignedInt(bytes[index + 1]);
            result.append((char) value);
            index += 2;
        }
        if (index < bytes.length) {
            result.append((char) Byte.toUnsignedInt(bytes[index]));
        }
        return result.toString();
    }

    /**
     * Decodes only the five short forms and fixed-width brace form emitted by the production escaper.
     *
     * @param escaped the complete escaped output
     * @return the reconstructed original UTF-16 text
     * @throws IllegalArgumentException if the output does not follow the independent grammar
     */
    @NotNull
    private static String unescape(@NotNull final String escaped) {
        final StringBuilder result = new StringBuilder(escaped.length());
        int index = 0;
        while (index < escaped.length()) {
            final char unit = escaped.charAt(index++);
            if (unit != '\\') {
                result.append(unit);
                continue;
            }
            if (index >= escaped.length()) {
                throw new IllegalArgumentException("terminal backslash at " + (index - 1));
            }
            final char form = escaped.charAt(index++);
            switch (form) {
                case '\\' -> result.append('\\');
                case '"' -> result.append('"');
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case 'u' -> {
                    if (index + 5 >= escaped.length() || escaped.charAt(index) != '{'
                            || escaped.charAt(index + 5) != '}') {
                        throw new IllegalArgumentException("malformed brace escape at " + (index - 2));
                    }
                    final int value = Integer.parseInt(escaped, index + 1, index + 5, 16);
                    result.append((char) value);
                    index += 6;
                }
                default -> throw new IllegalArgumentException("unknown escape form at " + (index - 1));
            }
        }
        return result.toString();
    }

    /**
     * Detects a raw code unit that the dump vocabulary must escape.
     *
     * @param text the escaped output
     * @return {@code true} when an unsafe unit remains literal
     */
    private static boolean hasRawUnsafeUnit(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit <= 0x0008
                    || unit == 0x000B
                    || unit == 0x000C
                    || (unit >= 0x000E && unit <= 0x001F)
                    || (unit >= 0x007F && unit <= 0x009F)
                    || unit == 0x00AD
                    || unit == 0x061C
                    || (unit >= 0x200B && unit <= 0x200F)
                    || unit == 0x2028
                    || unit == 0x2029
                    || (unit >= 0x202A && unit <= 0x202E)
                    || (unit >= 0x2060 && unit <= 0x2064)
                    || (unit >= 0x2066 && unit <= 0x2069)
                    || unit == 0xFEFF) {
                return true;
            }
        }
        return false;
    }

    /**
     * Detects a high or low surrogate not paired in UTF-16 order.
     *
     * @param text the escaped output
     * @return {@code true} when an unpaired surrogate remains literal
     */
    private static boolean hasUnpairedSurrogate(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(unit)) {
                return true;
            }
        }
        return false;
    }
}
