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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies standalone and source-unit signature input ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureInputTest {

    @Test
    @DisplayName("standalone text exposes the complete zero-based range")
    void exposesStandaloneText() {
        final SignatureInput input = SignatureInput.of("int value");

        assertAll(
                () -> assertThat(input.text()).isEqualTo("int value"),
                () -> assertThat(input.unit()).isNull(),
                () -> assertThat(input.sourceMap()).isNull(),
                () -> assertThat(input.start()).isZero(),
                () -> assertThat(input.end()).isEqualTo(9),
                () -> assertThat(input.length()).isEqualTo(9),
                () -> assertThat(input.toString()).isEqualTo("SignatureInput[<signature> 0..9]"));
    }

    @Test
    @DisplayName("unit inputs retain owner identity and host offsets without reading text")
    void exposesUnitRange() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("Host.java", "prefix int suffix"));
        final SignatureInput input = SignatureInput.of(map, unit, 7, 10);

        assertAll(
                () -> assertThat(input.text()).isNull(),
                () -> assertThat(input.unit()).isSameAs(unit),
                () -> assertThat(input.sourceMap()).isSameAs(map),
                () -> assertThat(input.start()).isEqualTo(7),
                () -> assertThat(input.end()).isEqualTo(10),
                () -> assertThat(input.length()).isEqualTo(3),
                () -> assertThat(input.toString()).isEqualTo("SignatureInput[Host.java 7..10]"));
    }

    @Test
    @DisplayName("unit inputs reject foreign maps and invalid half-open ranges")
    void rejectsForeignMapsAndRanges() {
        final SourceMap first = SourceMap.create();
        final SourceUnit unit = first.addRoot(SourceText.of("Host.java", "abc"));
        final SourceMap second = SourceMap.create();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureInput.of(second, unit, 0, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> SignatureInput.of(first, unit, -1, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> SignatureInput.of(first, unit, 2, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> SignatureInput.of(first, unit, 0, 4)));
    }

    @Test
    @DisplayName("reference arguments reject null")
    void rejectsNullArguments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("Host.java", "abc"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureInput.of((String) null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureInput.of(null, unit, 0, 1))
                        .withMessage("map"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureInput.of(map, null, 0, 1))
                        .withMessage("unit"));
    }
}
