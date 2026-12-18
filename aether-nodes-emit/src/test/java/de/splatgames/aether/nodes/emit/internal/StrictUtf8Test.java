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

package de.splatgames.aether.nodes.emit.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict UTF-8 encoding and malformed UTF-16 locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StrictUtf8Test {

    @Test
    @DisplayName("strict encoding equals the JDK encoder for seeded well-formed strings")
    void matchesJdkForWellFormedStrings() {
        final SplittableRandom random = new SplittableRandom(0xE3);
        for (int sample = 0; sample < 1_000; sample++) {
            final String value = validString(random, random.nextInt(80));
            assertThat(StrictUtf8.encode(value))
                    .as("sample %s", sample)
                    .containsExactly(value.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    @DisplayName("firstLoneSurrogate returns the first malformed UTF-16 index")
    void locatesFirstLoneSurrogate() {
        assertAll(
                () -> assertThat(StrictUtf8.firstLoneSurrogate("a😀b")).isEqualTo(-1),
                () -> assertThat(StrictUtf8.firstLoneSurrogate("a\uD800b")).isEqualTo(1),
                () -> assertThat(StrictUtf8.firstLoneSurrogate("a\uDC00b")).isEqualTo(1),
                () -> assertThat(StrictUtf8.firstLoneSurrogate("\uDC00\uD800")).isZero(),
                () -> assertThat(StrictUtf8.firstLoneSurrogate("x\uD800")).isEqualTo(1));
    }

    @Test
    @DisplayName("encode rejects each lone-surrogate shape with its code unit and index")
    void rejectsLoneSurrogates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StrictUtf8.encode("abc\uD800"))
                        .withMessage("value contains a lone surrogate U+D800 at index 3"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StrictUtf8.encode("x\uDC00y"))
                        .withMessage("value contains a lone surrogate U+DC00 at index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StrictUtf8.encode("\uDC00\uD800"))
                        .withMessage("value contains a lone surrogate U+DC00 at index 0"));
    }

    @Test
    @DisplayName("operations reject null inputs by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StrictUtf8.firstLoneSurrogate(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StrictUtf8.encode(null))
                        .withMessage("value"));
    }

    /**
     * Creates a seeded well-formed UTF-16 string with ASCII, BMP and supplementary values.
     *
     * @param random the deterministic source
     * @param codePoints the number of scalar values
     * @return a well-formed string
     */
    @NotNull
    private static String validString(@NotNull final SplittableRandom random, final int codePoints) {
        final StringBuilder result = new StringBuilder(codePoints * 2);
        for (int index = 0; index < codePoints; index++) {
            int codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            while (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            }
            result.appendCodePoint(codePoint);
        }
        return result.toString();
    }
}
