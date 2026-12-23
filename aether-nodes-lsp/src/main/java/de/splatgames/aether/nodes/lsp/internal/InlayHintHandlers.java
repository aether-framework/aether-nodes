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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Answers {@code textDocument/inlayHint} and {@code inlayHint/resolve} over one captured analysis scope.
 *
 * <p>A costly tooltip is computed only for the hint the user points at, and only while the document has the text the
 * hint was made for: the data of a hint can hold an offset of that text. In every other case the hint goes back as it
 * came, because the client is about to ask for new hints anyway.
 *
 * <p>One instance serves one session. It records which documents show hints and which requests got no answer because of
 * a change elsewhere, so that the client is asked to load the hints again. It is thread-safe when its collaborators
 * are.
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
     * Finds the present version of an open document.
     */
    @NotNull
    private final Function<? super VfsPath, @Nullable Integer> versions;

    /**
     * Creates the handlers of one session.
     *
     * @param refresher asks the client to load the hints again
     * @param versions lookup of the present version of a document, {@code null} when it is not open
     * @throws NullPointerException if an argument is {@code null}
     */
    InlayHintHandlers(@NotNull final InlayHintRefresher refresher,
                      @NotNull final Function<? super VfsPath, @Nullable Integer> versions) {
        this.refresher = Objects.requireNonNull(refresher, "refresher");
        this.versions = Objects.requireNonNull(versions, "versions");
    }

    /**
     * Computes the hints in the visible part of one document.
     *
     * <p>Positions past the current text are clamped by the position converter, and a range whose end lies before its
     * start is the empty range at its start.
     *
     * <p>A request that a new revision ends while its own document stays the same schedules a refresh: the client may
     * show no hints then, and it would ask again only when that document changes.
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
        final Integer version = context.documentVersion(file);
        if (version == null) {
            return compute(params, file, context);
        }
        final VfsPath path = context.analysis().path(file);
        this.refresher.asked(path);
        try {
            return compute(params, file, context);
        } catch (final QueryCancelledException failure) {
            if (failure.reason() == CancelReason.NEW_REVISION && version.equals(this.versions.apply(path))) {
                this.refresher.lost();
            }
            throw failure;
        }
    }

    /**
     * Computes and converts the hints of a known document.
     *
     * @param params decoded inlay-hint parameters
     * @param file asked document
     * @param context captured request context
     * @return hints in display order, or {@code null} when the text is unavailable
     */
    @Nullable
    @Unmodifiable
    private static List<LspInlayHint> compute(@NotNull final LspInlayHintParams params, @NotNull final FileId file,
                                              @NotNull final LspRequestContext context) {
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
