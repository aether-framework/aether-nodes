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

package de.splatgames.aether.nodes.syntax.green.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic green hashing and unsigned packed metadata extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenHashTest {

    @Test
    @DisplayName("mix reproduces the specified deterministic literal value")
    void mixesDeterministically() {
        assertAll(
                () -> assertThat(GreenHash.mix(7, "abc".hashCode())).isEqualTo(1_889_897_898),
                () -> assertThat(GreenHash.mix(7, "abc".hashCode()))
                        .isEqualTo(GreenHash.mix(7, "abc".hashCode())));
    }

    @Test
    @DisplayName("pack and unsigned extraction preserve a top stored hash bit")
    void packsNegativeMetadata() {
        final int hash = 0x80_ABCD;
        final int flags = GreenHash.FLAG_CONTAINS_ERROR | GreenHash.FLAG_SHAREABLE;
        final int packed = GreenHash.pack(hash, flags);

        assertAll(
                () -> assertThat(packed).isNegative(),
                () -> assertThat(GreenHash.hashOf(packed)).isEqualTo(hash),
                () -> assertThat(GreenHash.flagsOf(packed)).isEqualTo(3));
    }

    @Test
    @DisplayName("pack retains only the low twenty-four hash bits and low flag byte")
    void masksPackedInputs() {
        final int packed = GreenHash.pack(0x7F12_3456, 0x103);

        assertAll(
                () -> assertThat(GreenHash.hashOf(packed)).isEqualTo(0x12_3456),
                () -> assertThat(GreenHash.flagsOf(packed)).isEqualTo(3));
    }
}
