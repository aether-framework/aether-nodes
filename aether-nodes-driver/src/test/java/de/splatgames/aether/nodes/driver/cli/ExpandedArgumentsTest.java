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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expanded argument copying, shape, and convenience origins.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpandedArgumentsTest {

    @Test
    @DisplayName("of assigns command-line origins in original order")
    void createsCommandLineOrigins() {
        final ExpandedArguments arguments = ExpandedArguments.of(List.of("a", "b"));
        assertAll(
                () -> assertThat(arguments.arguments()).containsExactly("a", "b"),
                () -> assertThat(arguments.origins()).containsExactly(
                        new ValueOrigin.CommandLine(0), new ValueOrigin.CommandLine(1)),
                () -> assertThat(arguments.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("the canonical constructor copies both lists")
    void copiesLists() {
        final List<String> text = new ArrayList<>(List.of("a"));
        final List<ValueOrigin> origins = new ArrayList<>(List.of(new ValueOrigin.Api()));
        final ExpandedArguments arguments = new ExpandedArguments(text, origins, DiagnosticList.empty());
        text.add("b");
        origins.add(new ValueOrigin.Api());
        assertAll(
                () -> assertThat(arguments.arguments()).containsExactly("a"),
                () -> assertThat(arguments.origins()).containsExactly(new ValueOrigin.Api()),
                () -> assertThatThrownBy(() -> arguments.arguments().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("parallel argument and origin lists must have equal sizes")
    void rejectsSizeMismatch() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ExpandedArguments(
                        List.of("a"), List.of(), DiagnosticList.empty()))
                .withMessageContaining("1 != 0");
    }

    @Test
    @DisplayName("null components and elements are rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ExpandedArguments.of(null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExpandedArguments(
                        null, List.of(), DiagnosticList.empty())).withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExpandedArguments(
                        List.of(), null, DiagnosticList.empty())).withMessage("origins"),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExpandedArguments(
                        List.of(), List.of(), null)).withMessage("diagnostics"));
    }
}
