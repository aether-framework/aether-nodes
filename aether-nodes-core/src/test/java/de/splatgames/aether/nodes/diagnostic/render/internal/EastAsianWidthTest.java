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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.TextWidth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated East Asian width table structure and Unicode-version guard values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EastAsianWidthTest {

    @Test
    @DisplayName("generated ranges are sorted disjoint merged and cover their boundaries")
    void generatedRangesAreCanonical() {
        assertThat(EastAsianWidth.rangeCount()).isEqualTo(122);
        for (int index = 0; index < EastAsianWidth.rangeCount(); index++) {
            final int start = EastAsianWidth.rangeStart(index);
            final int end = EastAsianWidth.rangeEnd(index);
            assertThat(start).isLessThanOrEqualTo(end);
            assertThat(EastAsianWidth.isWide(start)).isTrue();
            assertThat(EastAsianWidth.isWide(end)).isTrue();
            if (index > 0) {
                assertThat(start).isGreaterThan(EastAsianWidth.rangeEnd(index - 1) + 1);
            }
        }
    }

    @Test
    @DisplayName("range edges distinguish the first wide block from its predecessor")
    void classifiesFirstRangeBoundary() {
        assertAll(
                () -> assertThat(EastAsianWidth.isWide(0x10FF)).isFalse(),
                () -> assertThat(EastAsianWidth.isWide(0x1100)).isTrue(),
                () -> assertThat(EastAsianWidth.isWide(0x115F)).isTrue(),
                () -> assertThat(EastAsianWidth.isWide(0x1160)).isFalse());
    }

    @Test
    @DisplayName("build JDK Unicode version remains 16.0 so the generated table is current")
    void buildJdkMatchesGeneratedUnicodeVersion() {
        assertAll(
                () -> assertThat(Character.isDefined(0x0897)).isTrue(),
                () -> assertThat(Character.isDefined(0x20C1)).isFalse(),
                () -> assertThat(TextWidth.unicodeVersion()).isEqualTo("16.0"));
    }
}
