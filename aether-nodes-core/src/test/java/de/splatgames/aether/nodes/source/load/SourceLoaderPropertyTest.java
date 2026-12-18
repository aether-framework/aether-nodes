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

package de.splatgames.aether.nodes.source.load;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Checks strict Unicode decoding against seeded JDK encoding round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLoaderPropertyTest {

    /**
     * Exact Unicode charsets exercised by every generated string.
     */
    @NotNull
    private static final Charset[] CHARSETS = {
            StandardCharsets.UTF_8,
            StandardCharsets.UTF_16LE,
            StandardCharsets.UTF_16BE,
            Charset.forName("UTF-32LE"),
            Charset.forName("UTF-32BE")
    };

    @Test
    @DisplayName("ten thousand seeded Unicode strings round-trip with and without matching marks")
    void unicodeRoundTripsAcrossExactCharsetsAndPolicies() {
        final SplittableRandom random = new SplittableRandom(0x5EEDL);
        for (int sample = 0; sample < 10_000; sample++) {
            final String value = randomString(random);
            for (final Charset charset : CHARSETS) {
                final byte[] plain = value.getBytes(charset);
                final byte[] marked = prefix(mark(charset), plain);

                assertDecoded(value, charset, 0, SourceLoader.strict()
                        .withCharset(charset)
                        .decode("plain", plain));
                assertDecoded(value, charset, mark(charset).length, SourceLoader.strict()
                        .withCharset(charset)
                        .decode("marked", marked));
                assertDecoded(value, charset, 0, SourceLoader.strict()
                        .withCharset(charset)
                        .withBomPolicy(BomPolicy.DETECT)
                        .decode("plain-detect", plain));
                assertDecoded(value, charset, mark(charset).length, SourceLoader.strict()
                        .withBomPolicy(BomPolicy.DETECT)
                        .decode("marked-detect", marked));
            }
        }
    }

    @NotNull
    private static String randomString(@NotNull final SplittableRandom random) {
        final int length = random.nextInt(25);
        final StringBuilder value = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            int codePoint;
            do {
                codePoint = index == 0
                        ? random.nextInt(0x20, 0x7F)
                        : random.nextInt(Character.MAX_CODE_POINT + 1);
            } while (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE);
            value.appendCodePoint(codePoint);
        }
        return value.toString();
    }

    private static void assertDecoded(@NotNull final String expected, @NotNull final Charset charset,
                                      final int bomLength, @NotNull final LoadResult result) {
        assertThat(result).isInstanceOf(LoadResult.Loaded.class);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) result;
        assertAll(
                () -> assertThat(loaded.text().asString()).isEqualTo(expected),
                () -> assertThat(loaded.text().bomLength()).isEqualTo(bomLength),
                () -> assertThat(loaded.charset()).isEqualTo(charset),
                () -> assertThat(loaded.replacedMalformedInput()).isFalse());
    }

    @NotNull
    private static byte[] mark(@NotNull final Charset charset) {
        return switch (charset.name()) {
            case "UTF-8" -> new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            case "UTF-16LE" -> new byte[]{(byte) 0xFF, (byte) 0xFE};
            case "UTF-16BE" -> new byte[]{(byte) 0xFE, (byte) 0xFF};
            case "UTF-32LE" -> new byte[]{(byte) 0xFF, (byte) 0xFE, 0, 0};
            case "UTF-32BE" -> new byte[]{0, 0, (byte) 0xFE, (byte) 0xFF};
            default -> throw new AssertionError("unexpected charset " + charset);
        };
    }

    @NotNull
    private static byte[] prefix(@NotNull final byte[] prefix, @NotNull final byte[] contents) {
        final byte[] combined = new byte[prefix.length + contents.length];
        System.arraycopy(prefix, 0, combined, 0, prefix.length);
        System.arraycopy(contents, 0, combined, prefix.length, contents.length);
        return combined;
    }
}
