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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.convert.DiagnosticMapper;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.convert.SemanticTokensEncoder;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;

/**
 * Supplies compiled diagnostics and semantic-highlighting examples for public LSP API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiagnosticsHighlightingSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DiagnosticsHighlightingSnippets() {
    }

    /**
     * Configures all diagnostics publication settings.
     *
     * @return configured single-use server
     */
    @NotNull
    public static LanguageServer diagnosticSettings() {
        // @formatter:off
        // @start region="diagnosticSettings"
        final LanguageServer server = ServerSnippets.lineCountServer()
                .diagnosticsDebounce(Duration.ofMillis(25))
                .diagnosticSource("tiny-custom")
                .maxDiagnosticsPerDocument(250)
                .mirrorIncludeErrors(false)
                .build();
        return server;
        // @end
        // @formatter:on
    }

    /**
     * Maps one host-local warning to its complete JSON protocol value.
     *
     * @return compact diagnostic JSON
     */
    @NotNull
    public static String diagnosticMapping() {
        // @formatter:off
        // @start region="diagnosticMapping"
        final FileId file = new FileId(0);
        final SourceText text = SourceText.of("example", "let x\n");
        final Diagnostic warning = Diagnostic.builder(
                SourceCodes.MALFORMED_INPUT_REPLACED, Message.text("invalid bytes replaced")).build();
        final FileDiagnostic located = new FileDiagnostic(
                file, TextRange.of(0, 3), warning, List.of());
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final LspDiagnostic mapped = mapper.map(
                located, ignored -> "file:///example.tiny", ignored -> PositionConverter.of(text));
        return Json.write(LspDiagnostic.CODEC.encode(mapped));
        // @end
        // @formatter:on
    }

    /**
     * Encodes three highlights on two lines.
     *
     * @return relative semantic-token tuples
     */
    public static int @NotNull [] semanticTokensEncoding() {
        // @formatter:off
        // @start region="semanticTokensEncoding"
        final SourceText text = SourceText.of("example", "ab cd\nef");
        final List<HighlightToken> tokens = List.of(
                new HighlightToken(0, 2, HighlightKind.KEYWORD, 0),
                new HighlightToken(3, 5, HighlightKind.VARIABLE, 1),
                new HighlightToken(6, 8, HighlightKind.NUMBER, 0));
        return SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());
        // @end
        // @formatter:on
    }

    /**
     * Starts an in-memory server and waits for one push-diagnostics notification.
     *
     * @return the published framework code
     */
    @NotNull
    public static String publishedDiagnostics() {
        // @formatter:off
        // @start region="publishedDiagnostics"
        try (LspTestClient client = LspTestClient.start(ServerSnippets.lineCountServer())) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///example.tiny", "tiny", "a !");
            final String code = client.awaitDiagnostics("file:///example.tiny")
                    .diagnostics().getFirst().code();
            client.shutdownAndExit();
            return code;
        }
        // @end
        // @formatter:on
    }
}
