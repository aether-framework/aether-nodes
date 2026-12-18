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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable fingerprint material and WTF-8 surrogate preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifFingerprintTest {

    @Test
    @DisplayName("plain fingerprint uses stripped source text and a literal SHA-256 prefix")
    void computesLiteralFingerprint() {
        assertThat(SarifFingerprint.compute(null, Message.text("headline"), "file:///main", " line "))
                .isEqualTo("867925f13838c89b08c447aa0d416678");
    }

    @Test
    @DisplayName("formatted fingerprint uses its template rather than rendered argument values")
    void usesFormattedTemplate() {
        final Message first = MessageTemplate.of("unknown {name}").bind(Arg.symbol("name", "first"));
        final Message second = MessageTemplate.of("unknown {name}").bind(Arg.symbol("name", "second"));

        assertThat(SarifFingerprint.compute(null, first, null, null))
                .isEqualTo(SarifFingerprint.compute(null, second, null, null));
    }

    @Test
    @DisplayName("WTF-8 distinguishes astral text from each lone surrogate")
    void preservesLoneSurrogates() {
        final String astral = "𐀀";
        final String high = String.valueOf((char) 0xD800);
        final String low = String.valueOf((char) 0xDC00);
        final String astralFingerprint = SarifFingerprint.compute(null, Message.text(astral), null, null);
        final String highFingerprint = SarifFingerprint.compute(null, Message.text(high), null, null);
        final String lowFingerprint = SarifFingerprint.compute(null, Message.text(low), null, null);

        assertAll(
                () -> assertThat(astralFingerprint).isNotEqualTo(highFingerprint),
                () -> assertThat(astralFingerprint).isNotEqualTo(lowFingerprint),
                () -> assertThat(highFingerprint).isNotEqualTo(lowFingerprint));
    }
}
