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
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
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
 * <p>One instance serves one session. It records which documents show hints, so that the client is asked to load them
 * again after a change elsewhere. It is thread-safe when its collaborators are.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class InlayHintHandlers {

    /**
     * Asks the client to load the hints again.
     */
    @NotNull
    private final InlayHintRefresher refresher;

    /**
     * Creates the handlers of one session.
     *
     * @param refresher asks the client to load the hints again
     * @throws NullPointerException if {@code refresher} is {@code null}
     */
    InlayHintHandlers(@NotNull final InlayHintRefresher refresher) {
        this.refresher = Objects.requireNonNull(refresher, "refresher");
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
    public List<LspInlayHint> hints(@NotNull final LspInlayHintParams params,
                                    @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        if (context.documentVersion(file) != null) {
            this.refresher.asked(context.analysis().path(file));
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final List<InlayHint> hints = context.analysis().inlayHints(
                file, positions.toTextRange(params.range()), context.cancellation());
        return InlayHintConversions.hints(
                hints, params.textDocument().uri(), positions, context.client(), context.cancellation());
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
        final FileId file = lazy == null ? null : FeatureHandlers.knownFile(lazy.uri(), context);
        final SourceText text = file == null ? null : context.analysis().text(file, context.cancellation());
        if (text == null || !lazy.isFor(text)) {
            return hint;
        }
        final Markup tooltip = context.analysis().resolveInlayHint(file, lazy.data(), context.cancellation());
        return tooltip == null ? hint : Wire.withMember(hint, "tooltip",
                LspMarkupContent.CODEC.encode(InlayHintConversions.tooltip(tooltip, context.client())));
    }
}
