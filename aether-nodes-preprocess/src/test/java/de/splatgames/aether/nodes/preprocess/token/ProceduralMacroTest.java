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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the object-like procedural macro factory and default metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProceduralMacroTest {

    @Test
    @DisplayName("object-like factory captures only the name and callback")
    void createsObjectLikeMacro() {
        final ProceduralMacro first = ProceduralMacro.objectLike("LINE", (invocation, out) -> MacroResult.expanded());
        final ProceduralMacro second = ProceduralMacro.objectLike("LINE", (invocation, out) -> MacroResult.expanded());

        assertAll(
                () -> assertThat(first.name()).isEqualTo("LINE"),
                () -> assertThat(first.shape()).isSameAs(InvocationShape.OBJECT_LIKE),
                () -> assertThat(first.introducer()).isNull(),
                () -> assertThat(first.definition()).isNull(),
                () -> assertThat(first.hygiene()).isSameAs(HygieneMode.NONE),
                () -> assertThat(first.toString()).isEqualTo("ProceduralMacro[LINE]"),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isNotEqualTo(second));
    }

    @Test
    @DisplayName("object-like factory rejects null and empty inputs")
    void rejectsInvalidFactoryInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProceduralMacro.objectLike(null,
                                (invocation, out) -> MacroResult.expanded()))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProceduralMacro.objectLike("X", null))
                        .withMessage("body"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProceduralMacro.objectLike("",
                                (invocation, out) -> MacroResult.expanded())));
    }
}
