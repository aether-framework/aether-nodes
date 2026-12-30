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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.internal.CodeActionConversions;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds synchronization, language-feature and workspace capabilities for one language server.
 *
 * <p>The server always negotiates UTF-16 positions, incremental document changes and selection ranges. Registered
 * language providers advertise completion, hover, signature help, definition, references, document highlights,
 * document symbols, complete document links, formatting, range formatting and folding. Completion and signature help
 * name their trigger characters, and completion always declares {@code resolveProvider: true}. Document highlights are
 * advertised for a registered highlight provider and for a references provider, from which the IDE layer derives them.
 * A highlighting provider advertises full and range semantic tokens with its complete kind and modifier legend.
 * Document links declare {@code resolveProvider: false} because returned links are complete. Code actions are
 * advertised to every client that reads action literals, because the fixes of diagnostics need no registration; the
 * options name the kinds of the language. A rename provider advertises rename, with the check before it for a client
 * that knows that check. An inlay hint provider advertises inlay hints, with {@code resolveProvider: true} for a client
 * that asks for a tooltip later. Push diagnostics need no server capability; {@code diagnosticProvider} describes pull
 * diagnostics and is not emitted.
 *
 * <p>Each build returns a distinct immutable JSON object with members in protocol order. The builder is immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ServerCapabilitiesBuilder {

    /**
     * Language feature set retained for capability extensions.
     */
    @NotNull
    private final LanguageFeatures features;

    /**
     * Client capabilities retained for capability gates.
     */
    @NotNull
    private final ClientCapabilities client;

    /**
     * Creates one immutable capability builder.
     *
     * @param features language features
     * @param client client capabilities
     */
    private ServerCapabilitiesBuilder(@NotNull final LanguageFeatures features,
                                      @NotNull final ClientCapabilities client) {
        this.features = features;
        this.client = client;
    }

    /**
     * Creates a capability builder for one server and client pair.
     *
     * @param features language features advertised by the server
     * @param client immutable client capabilities
     * @return a new immutable builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ServerCapabilitiesBuilder of(@NotNull final LanguageFeatures features,
                                               @NotNull final ClientCapabilities client) {
        return new ServerCapabilitiesBuilder(
                Objects.requireNonNull(features, "features"),
                Objects.requireNonNull(client, "client"));
    }

    /**
     * Builds a fresh immutable capability object in protocol member order.
     *
     * @return a new capability object
     */
    @NotNull
    @Contract("-> new")
    public JsonObject build() {
        final JsonObject.Builder result = JsonObject.builder()
                .put("positionEncoding", "utf-16")
                .put("textDocumentSync", JsonObject.builder()
                        .put("openClose", true)
                        .put("change", 2)
                        .build());
        if (this.features.supports(LanguageFeatures.Feature.COMPLETION)) {
            result.put("completionProvider", completionProvider(this.features.completionTriggers()));
        }
        if (this.features.supports(LanguageFeatures.Feature.HOVER)) {
            result.put("hoverProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.SIGNATURE_HELP)) {
            final JsonObject.Builder signatureHelp = JsonObject.builder();
            putCharacters(signatureHelp, "triggerCharacters", this.features.signatureHelpTriggers());
            putCharacters(signatureHelp, "retriggerCharacters", this.features.signatureHelpRetriggers());
            result.put("signatureHelpProvider", signatureHelp.build());
        }
        if (this.features.supports(LanguageFeatures.Feature.DEFINITION)) {
            result.put("definitionProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.REFERENCES)) {
            result.put("referencesProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)) {
            result.put("documentHighlightProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.SYMBOLS)) {
            result.put("documentSymbolProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.CODE_ACTIONS)
                && this.client.supports(ProtocolFeature.CODE_ACTION_LITERALS)) {
            result.put("codeActionProvider", this.codeActionProvider());
        }
        if (this.features.supports(LanguageFeatures.Feature.LINKS)) {
            result.put("documentLinkProvider", JsonObject.builder()
                    .put("resolveProvider", false)
                    .build());
        }
        if (this.features.supports(LanguageFeatures.Feature.FORMATTING)) {
            result.put("documentFormattingProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.RANGE_FORMATTING)) {
            result.put("documentRangeFormattingProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.RENAME)) {
            if (this.client.supports(ProtocolFeature.RENAME_PREPARE)) {
                result.put("renameProvider", JsonObject.builder().put("prepareProvider", true).build());
            } else {
                result.put("renameProvider", true);
            }
        }
        if (this.features.supports(LanguageFeatures.Feature.FOLDING)) {
            result.put("foldingRangeProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.SELECTION_RANGES)) {
            result.put("selectionRangeProvider", true);
        }
        if (this.features.supports(LanguageFeatures.Feature.HIGHLIGHTING)) {
            result.put("semanticTokensProvider", semanticTokensProvider(this.features.highlightLegend()));
        }
        if (this.features.supports(LanguageFeatures.Feature.INLAY_HINTS)) {
            result.put("inlayHintProvider", JsonObject.builder()
                    .put("resolveProvider", this.client.supports(ProtocolFeature.INLAY_HINT_RESOLVE_TOOLTIP))
                    .build());
        }
        return result.put("workspace", JsonObject.builder()
                        .put("workspaceFolders", JsonObject.builder()
                                .put("supported", true)
                                .put("changeNotifications", true)
                                .build())
                        .build())
                .build();
    }

    /**
     * Builds the completion options.
     *
     * <p>Details on demand are always announced, because the server cannot know whether a provider supplies any. An
     * item without data comes back unchanged.
     *
     * @param triggers sorted trigger characters of the language
     * @return immutable completion options
     * @since 0.2.0
     */
    @NotNull
    private static JsonObject completionProvider(@NotNull final Set<Character> triggers) {
        final JsonObject.Builder result = JsonObject.builder();
        putCharacters(result, "triggerCharacters", triggers);
        return result.put("resolveProvider", true).build();
    }

    /**
     * Adds a member with one string for each character, or nothing when there are none.
     *
     * @param target receiving object
     * @param name member name
     * @param characters characters in their order on the wire
     * @since 0.2.0
     */
    private static void putCharacters(@NotNull final JsonObject.Builder target,
                                      @NotNull final String name,
                                      @NotNull final Set<Character> characters) {
        if (!characters.isEmpty()) {
            final List<JsonValue> values = new ArrayList<>(characters.size());
            for (final char character : characters) {
                values.add(new JsonString(Character.toString(character)));
            }
            target.put(name, JsonArray.of(values));
        }
    }

    /**
     * Builds the code-action options with the kinds of the language in ascending order.
     *
     * @return immutable code-action options
     * @since 0.2.0
     */
    @NotNull
    private JsonObject codeActionProvider() {
        final List<JsonValue> kinds = new ArrayList<>();
        for (final CodeActionKind kind : this.features.codeActionKinds()) {
            kinds.add(new JsonString(kind.value()));
        }
        return JsonObject.builder()
                .put("codeActionKinds", JsonArray.of(kinds))
                .put("resolveProvider", this.features.codeActionProvider() != null
                        && CodeActionConversions.resolvesEdits(this.client))
                .build();
    }

    /**
     * Builds the full/range semantic-token options in stable legend order.
     *
     * @param legend language highlight legend
     * @return immutable semantic-token options
     */
    @NotNull
    private static JsonObject semanticTokensProvider(@NotNull final HighlightLegend legend) {
        final List<JsonValue> kinds = new ArrayList<>(legend.kinds().size());
        for (final HighlightKind kind : legend.kinds()) {
            kinds.add(new JsonString(kind.name()));
        }
        final List<JsonValue> modifiers = new ArrayList<>(legend.modifiers().size());
        for (final HighlightModifier modifier : legend.modifiers()) {
            modifiers.add(new JsonString(modifier.name()));
        }
        return JsonObject.builder()
                .put("legend", JsonObject.builder()
                        .put("tokenTypes", JsonArray.of(kinds))
                        .put("tokenModifiers", JsonArray.of(modifiers))
                        .build())
                .put("range", true)
                .put("full", true)
                .build();
    }

    /**
     * Returns the language identity without rendering client data.
     *
     * @return bounded builder summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ServerCapabilitiesBuilder[language=" + this.features.languageId() + ']';
    }
}
