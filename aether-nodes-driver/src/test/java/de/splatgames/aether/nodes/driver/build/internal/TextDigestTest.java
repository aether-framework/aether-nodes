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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lossless UTF-16 source hashing and cancellation polling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDigestTest {

    @Test
    @DisplayName("hashes big-endian UTF-16 code units without surrogate replacement")
    void hashesCodeUnitsLosslessly() {
        final Digest expected = Digest.of(new byte[]{0x00, 0x41, (byte) 0xd8, 0x00, 0x00, 0x42});

        assertAll(
                () -> assertThat(TextDigest.of("A\ud800B")).isEqualTo(expected),
                () -> assertThat(TextDigest.of("A\ud800B")).isNotEqualTo(TextDigest.of("A�B")));
    }

    @Test
    @DisplayName("observes cancellation even for empty text")
    void observesCancellationForEmptyText() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatExceptionOfType(CancelledException.class)
                    .isThrownBy(() -> TextDigest.of("", source.token()));
        }
    }
}
