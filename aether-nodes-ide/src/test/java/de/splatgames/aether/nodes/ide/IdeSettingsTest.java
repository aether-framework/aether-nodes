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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable sorted IDE settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IdeSettingsTest {

    @Test
    @DisplayName("validates dotted keys and nullable lookups")
    void validatesKeys() {
        for (final String key : new String[]{"", ".a", "a.", "a..b"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> IdeSettings.of(Map.of(key, "value")))
                    .withMessage("invalid settings key: " + key);
        }
        assertThatNullPointerException().isThrownBy(() -> IdeSettings.of(null)).withMessage("values");
        assertThatNullPointerException().isThrownBy(() -> IdeSettings.empty().find(null)).withMessage("key");

        final Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "value");
        assertThatNullPointerException().isThrownBy(() -> IdeSettings.of(nullKey)).withMessage("key");
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("a", null);
        assertThatNullPointerException().isThrownBy(() -> IdeSettings.of(nullValue)).withMessage("values[a]");
    }

    @Test
    @DisplayName("copies entries into natural key order")
    void copiesAndSorts() {
        final Map<String, String> input = new LinkedHashMap<>();
        input.put("b", "2");
        input.put("a", "1");
        final IdeSettings settings = IdeSettings.of(input);
        input.clear();

        assertThat(settings.values()).containsExactly(Map.entry("a", "1"), Map.entry("b", "2"));
        assertThat(settings.find("a")).isEqualTo("1");
        assertThat(settings.find("missing")).isNull();
        assertThatThrownBy(() -> settings.values().put("c", "3"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("compares and hashes keys and values independently")
    void comparesAndHashes() {
        final IdeSettings first = IdeSettings.of(Map.of("a", "1", "b", "2"));
        final IdeSettings equal = IdeSettings.of(Map.of("b", "2", "a", "1"));
        final IdeSettings transposed = IdeSettings.of(Map.of("a", "2", "b", "1"));

        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal).isNotEqualTo(transposed);
        assertThat(first.hashCode()).isNotEqualTo(transposed.hashCode());
        assertThat(IdeSettings.empty().toString()).isEqualTo("IdeSettings[size=0]");
        assertThat(first.toString()).isEqualTo("IdeSettings[size=2]");
    }
}
