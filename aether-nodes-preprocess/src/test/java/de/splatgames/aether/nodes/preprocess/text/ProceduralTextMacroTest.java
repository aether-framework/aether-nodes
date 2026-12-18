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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.MacroResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies procedural macro factory validation and stable presentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProceduralTextMacroTest {

    @Test
    @DisplayName("factory exposes the validated name without a definition")
    void createsProgrammaticMacro() {
        final ProceduralTextMacro macro = ProceduralTextMacro.of(
                "upper", (invocation, out) -> MacroResult.expanded());
        final ProceduralTextMacro longName = ProceduralTextMacro.of(
                "n".repeat(100), (invocation, out) -> MacroResult.expanded());

        assertAll(
                () -> assertThat(macro.name()).isEqualTo("upper"),
                () -> assertThat(macro.definition()).isNull(),
                () -> assertThat(macro.toString()).isEqualTo("ProceduralTextMacro[upper]"),
                () -> assertThat(longName.toString())
                        .isEqualTo("ProceduralTextMacro[" + "n".repeat(64) + "...]")
        );
    }

    @Test
    @DisplayName("factory rejects invalid names and null expanders")
    void validatesFactoryArguments() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ProceduralTextMacro.of("9upper", (invocation, out) -> MacroResult.expanded()));
        assertThatNullPointerException()
                .isThrownBy(() -> ProceduralTextMacro.of("upper", null));
    }
}
