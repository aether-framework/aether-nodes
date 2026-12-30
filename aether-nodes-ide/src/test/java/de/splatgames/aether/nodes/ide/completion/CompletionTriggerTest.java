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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the reasons for which a client asks for completion.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CompletionTriggerTest {

    @Test
    @DisplayName("each factory sets its kind, and only a character trigger has a character")
    void createsTriggers() {
        assertThat(CompletionTrigger.invoked().kind()).isSameAs(CompletionTrigger.Kind.INVOKED);
        assertThat(CompletionTrigger.invoked().character()).isNull();
        assertThat(CompletionTrigger.incomplete().kind()).isSameAs(CompletionTrigger.Kind.INCOMPLETE);
        assertThat(CompletionTrigger.incomplete().character()).isNull();
        assertThat(CompletionTrigger.character('.').kind()).isSameAs(CompletionTrigger.Kind.CHARACTER);
        assertThat(CompletionTrigger.character('.'))
                .isEqualTo(CompletionTrigger.character('.'))
                .hasToString("CompletionTrigger[kind=CHARACTER, character=.]")
                .isNotEqualTo(CompletionTrigger.character('['))
                .isNotEqualTo(CompletionTrigger.invoked())
                .isNotEqualTo(null);
        assertThat(CompletionTrigger.character('.').character()).isEqualTo('.');
    }

    @Test
    @DisplayName("the hash has the same value in every run")
    void hashesDeterministically() {
        assertThat(CompletionTrigger.invoked().hashCode()).isZero();
        assertThat(CompletionTrigger.character('.').hashCode()).isEqualTo(77);
        assertThat(CompletionTrigger.incomplete().hashCode()).isEqualTo(62);
    }
}
