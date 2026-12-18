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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered copied registration lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspRegistrationParamsTest {

    @Test
    @DisplayName("registration parameters copy, preserve, and bound their list")
    void copiesAndBoundsRegistrations() {
        final List<LspRegistration> source = new ArrayList<>();
        source.add(new LspRegistration("1", "a", null));
        final LspRegistrationParams value = new LspRegistrationParams(source);
        source.add(new LspRegistration("2", "b", null));

        assertAll(
                () -> assertThat(value.registrations()).hasSize(1),
                () -> assertThatThrownBy(() -> value.registrations().add(new LspRegistration("3", "c", null)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(LspRegistrationParams.CODEC.decode(LspRegistrationParams.CODEC.encode(value)))
                        .isEqualTo(value),
                () -> assertThat(new LspRegistrationParams(List.of(
                                new LspRegistration("1", "a", null),
                                new LspRegistration("2", "b", null),
                                new LspRegistration("3", "c", null),
                                new LspRegistration("4", "d", null))).toString())
                        .contains("...(4 items)"));
    }

    @Test
    @DisplayName("registration parameters bound a document-sized registration identifier")
    void boundsDocumentSizedRegistrationIdentifier() {
        final LspRegistrationParams value = new LspRegistrationParams(
                List.of(new LspRegistration("x".repeat(1_000_000), "method", null)));

        assertThat(value.toString()).hasSizeLessThan(450);
    }
}
