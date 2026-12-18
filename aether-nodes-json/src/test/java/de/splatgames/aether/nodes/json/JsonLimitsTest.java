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

package de.splatgames.aether.nodes.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable JSON reader limits and all configured bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLimitsTest {

    @Test
    @DisplayName("defaults are shared and expose every literal default")
    void exposesDefaults() {
        final JsonLimits limits = JsonLimits.defaults();
        assertAll(
                () -> assertThat(limits).isSameAs(JsonLimits.defaults()),
                () -> assertThat(limits.maxDepth()).isEqualTo(512),
                () -> assertThat(limits.maxLength()).isEqualTo(67_108_864),
                () -> assertThat(limits.maxNumberLength()).isEqualTo(1_024),
                () -> assertThat(limits.duplicateKeys()).isSameAs(DuplicateKeyPolicy.REJECT),
                () -> assertThat(limits.toString()).isEqualTo(
                        "JsonLimits[maxDepth=512, maxLength=67108864, maxNumberLength=1024, duplicateKeys=REJECT]"));
    }

    @Test
    @DisplayName("withers accept both endpoints and reject one outside each range")
    void validatesWitherRanges() {
        final JsonLimits defaults = JsonLimits.defaults();
        assertAll(
                () -> assertThat(defaults.withMaxDepth(1).maxDepth()).isEqualTo(1),
                () -> assertThat(defaults.withMaxDepth(100_000).maxDepth()).isEqualTo(100_000),
                () -> assertThat(defaults.withMaxLength(0).maxLength()).isZero(),
                () -> assertThat(defaults.withMaxLength(Integer.MAX_VALUE).maxLength())
                        .isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(defaults.withMaxNumberLength(1).maxNumberLength()).isEqualTo(1),
                () -> assertThat(defaults.withMaxNumberLength(100_000).maxNumberLength()).isEqualTo(100_000));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withMaxDepth(0));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withMaxDepth(100_001));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withMaxLength(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withMaxNumberLength(0));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withMaxNumberLength(100_001));
        assertThatNullPointerException().isThrownBy(() -> defaults.withDuplicateKeys(null));
    }

    @Test
    @DisplayName("equality and deterministic hashing include every field")
    void comparesEveryField() {
        final JsonLimits base = JsonLimits.defaults();
        final List<JsonLimits> values = List.of(
                base,
                base.withMaxDepth(511),
                base.withMaxLength(100),
                base.withMaxNumberLength(100),
                base.withDuplicateKeys(DuplicateKeyPolicy.LAST_WINS));
        assertThat(values).doesNotHaveDuplicates();
        assertThat(values.stream().map(JsonLimits::hashCode)).doesNotHaveDuplicates();
        assertThat(base).isEqualTo(JsonLimits.defaults()).isNotEqualTo(null).isNotEqualTo("limits");
    }
}
