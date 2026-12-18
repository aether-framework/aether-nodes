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

package de.splatgames.aether.nodes.ide.structure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the closed protocol-mirroring symbol-kind order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SymbolKindTest {

    @Test
    @DisplayName("keeps protocol values one through twenty six")
    void keepsStableOrder() {
        assertThat(SymbolKind.values()).containsExactly(
                SymbolKind.FILE, SymbolKind.MODULE, SymbolKind.NAMESPACE, SymbolKind.PACKAGE, SymbolKind.CLASS,
                SymbolKind.METHOD, SymbolKind.PROPERTY, SymbolKind.FIELD, SymbolKind.CONSTRUCTOR, SymbolKind.ENUM,
                SymbolKind.INTERFACE, SymbolKind.FUNCTION, SymbolKind.VARIABLE, SymbolKind.CONSTANT, SymbolKind.STRING,
                SymbolKind.NUMBER, SymbolKind.BOOLEAN, SymbolKind.ARRAY, SymbolKind.OBJECT, SymbolKind.KEY,
                SymbolKind.NULL, SymbolKind.ENUM_MEMBER, SymbolKind.STRUCT, SymbolKind.EVENT, SymbolKind.OPERATOR,
                SymbolKind.TYPE_PARAMETER);
        assertThat(SymbolKind.FILE.ordinal() + 1).isEqualTo(1);
        assertThat(SymbolKind.TYPE_PARAMETER.ordinal() + 1).isEqualTo(26);
    }
}
