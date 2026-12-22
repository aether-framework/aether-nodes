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
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Answers completion requests and loads the details of a selected item.
 *
 * <p>The details are computed in the current revision, not in the one the list came from: users type while a list is
 * open, and an answer for the text of now helps them more than a refusal. The stateless handlers are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CompletionHandlers {

    /**
     * Prevents construction of the stateless handler collection.
     */
    private CompletionHandlers() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the proposals at a position.
     *
     * @param params decoded completion parameters
     * @param context captured request context
     * @return the proposals, possibly none, or {@code null} when the document is unknown or has no text
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static LspCompletionList complete(@NotNull final LspCompletionParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final String uri = params.textDocument().uri();
        final FileId file = context.fileOf(uri);
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return null;
        }
        final int offset = positions.toOffset(params.position());
        final CompletionList list = context.analysis().completion(
                new FilePosition(file, offset), CompletionConversions.trigger(params), context.cancellation());
        return new CompletionConversions(context.client()).list(list, offset, uri, positions, context.cancellation());
    }

    /**
     * Adds the details of one item that this server offered.
     *
     * <p>The item stays raw JSON, because the client may only receive back what it sent: every member other than
     * {@code detail} and {@code documentation} keeps its value and its place, also one this server does not know. An
     * item without data of this server, or of a document that is gone, comes back as it is.
     *
     * @param item raw protocol item
     * @param context captured request context
     * @return the item with the details that the provider supplied
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    public static JsonObject resolve(@NotNull final JsonObject item, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(context, "context");
        final CompletionConversions.OwnData data = CompletionConversions.ownData(item);
        final FileId file = data == null ? null : fileOf(data.uri(), context);
        if (file == null) {
            return item;
        }
        final CompletionDetails details =
                context.analysis().resolveCompletion(file, data.value(), context.cancellation());
        return details == null ? item : withDetails(item, details, context);
    }

    /**
     * Finds the file of an item without reporting an invalid URI: the item is then simply not from this server.
     *
     * @param uri document URI of the item data
     * @param context captured request context
     * @return the file, or {@code null} for an invalid or unknown URI
     */
    @Nullable
    private static FileId fileOf(@NotNull final String uri, @NotNull final LspRequestContext context) {
        try {
            return context.analysis().fileId(DocumentUris.toPath(uri));
        } catch (final IllegalArgumentException failure) {
            return null;
        }
    }

    /**
     * Replaces or adds the details that are present.
     *
     * @param item raw protocol item
     * @param details details of the provider
     * @param context captured request context
     * @return a new item
     */
    @NotNull
    private static JsonObject withDetails(@NotNull final JsonObject item,
            @NotNull final CompletionDetails details,
            @NotNull final LspRequestContext context) {
        final Map<String, JsonValue> members = new LinkedHashMap<>(item.members());
        if (details.detail() != null) {
            members.put("detail", new JsonString(details.detail()));
        }
        if (details.documentation() != null) {
            members.put("documentation", LspMarkupContent.CODEC.encode(NavigationConversions.markup(
                    details.documentation(), context.client(), ProtocolFeature.COMPLETION_DOCUMENTATION_MARKDOWN)));
        }
        final JsonObject.Builder result = JsonObject.builder();
        members.forEach(result::put);
        return result.build();
    }
}
