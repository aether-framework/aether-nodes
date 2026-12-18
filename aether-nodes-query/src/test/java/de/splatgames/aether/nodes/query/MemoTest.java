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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable memo eviction and retained metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoTest {

    @Test
    @DisplayName("eviction drops only the value and preserves every metadata field")
    void evictionPreservesMetadata() {
        final QuerySlot dependency = new QuerySlot(QueryDef.of("dependency", (context, key) -> key), "k", 0L);
        final EngineSlot[] dependencies = {dependency};
        final long[] tags = {3L};
        final Object[] values = {"side"};
        final Memo memo = new Memo("value", 4L, 2, true, dependencies, tags, values);
        memo.markVerified(7L);

        final Memo evicted = memo.evict();

        assertAll(
                () -> assertThat(evicted.evicted()).isTrue(),
                () -> assertThat(evicted.changedAt).isEqualTo(4L),
                () -> assertThat(evicted.verifiedAt()).isEqualTo(7L),
                () -> assertThat(evicted.durability).isEqualTo(2),
                () -> assertThat(evicted.untracked).isTrue(),
                () -> assertThat(evicted.deps).isSameAs(dependencies),
                () -> assertThat(evicted.tags).isSameAs(tags),
                () -> assertThat(evicted.values).isSameAs(values),
                () -> assertThat(memo.requireValue()).isEqualTo("value"));
    }

    @Test
    @DisplayName("an evicted memo rejects a second eviction and value access")
    void evictedMemoRejectsValueOperations() {
        final Memo evicted = new Memo("value", 1L, 0, false, Memo.EMPTY_DEPS, null, null).evict();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(evicted::evict)
                        .withMessage("memo is already evicted"),
                () -> assertThatIllegalStateException().isThrownBy(evicted::requireValue)
                        .withMessage("an evicted memo has no value"));
    }
}
