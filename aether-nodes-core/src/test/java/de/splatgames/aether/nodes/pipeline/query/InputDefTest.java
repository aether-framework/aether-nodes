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

package de.splatgames.aether.nodes.pipeline.query;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies input-definition identity, defaults, loading and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputDefTest {

    @Test
    @DisplayName("factory has no loader and uses structural equivalence")
    void factoryDefaults() {
        final InputDef<String, String> definition = InputDef.of("source");

        assertAll(
                () -> assertThat(definition.name()).isEqualTo("source"),
                () -> assertThat(definition.loader()).isNull(),
                () -> assertThat(definition.equivalent("x", "x")).isTrue(),
                () -> assertThat(definition.equivalent("x", "y")).isFalse(),
                () -> assertThat(definition.toString()).isEqualTo("InputDef[source]"));
    }

    @Test
    @DisplayName("builders are reusable and allocate distinct identities and indices")
    void builderIsReusable() {
        final InputDef.Builder<String, String> builder = InputDef.<String, String>builder("source")
                .loader(key -> key)
                .equivalence(String::equalsIgnoreCase);
        final InputDef<String, String> first = builder.build();
        final InputDef<String, String> second = builder.build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(second.index()).isGreaterThan(first.index()),
                () -> assertThat(first.loader()).isNotNull(),
                () -> assertThat(first.equivalent("A", "a")).isTrue());
    }

    @Test
    @DisplayName("factory and builder reject invalid arguments")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> InputDef.of(null)).withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InputDef.of("\n"))
                        .withMessage("an input name must not be blank"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputDef.builder("source").loader(null))
                        .withMessage("loader"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputDef.builder("source").equivalence(null))
                        .withMessage("equivalence"));
    }
}
