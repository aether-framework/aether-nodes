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

package de.splatgames.aether.nodes.ide.completion;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the details that are loaded for a selected completion item.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CompletionDetailsTest {

    @Test
    @DisplayName("both parts are optional and set independently")
    void setsParts() {
        final CompletionDetails none = CompletionDetails.of();
        final CompletionDetails both = none.withDetail("int").withDocumentation(Markup.plaintext("a port"));

        assertThat(none.detail()).isNull();
        assertThat(none.documentation()).isNull();
        assertThat(both.detail()).isEqualTo("int");
        assertThat(both.documentation()).isEqualTo(Markup.plaintext("a port"));
        assertThat(both)
                .isEqualTo(CompletionDetails.of().withDocumentation(Markup.plaintext("a port")).withDetail("int"))
                .hasSameHashCodeAs(
                        CompletionDetails.of().withDocumentation(Markup.plaintext("a port")).withDetail("int"))
                .isNotEqualTo(none)
                .isNotEqualTo(none.withDetail("int"))
                .isNotEqualTo(null);
        assertThat(none.withDetail("int").hashCode()).isNotEqualTo(none.withDetail("long").hashCode());
    }

    @Test
    @DisplayName("the description names the present parts without their content")
    void describesWithoutContent() {
        assertThat(CompletionDetails.of().withDetail("secret"))
                .hasToString("CompletionDetails[detail=true, documentation=false]");
    }

    @Test
    @DisplayName("null parts are rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> CompletionDetails.of().withDetail(null))
                .withMessage("detail");
        assertThatNullPointerException().isThrownBy(() -> CompletionDetails.of().withDocumentation(null))
                .withMessage("documentation");
    }
}
