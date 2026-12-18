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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies host-local UTF-16 positions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FilePositionTest {

    @Test
    @DisplayName("rejects null files and negative offsets")
    void validatesComponents() {
        assertThatNullPointerException().isThrownBy(() -> new FilePosition(null, 0)).withMessage("file");
        assertThatIllegalArgumentException().isThrownBy(() -> new FilePosition(new FileId(0), -1))
                .withMessage("offset must be non-negative: -1");
    }

    @Test
    @DisplayName("mixes file and offset without grid collisions")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>(400_000);
        for (int file = 0; file < 200; file++) {
            for (int offset = 0; offset < 2_000; offset++) {
                hashes.add(new FilePosition(new FileId(file), offset).hashCode());
            }
        }

        assertThat(hashes).hasSize(400_000);
        assertThat(new FilePosition(new FileId(3), 5).hashCode()).isEqualTo(-626_627_304);
    }

    @Test
    @DisplayName("compares both components")
    void comparesComponents() {
        assertThat(new FilePosition(new FileId(1), 2)).isEqualTo(new FilePosition(new FileId(1), 2));
        assertThat(new FilePosition(new FileId(1), 2)).isNotEqualTo(new FilePosition(new FileId(2), 2));
    }
}
