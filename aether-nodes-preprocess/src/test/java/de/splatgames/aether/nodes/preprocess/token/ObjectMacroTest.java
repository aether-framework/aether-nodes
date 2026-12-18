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

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies object-like macro validation, factories, equality, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ObjectMacroTest {

    @Test
    @DisplayName("factory supplies absent provenance and no hygiene")
    void createsDefaultDefinition() {
        final TokenSlice body = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);
        final ObjectMacro macro = ObjectMacro.of("A", body);

        assertAll(
                () -> assertThat(macro.name()).isEqualTo("A"),
                () -> assertThat(macro.body()).isSameAs(body),
                () -> assertThat(macro.definition()).isNull(),
                () -> assertThat(macro.hygiene()).isSameAs(HygieneMode.NONE),
                () -> assertThat(macro.toString()).isEqualTo("ObjectMacro[A, 1 body tokens]"),
                () -> assertThat(macro.hashCode()).isEqualTo(2_975_256),
                () -> assertThat(macro).isEqualTo(ObjectMacro.of("A", body)));
    }

    @Test
    @DisplayName("constructor rejects null and empty required components")
    void rejectsInvalidComponents() {
        final TokenSlice body = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ObjectMacro(null, body, null, HygieneMode.NONE))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ObjectMacro("A", null, null, HygieneMode.NONE))
                        .withMessage("body"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ObjectMacro("A", body, null, null))
                        .withMessage("hygiene"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ObjectMacro.of("", body)));
    }
}
