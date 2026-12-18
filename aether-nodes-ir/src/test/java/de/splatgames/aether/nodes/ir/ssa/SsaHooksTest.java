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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Verifies the callback interface's lambda shape and no-op notifications.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaHooksTest {

    @Test
    @DisplayName("a lambda implements the single required callback")
    void acceptsLambda() {
        final SsaHooks<String, Object> hooks = (variable, block, cfg) -> new ValueId(7);

        assertThat(identity(hooks)).isSameAs(hooks);
    }

    @Test
    @DisplayName("default parameter notifications do nothing")
    void defaultNotificationsDoNothing() {
        final SsaHooks<String, Object> hooks = (variable, block, cfg) -> new ValueId(7);

        assertDoesNotThrow(() -> {
            hooks.parameterAdded("value", new BlockId(1), new ValueId(2));
            hooks.parameterRemoved(new ValueId(2), new ValueId(3));
        });
    }

    /**
     * Accepts a hook without requiring an anonymous class.
     *
     * @param hooks the callback to return
     * @return the same callback instance
     */
    @NotNull
    private static SsaHooks<String, Object> identity(@NotNull final SsaHooks<String, Object> hooks) {
        return hooks;
    }
}
