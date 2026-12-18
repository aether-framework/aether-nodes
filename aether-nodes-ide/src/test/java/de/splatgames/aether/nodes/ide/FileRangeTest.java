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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies host-local half-open ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileRangeTest {

    @Test
    @DisplayName("rejects null components")
    void validatesComponents() {
        assertThatNullPointerException().isThrownBy(() -> new FileRange(null, TextRange.of(0, 0)))
                .withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> new FileRange(new FileId(0), null))
                .withMessage("range");
    }

    @Test
    @DisplayName("mixes file and both endpoints without grid collisions")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>(400_000);
        for (int file = 0; file < 20; file++) {
            for (int start = 0; start < 200; start++) {
                for (int length = 0; length < 100; length++) {
                    hashes.add(new FileRange(new FileId(file), TextRange.of(start, start + length)).hashCode());
                }
            }
        }

        assertThat(hashes).hasSize(400_000);
        assertThat(new FileRange(new FileId(3), TextRange.of(2, 5)).hashCode()).isEqualTo(-1_058_461_236);
    }

    @Test
    @DisplayName("compares components and renders a bounded literal form")
    void comparesAndRenders() {
        final FileRange range = new FileRange(new FileId(3), TextRange.of(2, 5));

        assertThat(range).isEqualTo(new FileRange(new FileId(3), TextRange.of(2, 5)));
        assertThat(range).isNotEqualTo(new FileRange(new FileId(4), TextRange.of(2, 5)));
        assertThat(range.toString()).isEqualTo("FileRange[file=3, range=[2, 5)]");
    }
}
