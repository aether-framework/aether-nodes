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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies primary and secondary label factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LabelTest {

    @Test
    @DisplayName("primary factories permit absent literal or structured messages")
    void createsPrimaryLabels() {
        final Span span = Span.of(1, 2, 3);
        final Message message = Message.text("here");

        assertAll(
                () -> assertThat(Label.primary(span)).isEqualTo(new Label(span, null, LabelStyle.PRIMARY)),
                () -> assertThat(Label.primary(span, "here")).isEqualTo(new Label(span, message, LabelStyle.PRIMARY)),
                () -> assertThat(Label.primary(span, message).isPrimary()).isTrue());
    }

    @Test
    @DisplayName("secondary factories always attach the supplied message")
    void createsSecondaryLabels() {
        final Span span = Span.of(1, 2, 3);

        assertAll(
                () -> assertThat(Label.secondary(span, "there").style()).isEqualTo(LabelStyle.SECONDARY),
                () -> assertThat(Label.secondary(span, Message.text("there")).message())
                        .isEqualTo(Message.text("there")),
                () -> assertThat(Label.secondary(span, "there").isPrimary()).isFalse());
    }

    @Test
    @DisplayName("labels reject null mandatory components")
    void rejectsNullComponents() {
        final Span span = Span.of(0, 0, 0);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new Label(null, null, LabelStyle.PRIMARY))
                        .withMessage("span"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Label(span, null, null))
                        .withMessage("style"),
                () -> assertThatNullPointerException().isThrownBy(() -> Label.primary(span, (String) null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> Label.secondary(span, (Message) null))
                        .withMessage("message"));
    }
}
