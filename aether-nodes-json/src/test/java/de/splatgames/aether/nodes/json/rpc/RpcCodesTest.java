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

package de.splatgames.aether.nodes.json.rpc;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON-RPC diagnostic declarations, templates, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcCodesTest {

    @Test
    @DisplayName("the JSON-RPC code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                RpcCodes.class,
                Path.of("src/test/resources/aether-codes/AN/RpcCodes.codes"),
                new CodeRange(940, 949, "json.rpc"));

        final String[] ids = {
            "AN0940", "AN0941", "AN0942", "AN0943", "AN0944",
            "AN0945", "AN0946", "AN0947", "AN0948", "AN0949"
        };
        final String[] summaries = {
            "malformed message frame",
            "message header has no Content-Length",
            "message exceeds the size limit",
            "unsupported message charset",
            "invalid JSON-RPC message",
            "response for an unknown request id",
            "peer did not answer a heartbeat",
            "connection closed with pending requests",
            "request handler failed",
            "duplicate request id"
        };
        final Severity[] severities = {
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING,
            Severity.WARNING, Severity.ERROR, Severity.WARNING, Severity.BUG, Severity.WARNING
        };
        final List<List<String>> parameters = List.of(
                List.of("reason"),
                List.of(),
                List.of("size", "limit"),
                List.of("charset"),
                List.of("reason"),
                List.of("id"),
                List.of("timeout"),
                List.of("count"),
                List.of("method", "exception"),
                List.of("id"));
        final RpcCodes[] codes = RpcCodes.values();
        assertThat(codes).hasSize(10);
        for (int index = 0; index < codes.length; index++) {
            final RpcCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isSameAs(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }
}
