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

package de.splatgames.aether.nodes.emit.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/**
 * Verifies stable target order and display names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralTargetTest {

    @Test
    @DisplayName("targets retain their declared order and diagnostic display names")
    void exposesStableValues() {
        assertThat(LiteralTarget.values())
                .extracting(LiteralTarget::name, LiteralTarget::displayName)
                .containsExactly(
                        tuple("JAVA", "Java"),
                        tuple("C", "C"),
                        tuple("JS", "JavaScript"),
                        tuple("LLVM_IR", "LLVM IR"),
                        tuple("WAT", "WebAssembly text"));
    }
}
