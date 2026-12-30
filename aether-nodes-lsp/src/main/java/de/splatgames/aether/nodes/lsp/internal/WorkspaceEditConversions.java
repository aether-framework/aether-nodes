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

import de.splatgames.aether.nodes.ide.Analysis;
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
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Converts protocol-independent workspace edits into LSP values.
 *
 * <p>An edit becomes a protocol value only when each of its boundaries survives the way to a position and back. A
 * boundary between {@code \r} and {@code \n} or inside a surrogate pair has no position of its own; a client would
 * apply such an edit somewhere else, so the whole edit is refused. The same holds for an edit of a file that
 * {@link #mayEdit} excludes or that {@link #otherNames} finds. URIs, versions and positions all describe the revision
 * of the request.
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
     * Number of places or files that the message of a refusal names; the others are counted.
     */
    private static final int MAX_SHOWN = 3;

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
     *         file must not be edited, is another name of an open document or of another target, or has no text, or a
     *         boundary has no exact position
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    @Nullable
    public static LspWorkspaceEdit workspaceEdit(@NotNull final WorkspaceEdit edit,
            @NotNull final LspRequestContext context,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(positions, "positions");
        if (!otherNames(edit, context).isEmpty()) {
            return null;
        }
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
     * Says why {@link #workspaceEdit} returned nothing for an edit.
     *
     * @param subject words that name what cannot be sent, such as {@code the rename}
     * @param edit edit of files of the captured analysis that was not converted
     * @param context captured request context
     * @return one sentence for a log or a message, which names files and never repeats a text
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @NotNull
    static String obstacle(@NotNull final String subject, @NotNull final WorkspaceEdit edit,
                           @NotNull final LspRequestContext context) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(context, "context");
        final List<FileId> excluded = edit.files().stream().filter(file -> !mayEdit(file, context)).toList();
        if (!excluded.isEmpty()) {
            return subject + " cannot change " + names(excluded, context.analysis())
                    + ": neither open nor a file of the workspace";
        }
        final List<FileId> otherNames = otherNames(edit, context);
        if (!otherNames.isEmpty()) {
            return subject + " cannot change " + names(otherNames, context.analysis())
                    + ": the same file is open or part of " + subject + " under another name";
        }
        return "the edit of " + subject + " has no exact positions";
    }

    /**
     * Names files for the user.
     *
     * @param files at least one file of the analysis
     * @param analysis captured analysis
     * @return the first file names, each in backticks, and the number of the others
     */
    @NotNull
    static String names(@NotNull final List<FileId> files, @NotNull final Analysis analysis) {
        return firstOf(files, file -> "`" + analysis.path(file).fileName() + "`");
    }

    /**
     * Joins the first elements of a list and counts the others.
     *
     * @param <T> element type
     * @param elements at least one element
     * @param description text of one element, asked only for the elements shown
     * @return for example {@code a, b, c and 2 more}
     */
    @NotNull
    static <T> String firstOf(@NotNull final List<T> elements,
                                      @NotNull final Function<? super T, String> description) {
        final int others = elements.size() - MAX_SHOWN;
        return elements.stream().limit(MAX_SHOWN).map(description)
                .collect(Collectors.joining(", ", "", others > 0 ? " and " + others + " more" : ""));
    }

    /**
     * Reports whether a file was open when the request was accepted.
     *
     * <p>A missing version does not answer this, because an open document has none while the client counts another one.
     *
     * @param file file of the captured analysis
     * @param context captured request context
     * @return whether the editor has the file open
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean isOpen(@NotNull final FileId file, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(file, "file");
        return Objects.requireNonNull(context, "context").analysis().openFiles().contains(file);
    }

    /**
     * Reports whether an edit may reach a file.
     *
     * <p>An open document takes edits whatever its URI says, because the client itself opened it. A closed one takes
     * them only when it is a {@code file:} resource: an entry of a library or a text without a place on the disk cannot
     * be written. When the client named workspace folders, a closed file must also lie in one of them, so that a fix
     * never changes a file outside the user's project unseen. Without folders every {@code file:} resource is allowed.
     * Paths are compared as text after removing dot segments; symbolic links are not followed. Whether the file has a
     * second name in an edit is the question of {@link #otherNames}.
     *
     * @param file file of the captured analysis
     * @param context captured request context with open documents and workspace folders
     * @return whether an edit of the file may be sent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis of {@code context}
     */
    public static boolean mayEdit(@NotNull final FileId file, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(context, "context");
        if (isOpen(file, context)) {
            return true;
        }
        final String target = normalizedFile(context.analysis().path(file));
        final List<String> folders = context.workspaceRoots();
        return target != null && (folders.isEmpty()
                || folders.stream().anyMatch(folder -> contains(folder, target)));
    }

    /**
     * Finds the closed targets of an edit that are the same file on disk as an open document or an earlier target.
     *
     * <p>Two names lead to one file through a link, or through upper and lower case on a system that ignores it. The
     * analysis takes them for two files. An edit of both would change the buffer of the editor and the file below it,
     * or the same file twice. The disk is asked only when the edit has a closed target.
     *
     * @param edit edit of files of the captured analysis
     * @param context captured request context
     * @return such targets in the order of the edit; a file that does not exist on disk is never one
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public static List<FileId> otherNames(@NotNull final WorkspaceEdit edit,
                                          @NotNull final LspRequestContext context) {
        Objects.requireNonNull(context, "context");
        final List<FileId> closed = Objects.requireNonNull(edit, "edit").files().stream()
                .filter(file -> !isOpen(file, context)).toList();
        if (closed.isEmpty()) {
            return List.of();
        }
        final Set<Object> known = new HashSet<>();
        for (final FileId open : context.analysis().openFiles()) {
            known.add(fileOnDisk(context.analysis().path(open)));
        }
        final List<FileId> result = new ArrayList<>();
        for (final FileId file : closed) {
            final Object target = fileOnDisk(context.analysis().path(file));
            if (target != null && !known.add(target)) {
                result.add(file);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Identifies the file that a path leads to.
     *
     * @param path canonical path
     * @return equal values for equal files: the key of the file system or, where it has none, the real path;
     *         {@code null} when there is no such file or it cannot be asked
     */
    @Nullable
    private static Object fileOnDisk(@NotNull final VfsPath path) {
        final Path file = path.resource().toPath();
        if (file == null) {
            return null;
        }
        try {
            final Object key = Files.readAttributes(file, BasicFileAttributes.class).fileKey();
            return key != null ? key : file.toRealPath();
        } catch (final IOException | SecurityException ignored) {
            return null;
        }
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
     * <p>{@code de.splatgames.aether.nodes.ide.internal.TextPlaces} answers the same question from the characters.
     * Here the converter decides, because the client reads the edit with the same rules.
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
