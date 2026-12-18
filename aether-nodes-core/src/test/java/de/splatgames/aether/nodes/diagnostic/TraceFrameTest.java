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
 * Verifies located and locationless trace-frame values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraceFrameTest {

    @Test
    @DisplayName("trace frames retain structured descriptions and optional spans")
    void retainsComponents() {
        final Message description = Message.text("called function");
        final Span span = Span.of(2, 3, 4);

        assertAll(
                () -> assertThat(new TraceFrame(description, span).span()).isEqualTo(span),
                () -> assertThat(new TraceFrame(description, null).span()).isNull(),
                () -> assertThat(new TraceFrame(description, span).description()).isEqualTo(description),
                () -> assertThatNullPointerException().isThrownBy(() -> new TraceFrame(null, span))
                        .withMessage("description"));
    }
}
