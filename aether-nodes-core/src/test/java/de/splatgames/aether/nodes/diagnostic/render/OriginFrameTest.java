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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.Span;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies origin-frame component validation and structural hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OriginFrameTest {

    @Test
    @DisplayName("kind and name are required while optional spans remain absent")
    void validatesRequiredComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OriginFrame(null, null, null, "name", false))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OriginFrame(OriginKind.SYNTHETIC, null, null, null, false))
                        .withMessage("name"),
                () -> assertThat(new OriginFrame(OriginKind.SYNTHETIC, null, null, "generated", false).site())
                        .isNull());
    }

    @Test
    @DisplayName("frames differing only in site retain distinct hashes")
    void hashesDistinctSitesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 512; index++) {
            hashes.add(new OriginFrame(
                    OriginKind.INCLUDED, Span.of(0, index, index + 1), null, "same", false).hashCode());
        }

        assertThat(hashes).hasSize(512);
    }
}
