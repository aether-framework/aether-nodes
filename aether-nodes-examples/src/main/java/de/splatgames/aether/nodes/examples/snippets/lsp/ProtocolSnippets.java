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

package de.splatgames.aether.nodes.examples.snippets.lsp;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete capability and protocol-codec examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProtocolSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ProtocolSnippets() {
    }

    /**
     * Queries a shape-sensitive capability and a missing boolean flag.
     *
     * @return the two literal capability results
     */
    @NotNull
    public static String capabilityLookup() {
        // @formatter:off
        // @start region="capabilityLookup"
        final JsonObject raw = JsonFields.requireObject(Json.parse("""
                {"textDocument":{"hover":{"contentFormat":["plaintext","markdown"]}}}
                """));
        final ClientCapabilities capabilities = ClientCapabilities.of(raw);
        return capabilities.supports(ProtocolFeature.HOVER_MARKDOWN)
                + ":" + capabilities.flag("window.workDoneProgress");
        // @end
        // @formatter:on
    }
    /**
     * Decodes did-change parameters and reads their version and first replacement.
     *
     * @return the literal version and replacement text
     */
    @NotNull
    public static String didChangeDecode() {
        // @formatter:off
        // @start region="didChangeDecode"
        final LspDidChangeParams params = LspDidChangeParams.CODEC.decode(Json.parse("""
                {"textDocument":{"uri":"file:///main.lang","version":4},
                 "contentChanges":[{"text":"let answer = 42;"}]}
                """));
        return params.textDocument().version() + ":" + params.contentChanges().getFirst().text();
        // @end
        // @formatter:on
    }

    /**
     * Builds a hierarchical document symbol with the single-use builder.
     *
     * @return the literal root name, child count, and child name
     */
    @NotNull
    public static String documentSymbolTree() {
        // @formatter:off
        // @start region="documentSymbolTree"
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 4));
        final LspDocumentSymbol child = LspDocumentSymbol.builder("value", 13, range, range).build();
        final LspDocumentSymbol root = LspDocumentSymbol.builder("main", 12, range, range)
                .children(List.of(child))
                .build();
        return root.name() + ":" + root.children().size() + ":" + root.children().getFirst().name();
        // @end
        // @formatter:on
    }
}
