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

package de.splatgames.aether.nodes.diagnostic.report;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stash-key bounds, null rejection and record value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StashKeyTest {

    @Test
    @DisplayName("names at both documented length bounds are accepted")
    void acceptsLengthBounds() {
        final StashKey shortest = new StashKey("x");
        final StashKey longest = new StashKey("x".repeat(128));

        assertAll(
                () -> assertThat(shortest.name()).isEqualTo("x"),
                () -> assertThat(longest.name()).hasSize(128));
    }

    @Test
    @DisplayName("null empty and overlong names are rejected")
    void rejectsInvalidNames() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new StashKey(null))
                        .withMessageContaining("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new StashKey(""))
                        .withMessageContaining("1 through 128"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new StashKey("x".repeat(129)))
                        .withMessageContaining("129"));
    }

    @Test
    @DisplayName("equal names have record equality and a descriptive string")
    void usesRecordSemantics() {
        final StashKey first = new StashKey("parse");
        final StashKey second = new StashKey("parse");

        assertAll(
                () -> assertThat(first).isEqualTo(second).hasSameHashCodeAs(second),
                () -> assertThat(first.toString()).isEqualTo("StashKey[name=parse]"));
    }
}
