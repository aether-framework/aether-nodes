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

package de.splatgames.aether.nodes.tree.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity probing, stable insertion slots, removal and compaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IdentityTableTest {

    @Test
    @DisplayName("add updates an identical key without changing its insertion slot")
    void addsAndUpdatesEntries() {
        final IdentityTable table = new IdentityTable(0);
        final Object first = new Object();
        final Object second = new Object();

        final int firstOrder = table.add(first, "one");
        final int secondOrder = table.add(second, null);
        final int updatedOrder = table.add(first, "updated");

        assertAll(
                () -> assertThat(firstOrder).isZero(),
                () -> assertThat(secondOrder).isEqualTo(1),
                () -> assertThat(updatedOrder).isZero(),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.entryCount()).isEqualTo(2),
                () -> assertThat(table.orderOf(first)).isZero(),
                () -> assertThat(table.keyAt(1)).isSameAs(second),
                () -> assertThat(table.valueAt(0)).isEqualTo("updated"),
                () -> assertThat(table.valueAt(1)).isNull());
    }

    @Test
    @DisplayName("remove leaves a vacant insertion slot and compacted preserves survivor order")
    void removesAndCompacts() {
        final IdentityTable table = new IdentityTable(4);
        final Object first = new Object();
        final Object removed = new Object();
        final Object third = new Object();
        table.add(first, 1);
        table.add(removed, 2);
        table.add(third, 3);

        final boolean didRemove = table.remove(removed);
        final IdentityTable compacted = table.compacted();

        assertAll(
                () -> assertThat(didRemove).isTrue(),
                () -> assertThat(table.remove(removed)).isFalse(),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.entryCount()).isEqualTo(3),
                () -> assertThat(table.keyAt(1)).isNull(),
                () -> assertThat(table.valueAt(1)).isNull(),
                () -> assertThat(table.orderOf(removed)).isEqualTo(IdentityTable.ABSENT),
                () -> assertThat(compacted.size()).isEqualTo(2),
                () -> assertThat(compacted.entryCount()).isEqualTo(2),
                () -> assertThat(compacted.keyAt(0)).isSameAs(first),
                () -> assertThat(compacted.keyAt(1)).isSameAs(third));
    }

    @Test
    @DisplayName("growth preserves lookup and insertion order for colliding identity hashes")
    void survivesGrowthAndIdentityHashCollisions() {
        final int count = 200_000;
        final IdentityTable table = new IdentityTable(count);
        final List<Object> keys = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final Object key = new Object();
            keys.add(key);
            table.add(key, index);
        }

        for (int index = 0; index < count; index++) {
            assertThat(table.orderOf(keys.get(index))).isEqualTo(index);
            assertThat(table.valueAt(index)).isEqualTo(index);
        }
        assertThat(table.size()).isEqualTo(count);
    }

    @Test
    @DisplayName("value replacement and bounds checks use insertion-slot semantics")
    void validatesInsertionSlots() {
        final IdentityTable table = new IdentityTable(1);
        final Object key = new Object();
        table.add(key, "before");
        table.setValueAt(0, "after");

        assertAll(
                () -> assertThat(table.valueAt(0)).isEqualTo("after"),
                () -> assertThat(table.orderOf(new Object())).isEqualTo(IdentityTable.ABSENT),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.keyAt(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.valueAt(1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.setValueAt(1, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new IdentityTable(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new IdentityTable((1 << 30) + 1)));
    }
}
