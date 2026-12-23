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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspPrepareRenameResult;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Answers {@code textDocument/prepareRename} and {@code textDocument/rename} over one captured analysis scope.
 *
 * <p>A refusal of the language is an error with its reason, because an editor shows the message of an error to the user
 * and a missing result only as a general text. It is an expected answer, so nothing is reported.
 *
 * <p>A rename leaves the server completely or not at all. When one of its files must not be edited, the whole rename is
 * refused and the message names the file. The same happens when any closed file that the analysis has read changed on
 * disk without a report: a file without a use of the name can have one by now. A refusal is held back for the same
 * reason, because its cause may be gone.
 *
 * <p>One instance serves one session. It is immutable and thread-safe when its collaborator is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class RenameHandlers {

    /**
     * Number of places or files that the message of a refusal names; the others are counted.
     */
    private static final int MAX_SHOWN = 3;

    /**
     * Decides whether an answer still fits the disk and the open documents.
     */
    @NotNull
    private final ClosedFileCheck closedFiles;

    /**
     * Creates the handlers of one session.
     *
     * @param closedFiles comparison of an answer with the disk and the open documents
     * @throws NullPointerException if {@code closedFiles} is {@code null}
     */
    public RenameHandlers(@NotNull final ClosedFileCheck closedFiles) {
        this.closedFiles = Objects.requireNonNull(closedFiles, "closedFiles");
    }

    /**
     * Checks the name at one clamped protocol position.
     *
     * @param params decoded text-document position parameters
     * @param context captured request context
     * @return the name to edit, or {@code null} when the document or its text is unavailable or nothing there has a
     *         name
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException if the document URI is invalid, or with {@code request failed} and the reason of a refusal,
     *                      or the names of the closed files that changed on disk since the refusal was made
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Blocking
    @Nullable
    public LspPrepareRenameResult prepareRename(@NotNull final LspTextDocumentPositionParams params,
                                                @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return null;
        }
        final FilePosition caret = new FilePosition(file, positions.toOffset(params.position()));
        return switch (context.analysis().prepareRename(caret, context.cancellation())) {
            case null -> null;
            case RenameTarget target -> new LspPrepareRenameResult(
                    positions.toRange(target.range()),
                    Objects.requireNonNull(target.placeholder(), "placeholder"));
            case RenameRefusal refusal -> {
                this.requireUnchangedDisk(context);
                throw refused(refusal, context, FeatureHandlers.memoizedPositions(context, file, positions));
            }
        };
    }

    /**
     * Computes the edit of a rename at one clamped protocol position.
     *
     * @param params decoded rename parameters
     * @param context captured request context
     * @return the complete edit, which changes nothing when the new name equals the old one; {@code null} when the
     *         document or its text is unavailable or the text is above the document limit
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException if the document URI is invalid, or with {@code request failed} and the reason when a closed
     *                      file that the analysis has read changed on disk, the language refuses, or the edit has no
     *                      exact positions or reaches a file that must not be edited or that is open or edited under
     *                      another name
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Blocking
    @Nullable
    public LspWorkspaceEdit rename(@NotNull final LspRenameParams params, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final Analysis analysis = context.analysis();
        final FileId file = context.fileOf(params.textDocument().uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null || positions.text().length() > analysis.limits().maxDocumentLength()) {
            return null;
        }
        final Function<FileId, @Nullable PositionConverter> converters =
                FeatureHandlers.memoizedPositions(context, file, positions);
        final RenameResult result = analysis.rename(
                new FilePosition(file, positions.toOffset(params.position())), params.newName(),
                context.cancellation());
        this.requireUnchangedDisk(context);
        final WorkspaceEdit edit = switch (result) {
            case RenameResult.Edits edits -> edits.edit();
            case RenameRefusal refusal -> throw refused(refusal, context, converters);
        };
        final List<FileId> excluded = edit.files().stream()
                .filter(target -> !WorkspaceEditConversions.mayEdit(target, context))
                .toList();
        if (!excluded.isEmpty()) {
            throw new RpcException(RpcErrorCodes.REQUEST_FAILED, "the rename cannot change "
                    + names(excluded, analysis) + ": neither open nor a file of the workspace");
        }
        final List<FileId> otherNames = WorkspaceEditConversions.otherNames(edit, context);
        if (!otherNames.isEmpty()) {
            throw new RpcException(RpcErrorCodes.REQUEST_FAILED, "the rename cannot change "
                    + names(otherNames, analysis)
                    + ": the same file is open or part of the rename under another name");
        }
        final LspWorkspaceEdit converted = WorkspaceEditConversions.workspaceEdit(edit, context, converters);
        if (converted == null) {
            throw new RpcException(RpcErrorCodes.REQUEST_FAILED, "the edit of the rename has no exact positions");
        }
        this.closedFiles.requireCurrent(context);
        return converted;
    }

    /**
     * Requires every closed file that the analysis has read to have the same text on disk.
     *
     * @param context captured request context
     * @throws RpcException with {@code request failed} and the names of the changed files; the next request sees their
     *                      new texts
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Blocking
    private void requireUnchangedDisk(@NotNull final LspRequestContext context) {
        final List<FileId> changed = this.closedFiles.changedSources(context);
        if (!changed.isEmpty()) {
            throw new RpcException(RpcErrorCodes.REQUEST_FAILED,
                    names(changed, context.analysis()) + " changed on disk, try again");
        }
    }

    /**
     * Turns a refusal into the error that the client shows.
     *
     * <p>The message is the reason, then the first places and the number of the others, for example
     * {@code the name `limit` is already used (base.conf:4:1)}. Line and column count from one, the column in UTF-16
     * units.
     *
     * @param refusal refusal of the language
     * @param context captured request context
     * @param positions position converters of the files of the captured analysis
     * @return the error to throw
     */
    @NotNull
    private static RpcException refused(@NotNull final RenameRefusal refusal, @NotNull final LspRequestContext context,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        final List<FileRange> places = refusal.places();
        return new RpcException(RpcErrorCodes.REQUEST_FAILED, places.isEmpty() ? refusal.reason()
                : refusal.reason() + " (" + firstOf(places,
                        place -> describe(place, context, positions.apply(place.file()))) + ")");
    }

    /**
     * Names files for the user.
     *
     * @param files at least one file of the analysis
     * @param analysis captured analysis
     * @return the first file names, each in backticks, and the number of the others
     */
    @NotNull
    private static String names(@NotNull final List<FileId> files, @NotNull final Analysis analysis) {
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
    private static <T> String firstOf(@NotNull final List<T> elements,
                                      @NotNull final Function<? super T, String> description) {
        final int others = elements.size() - MAX_SHOWN;
        return elements.stream().limit(MAX_SHOWN).map(description)
                .collect(Collectors.joining(", ", "", others > 0 ? " and " + others + " more" : ""));
    }

    /**
     * Describes a place for the user.
     *
     * @param place place in a file of the captured analysis
     * @param context captured request context
     * @param positions position converter of the file, or {@code null} when it has no text
     * @return the file name, with line and column when the file has a text
     */
    @NotNull
    private static String describe(@NotNull final FileRange place, @NotNull final LspRequestContext context,
                                   @Nullable final PositionConverter positions) {
        final String name = context.analysis().path(place.file()).fileName();
        if (positions == null) {
            return name;
        }
        final LspPosition start = positions.toPosition(place.range().start());
        return name + ":" + (start.line() + 1) + ":" + (start.character() + 1);
    }
}
