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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies function-like macro snapshots, validation, equality, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionMacroTest {

    @Test
    @DisplayName("factory snapshots parameters and supplies default provenance")
    void createsDefaultDefinition() {
        final ArrayList<String> parameters = new ArrayList<>(List.of("x"));
        final TokenSlice body = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);
        final FunctionMacro macro = FunctionMacro.of("F", parameters, false, body);
        parameters.set(0, "changed");

        assertAll(
                () -> assertThat(macro.parameters()).containsExactly("x"),
                () -> assertThat(macro.definition()).isNull(),
                () -> assertThat(macro.hygiene()).isSameAs(HygieneMode.NONE),
                () -> assertThat(macro.variadic()).isFalse(),
                () -> assertThat(macro.hashCode()).isEqualTo(-2_113_584_747),
                () -> assertThat(macro.toString()).isEqualTo(
                        "FunctionMacro[F, 1 parameters, variadic=false, 1 body tokens]"));
    }

    @Test
    @DisplayName("constructor rejects null, empty, duplicate, and excessive parameters")
    void rejectsInvalidComponents() {
        final TokenSlice body = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> FunctionMacro.of(null, List.of(), false, body))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> FunctionMacro.of("F", null, false, body))
                        .withMessage("parameters"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> FunctionMacro.of("F", List.of("x", null), false, body)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FunctionMacro.of("", List.of(), false, body)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FunctionMacro.of("F", List.of(""), false, body)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FunctionMacro.of("F", List.of("x", "x"), false, body)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FunctionMacro.of("F",
                                Collections.nCopies(FunctionMacro.MAX_PARAMETERS + 1, "x"), false, body)));
    }
}
