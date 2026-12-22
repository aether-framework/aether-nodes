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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.action.LspOptionalVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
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
 * apply such an edit somewhere else, so the whole edit is refused. The same holds for an edit of a file that
 * {@link #mayEdit} excludes. URIs, versions and positions all describe the revision of the request.
 *
 * <p>The result can name closed files. {@link ClosedFileCheck} compares them with the disk before the edit is sent.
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
     *         file must not be edited or has no text, or a boundary has no exact position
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
            final PositionConverter converter = mayEdit(file, context) ? positions.apply(file) : null;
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
     * Reports whether an edit may reach a file.
     *
     * <p>An open document takes edits whatever its URI says, because the client itself opened it. A closed one takes
     * them only when it is a {@code file:} resource: an entry of a library or a text without a place on the disk cannot
     * be written. When the client named workspace folders, a closed file must also lie in one of them, so that a fix
     * never changes a file outside the user's project unseen. Without folders every {@code file:} resource is allowed.
     * Paths are compared as text after removing dot segments; symbolic links are not followed.
     *
     * @param file file of the captured analysis
     * @param context captured request context with versions and workspace folders
     * @return whether an edit of the file may be sent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis of {@code context}
     */
    public static boolean mayEdit(@NotNull final FileId file, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(context, "context");
        if (context.documentVersion(file) != null) {
            return true;
        }
        final String target = normalizedFile(context.analysis().path(file));
        final List<String> folders = context.workspaceRoots();
        return target != null && (folders.isEmpty()
                || folders.stream().anyMatch(folder -> contains(folder, target)));
    }

    /**
     * Reports whether a workspace folder contains a file.
     *
     * @param folder URI of the folder as the client sent it
     * @param target normalized path of the file
     * @return whether the file lies below the folder; {@code false} for a folder that is no valid {@code file:} URI
     */
    private static boolean contains(@NotNull final String folder, @NotNull final String target) {
        final String path;
        try {
            path = normalizedFile(DocumentUris.toPath(folder));
        } catch (final IllegalArgumentException ignored) {
            return false;
        }
        return path != null && target.startsWith(path.endsWith("/") ? path : path + '/');
    }

    /**
     * Removes the dot segments of a file path.
     *
     * @param path canonical path
     * @return canonical spelling without dot segments, or {@code null} when the path is no {@code file:} resource or
     *         has no URI
     */
    @Nullable
    private static String normalizedFile(@NotNull final VfsPath path) {
        final URI uri = "file".equals(path.resource().scheme()) ? path.resource().toUri() : null;
        return uri == null ? null : ResourceId.of(uri.normalize()).canonical();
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
