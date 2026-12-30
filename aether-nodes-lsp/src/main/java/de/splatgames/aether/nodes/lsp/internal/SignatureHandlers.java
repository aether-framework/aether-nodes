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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.ide.signature.SignatureParameter;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspParameterInformation;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelp;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelpParams;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureInformation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Answers signature help requests and converts signatures for the capabilities of one client.
 *
 * <p>The stateless handler is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class SignatureHandlers {

    /**
     * Protocol number of a request caused by a moved caret or changed text while help is shown.
     */
    private static final int CONTENT_CHANGE = 3;

    /**
     * Codec for the signatures a client sends back, each still raw.
     */
    @NotNull
    private static final JsonCodec<List<JsonValue>> SIGNATURES = JsonCodecs.listOf(JsonCodecs.RAW);

    /**
     * Prevents construction of the stateless handler collection.
     */
    private SignatureHandlers() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes the call around a position.
     *
     * @param params decoded signature help parameters
     * @param context captured request context
     * @return the signatures, or {@code null} outside a call and for a document that is unknown or has no text
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static LspSignatureHelp signatureHelp(@NotNull final LspSignatureHelpParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return null;
        }
        final SignatureHelp help = context.analysis().signatureHelp(
                new FilePosition(file, positions.toOffset(params.position())),
                trigger(params.context()), context.cancellation());
        return help == null ? null : convert(help, context.client());
    }

    /**
     * Tells how a request came about.
     *
     * <p>A missing context, an unknown kind and a trigger that is not exactly one character count as an explicit
     * request.
     *
     * @param context context of the request, or {@code null}
     * @return the trigger for the provider
     */
    @NotNull
    static SignatureHelpTrigger trigger(@Nullable final LspSignatureHelpParams.Context context) {
        if (context == null) {
            return SignatureHelpTrigger.invoked();
        }
        final Character character =
                CompletionConversions.triggerCharacter(context.triggerKind(), context.triggerCharacter());
        final SignatureHelpTrigger trigger;
        if (character != null) {
            trigger = SignatureHelpTrigger.character(character);
        } else if (context.triggerKind() == CONTENT_CHANGE) {
            trigger = SignatureHelpTrigger.contentChange();
        } else {
            trigger = SignatureHelpTrigger.invoked();
        }
        final String active = activeLabel(context.activeSignatureHelp());
        return (active == null ? trigger : trigger.withActiveSignature(active)).withRetrigger(context.isRetrigger());
    }

    /**
     * Reads the label of the signature that is active in the client.
     *
     * <p>A missing index means the first signature, as in the protocol. Everything malformed means that no signature is
     * known, because the value is only a hint.
     *
     * @param shown help that the client shows, or {@code null}
     * @return the label, or {@code null}
     */
    @Nullable
    private static String activeLabel(@Nullable final JsonValue shown) {
        if (shown == null) {
            return null;
        }
        try {
            final JsonObject help = JsonFields.requireObject(shown);
            final List<JsonValue> signatures = JsonFields.require(help, "signatures", SIGNATURES);
            final Integer active = Wire.findIntIn(
                    help, "activeSignature", 0, Math.max(0, signatures.size() - 1), "signature index");
            return signatures.isEmpty() ? null : JsonFields.require(
                    JsonFields.requireObject(signatures.get(active == null ? 0 : active)), "label", JsonCodecs.STRING);
        } catch (final JsonDecodeException malformed) {
            return null;
        }
    }

    /**
     * Converts signature help.
     *
     * @param help source help
     * @param client capabilities of the client
     * @return the protocol value
     */
    @NotNull
    static LspSignatureHelp convert(@NotNull final SignatureHelp help, @NotNull final ClientCapabilities client) {
        final List<LspSignatureInformation> signatures = new ArrayList<>(help.signatures().size());
        for (final Signature signature : help.signatures()) {
            signatures.add(signature(signature, client));
        }
        final int active = help.activeSignature();
        if (help.activeParameter() != null) {
            return new LspSignatureHelp(signatures, active, help.activeParameter(), false);
        }
        if (client.supports(ProtocolFeature.SIGNATURE_NO_ACTIVE_PARAMETER)) {
            return new LspSignatureHelp(signatures, active, null, true);
        }
        // Older clients cannot be told that no parameter is active. The number behind the last one is the closest.
        final int count = help.signatures().get(active).parameters().size();
        return new LspSignatureHelp(signatures, active, count == 0 ? null : count, false);
    }

    /**
     * Converts one signature.
     *
     * @param signature source signature
     * @param client capabilities of the client
     * @return the protocol signature
     */
    @NotNull
    private static LspSignatureInformation signature(@NotNull final Signature signature,
            @NotNull final ClientCapabilities client) {
        final boolean offsets = client.supports(ProtocolFeature.SIGNATURE_LABEL_OFFSETS);
        final List<LspParameterInformation> parameters = new ArrayList<>(signature.parameters().size());
        for (final SignatureParameter parameter : signature.parameters()) {
            final LspMarkupContent documentation = documentation(parameter.documentation(), client);
            parameters.add(offsets
                    ? LspParameterInformation.ofOffsets(parameter.label(), documentation)
                    : LspParameterInformation.ofText(signature.label().substring(
                            parameter.label().start(), parameter.label().end()), documentation));
        }
        return new LspSignatureInformation(
                signature.label(), documentation(signature.documentation(), client), parameters);
    }

    /**
     * Converts optional documentation.
     *
     * @param documentation source text, or {@code null}
     * @param client capabilities of the client
     * @return the protocol text, or {@code null}
     */
    @Nullable
    private static LspMarkupContent documentation(@Nullable final Markup documentation,
            @NotNull final ClientCapabilities client) {
        return documentation == null ? null : NavigationConversions.markup(
                documentation, client, ProtocolFeature.SIGNATURE_DOCUMENTATION_MARKDOWN);
    }
}
