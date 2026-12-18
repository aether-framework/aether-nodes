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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies SARIF Markdown escaping and collision-free code-span fences.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifMarkdownTest {

    @Test
    @DisplayName("plain messages escape every supported Markdown punctuation character")
    void escapesLiteralPunctuation() {
        assertThat(SarifMarkdown.render(Message.text("\\`*_[]<>#")))
                .isEqualTo("\\\\\\`\\*\\_\\[\\]\\<\\>\\#");
    }

    @Test
    @DisplayName("code-like arguments use a longer padded fence while text remains escaped")
    void rendersStructuredArguments() {
        final Message message = MessageTemplate.of("use {code}; text {text}; number {number}").bind(
                Arg.code("code", "`x``y`"),
                Arg.text("text", "a*b"),
                Arg.number("number", 7));

        assertThat(SarifMarkdown.render(message))
                .isEqualTo("use ``` `x``y` ```; text a\\*b; number 7");
    }
}
