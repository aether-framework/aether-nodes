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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed procedural-macro result variants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroResultTest {

    @Test
    @DisplayName("expanded returns one shared value equal to a fresh expanded record")
    void returnsSharedExpandedValue() {
        final MacroResult first = MacroResult.expanded();
        final MacroResult second = MacroResult.expanded();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first).isEqualTo(new MacroResult.Expanded()),
                () -> assertThat(describe(first)).isEqualTo("expanded"));
    }

    @Test
    @DisplayName("failed requires a proof and proof values compare by type")
    void validatesFailedProof() {
        final ErrorReported firstProof = Diagnostics.create().error("first");
        final ErrorReported secondProof = Diagnostics.create().error("second");
        final MacroResult.Failed first = new MacroResult.Failed(firstProof);
        final MacroResult.Failed second = new MacroResult.Failed(secondProof);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(describe(first)).isEqualTo("failed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new MacroResult.Failed(null))
                        .withMessage("proof"));
    }

    /**
     * Exercises an exhaustive switch over the frozen result set.
     *
     * @param result the result to describe
     * @return the selected variant name
     */
    @NotNull
    private static String describe(@NotNull final MacroResult result) {
        return switch (result) {
            case MacroResult.Expanded _ -> "expanded";
            case MacroResult.Failed _ -> "failed";
        };
    }
}
