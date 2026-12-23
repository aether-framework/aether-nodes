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
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Answers {@code textDocument/inlayHint} and {@code inlayHint/resolve} over one captured analysis scope.
 *
 * <p>A costly tooltip is computed only for the hint the user points at, and only while the document has the text the
 * hint was made for: the data of a hint can hold an offset of that text. In every other case the hint goes back as it
 * came, because the client is about to ask for new hints anyway.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class InlayHintHandlers {

    /**
     * Prevents construction of the stateless handler namespace.
     */
    private InlayHintHandlers() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the hints in the visible part of one document.
     *
     * <p>Positions past the current text are clamped by the position converter, and a range whose end lies before its
     * start is the empty range at its start.
     *
     * @param params decoded inlay-hint parameters
     * @param context captured request context
     * @return hints in display order, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.json.rpc.RpcException if the document URI is invalid
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    @Unmodifiable
    public static List<LspInlayHint> hints(@NotNull final LspInlayHintParams params,
                                           @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final String uri = params.textDocument().uri();
        final FileId file = context.fileOf(uri);
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return null;
        }
        final List<InlayHint> hints = context.analysis().inlayHints(
                file, positions.toTextRange(params.range()), context.cancellation());
        return InlayHintConversions.hints(hints, uri, positions, context.client(), context.cancellation());
    }

    /**
     * Adds the tooltip to a hint the user points at.
     *
     * @param hint raw inlay hint of the client
     * @param context captured request context
     * @return the same members with the tooltip, or {@code hint} itself when it has no data of this server, its
     *         document is gone or has another text, or the provider has no tooltip
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    public static JsonObject resolve(@NotNull final JsonObject hint, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(hint, "hint");
        Objects.requireNonNull(context, "context");
        final InlayHintConversions.LazyTooltip lazy = InlayHintConversions.LazyTooltip.of(hint);
        final FileId file = lazy == null ? null : fileOf(lazy.uri(), context);
        final SourceText text = file == null ? null : context.analysis().text(file, context.cancellation());
        if (text == null || !lazy.isFor(text)) {
            return hint;
        }
        final Markup tooltip = context.analysis().resolveInlayHint(file, lazy.data(), context.cancellation());
        return tooltip == null ? hint : Wire.withMember(hint, "tooltip",
                LspInlayHint.encodeTooltip(InlayHintConversions.tooltip(tooltip, context.client())));
    }

    /**
     * Finds the file of a hint without reporting an invalid URI: the hint is then simply not from this server.
     *
     * @param uri document URI of the hint data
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
}
