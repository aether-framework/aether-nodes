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
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.action.LspOptionalVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Converts protocol-independent workspace edits into LSP values.
 *
 * <p>An edit becomes a protocol value only when each of its boundaries survives the way to a position and back. A
 * boundary between {@code \r} and {@code \n} or inside a surrogate pair has no position of its own; a client would
 * apply such an edit somewhere else, so the whole edit is refused. URIs, versions and positions all describe the
 * revision of the request.
 *
 * <p>The stateless operations are thread-safe and iterative and return immutable values.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class WorkspaceEditConversions {

    /**
     * Prevents construction of the stateless conversion namespace.
     */
    private WorkspaceEditConversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts an edit into the form the client understands.
     *
     * @param edit edit of files of the captured analysis
     * @param context captured request context
     * @param positions position converters of the files of the captured analysis
     * @return the versioned form, or the form by URI for a client without {@code documentChanges}; {@code null} when a
     *         file has no text or a boundary has no exact position
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static LspWorkspaceEdit workspaceEdit(@NotNull final WorkspaceEdit edit,
            @NotNull final LspRequestContext context,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(positions, "positions");
        final boolean versioned = context.client().supports(ProtocolFeature.WORKSPACE_DOCUMENT_CHANGES);
        final List<LspTextDocumentEdit> documents = new ArrayList<>();
        final Map<String, List<LspTextEdit>> changes = new LinkedHashMap<>();
        for (final FileId file : edit.files()) {
            final PositionConverter converter = positions.apply(file);
            final List<TextReplacement> replacements = edit.edits(file);
            if (converter == null || !hasExactPositions(replacements, converter)) {
                return null;
            }
            final List<LspTextEdit> edits = NavigationConversions.textEdits(
                    replacements, converter, context.cancellation());
            final String uri = context.uriOf(file);
            if (versioned) {
                documents.add(new LspTextDocumentEdit(
                        new LspOptionalVersionedTextDocumentIdentifier(uri, context.documentVersion(file)), edits));
            } else {
                changes.put(uri, edits);
            }
        }
        return versioned ? new LspWorkspaceEdit(null, documents) : new LspWorkspaceEdit(changes, null);
    }

    /**
     * Reports whether the client finds every boundary of the replacements at the offset it was made for.
     *
     * @param replacements replacements of one file
     * @param converter position converter of its text
     * @return whether each boundary survives the conversion to a position and back
     */
    private static boolean hasExactPositions(@NotNull final List<TextReplacement> replacements,
                                             @NotNull final PositionConverter converter) {
        for (final TextReplacement replacement : replacements) {
            final int start = replacement.range().start();
            final int end = replacement.range().end();
            if (converter.toOffset(converter.toPosition(start)) != start
                    || converter.toOffset(converter.toPosition(end)) != end) {
                return false;
            }
        }
        return true;
    }
}
