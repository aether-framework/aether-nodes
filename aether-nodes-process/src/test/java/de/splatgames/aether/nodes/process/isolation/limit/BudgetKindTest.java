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

package de.splatgames.aether.nodes.process.isolation.limit;

import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies cooperative budget-kind protocol spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetKindTest {

    @Test
    void preservesConstantOrderAndRoundTripsWireNames() {
        assertThat(BudgetKind.values()).containsExactly(
                BudgetKind.STEPS,
                BudgetKind.CALL_DEPTH,
                BudgetKind.ALLOCATION,
                BudgetKind.OUTPUT,
                BudgetKind.CYCLE);
        final Map<BudgetKind, String> names = Map.of(
                BudgetKind.STEPS, "steps",
                BudgetKind.CALL_DEPTH, "callDepth",
                BudgetKind.ALLOCATION, "allocation",
                BudgetKind.OUTPUT, "output",
                BudgetKind.CYCLE, "cycle");
        names.forEach((kind, name) -> {
            assertThat(IsolationWire.wireName(kind)).isEqualTo(name);
            assertThat(IsolationWire.budgetKind(name)).isSameAs(kind);
        });
    }

    @Test
    void rejectsUnknownWireName() {
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> IsolationWire.budgetKind("deadline"));
    }
}
