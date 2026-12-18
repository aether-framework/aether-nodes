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

package de.splatgames.aether.nodes.control;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the frozen control-exception hierarchy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ControlExceptionTest {

    @Test
    @DisplayName("ControlException is sealed to cancellation and budget exhaustion")
    void hasFrozenPermittedSet() {
        final Set<Class<?>> permitted = Set.of(ControlException.class.getPermittedSubclasses());

        assertAll(
                () -> assertThat(ControlException.class.isSealed()).isTrue(),
                () -> assertThat(permitted)
                        .containsExactlyInAnyOrder(CancelledException.class, BudgetExceededException.class));
    }

    @Test
    @DisplayName("cancellation remains extensible while budget exhaustion is final")
    void hasIntendedSubtypeModifiers() {
        assertAll(
                () -> assertThat(CancelledException.class.isSealed()).isFalse(),
                () -> assertThat(Modifier.isFinal(CancelledException.class.getModifiers())).isFalse(),
                () -> assertThat(Modifier.isFinal(BudgetExceededException.class.getModifiers())).isTrue());
    }
}
