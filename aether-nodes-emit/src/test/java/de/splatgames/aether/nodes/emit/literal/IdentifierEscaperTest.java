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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the shared identifier encoding is valid, injective and decodable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IdentifierEscaperTest {

    /**
     * Alphabet biased toward escape delimiters, bad starts, whitespace, keywords and malformed UTF-16.
     */
    private static final char[] ALPHABET =
            "$0123456789 abcdefclassrecordvarNaN_π\u0000​𐀀".toCharArray();

    @Test
    @DisplayName("ten thousand seeded distinct Java names remain distinct and decode to their input")
    void mappingIsInjectiveAndDecodable() {
        final SplittableRandom random = new SplittableRandom(0xE3);
        final Map<String, String> encodedToInput = new HashMap<>();
        int accepted = 0;
        while (accepted < 10_000) {
            final String input = randomName(random);
            final String encoded = JavaNames.identifier(input);
            final String previous = encodedToInput.putIfAbsent(encoded, input);
            if (previous != null && previous.equals(input)) {
                continue;
            }
            assertThat(previous).as("collision for %s", encoded).isNull();
            assertThat(JavaNames.isValidIdentifier(encoded)).isTrue();
            assertThat(decode(encoded)).isEqualTo(input);
            accepted++;
        }
    }

    /**
     * Creates one short deterministic UTF-16 name.
     *
     * @param random the seeded source
     * @return a generated input name
     */
    @NotNull
    private static String randomName(@NotNull final SplittableRandom random) {
        final int length = random.nextInt(13);
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            result.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return result.toString();
    }

    /**
     * Decodes the public dollar escape independently of production code.
     *
     * @param encoded the valid escaped identifier
     * @return the original UTF-16 name
     */
    @NotNull
    static String decode(@NotNull final String encoded) {
        final StringBuilder result = new StringBuilder(encoded.length());
        for (int index = 0; index < encoded.length();) {
            final char character = encoded.charAt(index);
            if (character != '$') {
                result.append(character);
                index++;
                continue;
            }
            if (index + 1 == encoded.length()) {
                index++;
                continue;
            }
            if (encoded.charAt(index + 1) == '$') {
                result.append('$');
                index += 2;
                continue;
            }
            final int closing = encoded.indexOf('$', index + 1);
            assertThat(closing).as("closing dollar in %s", encoded).isGreaterThan(index + 1);
            final int codePoint = Integer.parseInt(encoded.substring(index + 1, closing), 16);
            result.appendCodePoint(codePoint);
            index = closing + 1;
        }
        return result.toString();
    }
}
