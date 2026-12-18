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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies host-local file identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileIdTest {

    @Test
    @DisplayName("accepts non-negative dense indices")
    void validatesIndices() {
        assertThat(new FileId(0).index()).isZero();
        assertThat(new FileId(Integer.MAX_VALUE).index()).isEqualTo(Integer.MAX_VALUE);
        assertThatIllegalArgumentException().isThrownBy(() -> new FileId(-1))
                .withMessage("index must be non-negative: -1");
    }

    @Test
    @DisplayName("uses the index for equality, hashing and rendering")
    void exposesRecordValue() {
        assertThat(new FileId(3)).isEqualTo(new FileId(3)).hasSameHashCodeAs(new FileId(3));
        assertThat(new FileId(3).hashCode()).isEqualTo(3);
        assertThat(new FileId(3).toString()).isEqualTo("FileId[index=3]");
    }
}
