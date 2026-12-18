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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies cancellation while feature handlers convert proportional request parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FeatureHandlersTest {

    /**
     * URI of the fixture document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    @Test
    @DisplayName("selection-range parameter conversion observes cancellation before analysis")
    void cancelsDuringSelectionRangeParameterConversion() {
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features()).build()) {
            final DocumentStore documents = new DocumentStore((code, arguments) -> {
            });
            host.apply(documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(URI, "tiny", 1, "x"))));
            final AtomicInteger polls = new AtomicInteger();
            final RequestScope context = new RequestScope(
                    host.snapshot(), ClientCapabilities.empty(), new ClientChannel(new LifecycleGate()), documents,
                    List.of()).withCancellation(() -> polls.incrementAndGet() >= 3);
            final List<LspPosition> positions = new ArrayList<>();
            for (int index = 0; index <= 1_024; index++) {
                positions.add(new LspPosition(0, 0));
            }
            final LspSelectionRangeParams params = new LspSelectionRangeParams(
                    new LspTextDocumentIdentifier(URI), positions);

            assertThatThrownBy(() -> FeatureHandlers.selectionRanges(params, context))
                    .isInstanceOf(CancelledException.class)
                    .isNotInstanceOf(QueryCancelledException.class);
            assertThat(polls).hasValue(3);
        }
    }
}
