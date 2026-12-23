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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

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
        assertThat(CompletionTrigger.invoked())
                .isEqualTo(new CompletionTrigger(CompletionTrigger.Kind.INVOKED, null));
        assertThat(CompletionTrigger.incomplete())
                .isEqualTo(new CompletionTrigger(CompletionTrigger.Kind.INCOMPLETE, null));
        assertThat(CompletionTrigger.character('.'))
                .isEqualTo(new CompletionTrigger(CompletionTrigger.Kind.CHARACTER, '.'))
                .isNotEqualTo(CompletionTrigger.character('['))
                .isNotEqualTo(CompletionTrigger.invoked())
                .isNotEqualTo(null);
        assertThat(CompletionTrigger.character('.').character()).isEqualTo('.');
    }

    @Test
    @DisplayName("a missing kind and a character that does not fit the kind are rejected")
    void validates() {
        assertThatNullPointerException().isThrownBy(() -> new CompletionTrigger(null, null)).withMessage("kind");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CompletionTrigger(CompletionTrigger.Kind.CHARACTER, null))
                .withMessage("a CHARACTER trigger needs its character");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CompletionTrigger(CompletionTrigger.Kind.INVOKED, '.'))
                .withMessage("a trigger of kind INVOKED has no character");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CompletionTrigger(CompletionTrigger.Kind.INCOMPLETE, '.'))
                .withMessage("a trigger of kind INCOMPLETE has no character");
    }

    @Test
    @DisplayName("the hash has the same value in every run")
    void hashesDeterministically() {
        assertThat(CompletionTrigger.invoked().hashCode()).isZero();
        assertThat(CompletionTrigger.character('.').hashCode()).isEqualTo(77);
        assertThat(CompletionTrigger.incomplete().hashCode()).isEqualTo(62);
    }
}
