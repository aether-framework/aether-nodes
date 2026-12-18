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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies semantic style-role declaration order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StyleRoleTest {

    @Test
    @DisplayName("style roles retain their complete declaration order")
    void exposesRolesInOrder() {
        assertThat(StyleRole.values()).containsExactly(
                StyleRole.ERROR, StyleRole.WARNING, StyleRole.INFO, StyleRole.HINT, StyleRole.BUG,
                StyleRole.NOTE, StyleRole.HELP, StyleRole.HEADER_MESSAGE, StyleRole.TITLE,
                StyleRole.CODE, StyleRole.SYMBOL, StyleRole.TYPE, StyleRole.KEYWORD, StyleRole.PATH,
                StyleRole.NUMBER, StyleRole.LINE_NUMBER, StyleRole.GUTTER, StyleRole.PRIMARY_UNDERLINE,
                StyleRole.SECONDARY_UNDERLINE, StyleRole.ESCAPE, StyleRole.INSERTION, StyleRole.DELETION);
    }
}
