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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provider-selection value validation and closed pattern matching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProviderSelectionTest {

    @Test
    @DisplayName("selection records reject null components by component name")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatThrownBy(() -> new ProviderSelection.Selected(null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("provider"),
                () -> assertThatThrownBy(() -> new ProviderSelection.Problem(null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("diagnostic"));
    }

    @Test
    @DisplayName("the sealed result supports an exhaustive pattern switch")
    void supportsExhaustiveSwitch() {
        final ProviderSelection selected = new ProviderSelection.Selected(new TestProviders.Calc());
        final Diagnostic diagnostic = Diagnostic.builder(
                DriverCodes.NO_COMPILER_PROVIDER,
                DriverCodes.NO_COMPILER_PROVIDER.template().bind()).build();
        final ProviderSelection problem = new ProviderSelection.Problem(diagnostic);

        assertAll(
                () -> assertThat(describe(selected)).isEqualTo("calc"),
                () -> assertThat(describe(problem)).isEqualTo("AN0875"));
    }

    /**
     * Proves the permitted selection set is exhaustive at compile time.
     *
     * @param selection selection value
     * @return selected language or problem code
     */
    @NotNull
    private static String describe(@NotNull final ProviderSelection selection) {
        return switch (selection) {
            case ProviderSelection.Selected selected -> selected.provider().language();
            case ProviderSelection.Problem problem -> problem.diagnostic().code().id();
        };
    }
}
