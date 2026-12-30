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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.ServerCapabilitiesBuilder;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspPrepareRenameResult;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks rename codecs and the capability against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RenameConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> renameCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("both forms of the capability conform to both models")
    void capabilityConforms() {
        final JsonObject type = JsonObject.builder().put("kind", "reference").put("name", "ServerCapabilities").build();
        for (final JsonObject client : List.of(
                ClientCapabilityPresets.vscodeLike(), ClientCapabilityPresets.minimal())) {
            final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                    LspTestLanguage.renameFeatures(), ClientCapabilities.of(client)).build();

            assertThat(capabilities.has("renameProvider")).isTrue();
            assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
            assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
            assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
        }
    }

    /**
     * Returns the explicit rename coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition zero = new LspPosition(0, 0);
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(3, 4));
        return List.of(
                new ConformanceCase<>(LspRenameParams.class,
                        "RenameParams", "RenameParams", LspRenameParams.CODEC,
                        new LspRenameParams(new LspTextDocumentIdentifier("file:///full.lang"),
                                new LspPosition(1, 2), "new name"),
                        new LspRenameParams(new LspTextDocumentIdentifier(""), zero, ""),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis"), Set.of()),
                new ConformanceCase<>(LspPrepareRenameResult.class,
                        "PrepareRenameResult#1", "PrepareRenamePlaceholder", LspPrepareRenameResult.CODEC,
                        new LspPrepareRenameResult(range, "name"),
                        new LspPrepareRenameResult(new LspRange(zero, zero), ""), Map.of(), Set.of()));
    }
}
