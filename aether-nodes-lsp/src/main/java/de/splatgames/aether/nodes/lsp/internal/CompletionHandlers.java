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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers completion requests and loads the details of a selected item.
 *
 * <p>The details are computed in the current revision, not in the one the list came from: users type while a list is
 * open, and an answer for the text of now helps them more than a refusal. When the text changes while they are
 * computed, the route computes them again: a client inserts the accepted word without waiting, and a refusal would lose
 * the additional edits without a word. The stateless handlers are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CompletionHandlers {

    /**
     * Codec for a list of additional edits.
     */
    @NotNull
    private static final JsonCodec<List<LspTextEdit>> EDITS = JsonCodecs.listOf(LspTextEdit.CODEC);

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
        final List<String> leftOut = new ArrayList<>();
        final CompletionList provided = context.analysis().completion(new FilePosition(file, offset),
                CompletionConversions.trigger(params), context.cancellation(), leftOut::add);
        final CompletionList list = context.client().supports(ProtocolFeature.COMPLETION_LAZY_EDITS)
                ? provided : loadEdits(provided, file, positions, context, leftOut);
        report(leftOut, context);
        return new CompletionConversions(context.client()).list(list, offset, uri, positions, context.cancellation());
    }

    /**
     * Resolves every item that promised edits, for a client that takes them only with the list.
     *
     * <p>Nothing but the edits is used: documentation stays with the resolve request, so that the list does not grow.
     * An item whose edits cannot be computed or used is left out. Without them it would insert a name that means
     * nothing yet, and the other items have no part in the failure.
     *
     * @param list validated list
     * @param file requested file
     * @param positions position converter of the requested document
     * @param context captured request context
     * @param leftOut receives a description of each item that is left out
     * @return the list with the edits of all items
     */
    @NotNull
    private static CompletionList loadEdits(@NotNull final CompletionList list, @NotNull final FileId file,
            @NotNull final PositionConverter positions,
            @NotNull final LspRequestContext context,
            @NotNull final List<String> leftOut) {
        if (list.items().stream().noneMatch(CompletionItem::lazyEdits)) {
            return list;
        }
        final List<CompletionItem> items = new ArrayList<>(list.items().size());
        for (final CompletionItem item : list.items()) {
            if (!item.lazyEdits()) {
                items.add(item);
                continue;
            }
            try {
                final CompletionDetails details = context.analysis().resolveCompletion(
                        file, Objects.requireNonNull(item.data(), "data"), context.cancellation());
                if (details == null || details.additionalEdits() == null) {
                    items.add(item);
                } else {
                    CompletionConversions.resolvedEdits(details.additionalEdits(), positions.toRange(
                            item.edit() == null ? list.range() : item.edit().range()), positions);
                    items.add(item.withAdditionalEdits(details.additionalEdits()));
                }
            } catch (final QueryException | IllegalArgumentException failure) {
                leftOut.add(ClientChannel.exceptionText(failure));
            }
        }
        return CompletionList.of(list.range(), items).withIncomplete(list.isIncomplete());
    }

    /**
     * Reports items that are missing in an answer, once for the whole list.
     *
     * <p>A list is computed on every keystroke and can hold hundreds of items of one broken provider, so only the first
     * reason is written out.
     *
     * @param leftOut descriptions of the missing items, possibly none
     * @param context captured request context
     */
    private static void report(@NotNull final List<String> leftOut, @NotNull final LspRequestContext context) {
        if (!leftOut.isEmpty() && context.clientChannel() instanceof ClientChannel channel) {
            channel.report(LspCodes.REQUEST_FAILED, Arg.code("method", "textDocument/completion"),
                    Arg.text("exception", ClientChannel.bounded(leftOut.size()
                            + (leftOut.size() == 1 ? " completion item" : " completion items") + " left out: "
                            + leftOut.getFirst())));
        }
    }

    /**
     * Adds the details of one item that this server offered.
     *
     * <p>The item stays raw JSON, because the client may only receive back what it sent: every member other than
     * {@code detail}, {@code documentation} and {@code additionalTextEdits} keeps its value and its place, also one
     * this server does not know. An item without data of this server, or of a document that is gone, comes back as it
     * is.
     *
     * <p>Edits are sent only to a client that can wait for them; any other client got them with the list.
     *
     * @param item raw protocol item
     * @param context captured request context
     * @return the item with the details that the provider supplied
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider supplies edits for an item that did not promise them
     * @throws IllegalArgumentException if an edit does not lie before the range the item replaces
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
        if (details == null) {
            return item;
        }
        List<LspTextEdit> edits = null;
        if (details.additionalEdits() != null) {
            if (!data.lazyEdits()) {
                throw new IllegalStateException("the provider resolved additional edits for a completion item that was "
                        + "not marked with withLazyEdits");
            }
            if (context.client().supports(ProtocolFeature.COMPLETION_LAZY_EDITS)) {
                edits = CompletionConversions.resolvedEdits(details.additionalEdits(), replacedRange(item),
                        Objects.requireNonNull(context.positions(file), "positions"));
            }
        }
        return withDetails(item, details, edits, context);
    }

    /**
     * Reads the range that a raw item replaces.
     *
     * @param item raw protocol item
     * @return the whole range of either edit shape, or {@code null} for an item without a readable edit
     */
    @Nullable
    private static LspRange replacedRange(@NotNull final JsonObject item) {
        if (!(item.find("textEdit") instanceof JsonObject edit)) {
            return null;
        }
        final JsonValue range = edit.has("replace") ? edit.find("replace") : edit.find("range");
        try {
            return range == null ? null : LspRange.CODEC.decode(range);
        } catch (final JsonDecodeException failure) {
            return null;
        }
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
     * @param edits additional edits to send, or {@code null} to leave the member as it is
     * @param context captured request context
     * @return a new item
     */
    @NotNull
    private static JsonObject withDetails(@NotNull final JsonObject item,
            @NotNull final CompletionDetails details,
            @Nullable final List<LspTextEdit> edits,
            @NotNull final LspRequestContext context) {
        final Map<String, JsonValue> members = new LinkedHashMap<>(item.members());
        if (details.detail() != null) {
            members.put("detail", new JsonString(details.detail()));
        }
        if (details.documentation() != null) {
            members.put("documentation", LspMarkupContent.CODEC.encode(NavigationConversions.markup(
                    details.documentation(), context.client(), ProtocolFeature.COMPLETION_DOCUMENTATION_MARKDOWN)));
        }
        if (edits != null) {
            members.put("additionalTextEdits", EDITS.encode(edits));
        }
        final JsonObject.Builder result = JsonObject.builder();
        members.forEach(result::put);
        return result.build();
    }
}
