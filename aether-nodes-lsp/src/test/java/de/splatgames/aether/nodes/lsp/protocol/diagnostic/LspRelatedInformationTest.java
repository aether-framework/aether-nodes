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
package de.splatgames.aether.nodes.lsp.protocol.diagnostic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies related diagnostic information wire behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspRelatedInformationTest {

    @Test
    @DisplayName("related information round-trips required members and ignores unknown members")
    void roundTripsRequiredMembers() {
        final LspRelatedInformation value = new LspRelatedInformation(
                new LspLocation("file:///x", new LspRange(new LspPosition(1, 2), new LspPosition(3, 4))), "detail");
        final String json = "{\"location\":{\"uri\":\"file:///x\",\"range\":{"
                + "\"start\":{\"line\":1,\"character\":2},\"end\":{\"line\":3,\"character\":4}}},"
                + "\"message\":\"detail\"}";

        assertAll(
                () -> assertThat(Json.write(LspRelatedInformation.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspRelatedInformation.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(LspRelatedInformation.CODEC.decode(Json.parse(json.replace("}", ",\"x\":1}"))))
                        .isNotNull());
    }

    @Test
    @DisplayName("related information rejects null required components")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final LspLocation location = new LspLocation("", new LspRange(
                new LspPosition(0, 0), new LspPosition(0, 0)));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new LspRelatedInformation(null, "m"))
                        .withMessage("location"),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspRelatedInformation(location, null))
                        .withMessage("message"));
    }
}
