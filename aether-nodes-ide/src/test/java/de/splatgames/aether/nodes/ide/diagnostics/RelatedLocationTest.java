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

package de.splatgames.aether.nodes.ide.diagnostics;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies host-local related diagnostic locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RelatedLocationTest {

    @Test
    @DisplayName("accepts empty messages and compares both components")
    void comparesComponents() {
        final FileRange range = new FileRange(new FileId(2), TextRange.of(3, 5));
        final RelatedLocation location = new RelatedLocation(range, "");

        assertThat(location).isEqualTo(new RelatedLocation(range, ""))
                .hasSameHashCodeAs(new RelatedLocation(range, ""));
        assertThat(location).isNotEqualTo(new RelatedLocation(range, "secondary"));
        assertThat(new RelatedLocation(range, "x".repeat(10_000)).toString())
                .isEqualTo("RelatedLocation[location=FileRange[file=2, range=[3, 5)], messageLength=10000]");
    }

    @Test
    @DisplayName("rejects null components")
    void rejectsNulls() {
        final FileRange range = new FileRange(new FileId(0), TextRange.of(0, 0));

        assertThatNullPointerException().isThrownBy(() -> new RelatedLocation(null, "")).withMessage("location");
        assertThatNullPointerException().isThrownBy(() -> new RelatedLocation(range, null)).withMessage("message");
    }
}
