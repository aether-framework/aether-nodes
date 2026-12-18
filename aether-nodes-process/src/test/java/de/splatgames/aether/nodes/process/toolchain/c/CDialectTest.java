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

package de.splatgames.aether.nodes.process.toolchain.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the open C dialect values and compiler spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CDialectTest {

    @Test
    @DisplayName("declares C11 and C17 in order with GNU-style arguments")
    void declaresDialects() {
        assertThat(CDialect.values()).containsExactly(CDialect.C11, CDialect.C17);
        assertThat(CDialect.C11.argument()).isEqualTo("-std=c11");
        assertThat(CDialect.C17.argument()).isEqualTo("-std=c17");
    }
}
