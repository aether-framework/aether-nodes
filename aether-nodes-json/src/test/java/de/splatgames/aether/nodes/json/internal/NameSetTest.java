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

package de.splatgames.aether.nodes.json.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies small-array and promoted duplicate-name tracking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSetTest {

    @Test
    @DisplayName("detects duplicates before and after promotion at the ninth distinct name")
    void detectsDuplicatesAcrossPromotion() {
        final NameSet names = new NameSet();
        for (int index = 0; index < 9; index++) {
            assertThat(names.add("name" + index)).isTrue();
        }
        assertThat(names.add("name7")).isFalse();
        assertThat(names.add("name9")).isTrue();
    }

    @Test
    @DisplayName("clear makes the set reusable and null names are rejected")
    void clearsForReuse() {
        final NameSet names = new NameSet();
        assertThat(names.add("a")).isTrue();
        names.clear();
        assertThat(names.add("a")).isTrue();
        assertThatNullPointerException().isThrownBy(() -> names.add(null)).withMessage("name");
    }
}
