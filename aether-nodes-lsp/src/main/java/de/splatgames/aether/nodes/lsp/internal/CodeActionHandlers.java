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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionContext;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Answers {@code textDocument/codeAction} and {@code codeAction/resolve} over one captured analysis scope.
 *
 * <p>Every answer is computed from the current texts. What the client sends about its diagnostics only decides which
 * of them an action names, never what is offered. A late {@code codeAction/resolve} is refused instead of computing
 * an edit for a text the user did not see. An edit leaves only when it still fits: every closed file it changes has the
 * same text on disk. For an edit that is computed late, the same holds for the closed files it was computed from.
 *
 * <p>One instance serves one session. It is immutable and thread-safe when its collaborators are.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CodeActionHandlers {

    /**
     * Finds the files whose check reports into a file.
     */
    @NotNull
    private final Function<? super VfsPath, List<VfsPath>> sources;

    /**
     * Decides whether the edits of an answer still fit.
     */
    @NotNull
    private final ClosedFileCheck closedFiles;

    /**
     * Marks the late edits of this session. An editor can keep an action while the server restarts, and the revisions
     * of the new process start from the same number again.
     */
    @NotNull
    private final String session = UUID.randomUUID().toString();

    /**
     * Creates the handlers of one session.
     *
     * @param sources lookup of the files whose check reports into a file
     * @param closedFiles comparison of closed files with the disk
     * @throws NullPointerException if an argument is {@code null}
     */
    public CodeActionHandlers(@NotNull final Function<? super VfsPath, List<VfsPath>> sources,
                              @NotNull final ClosedFileCheck closedFiles) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.closedFiles = Objects.requireNonNull(closedFiles, "closedFiles");
    }

    /**
     * Computes the actions at a range of one document.
     *
     * <p>A range whose start lies behind its end is read the other way round. For a client that cannot resolve them,
     * the edits of lazy actions are computed here, in the same revision. An action whose edit cannot be computed or
     * sent is left out and reported, once for the whole answer. One that has nothing to change is left out silently.
     *
     * <p>When an edit reaches a closed file that changed on disk without a report, everything here belongs to an old
     * text. The answer is empty then, and the next request sees the new one. An edit of a lazy action that is computed
     * here is also compared with the closed files that the provider read, for the offer or for the edit. So is an
     * action whose edit failed or changes nothing, because an old text can be the reason. The disk is read for no other
     * file, because an editor asks on every move of the caret.
     *
     * @param params decoded code-action parameters
     * @param context captured request context
     * @return actions in the order the user sees them; empty for a document without text, for a client that knows no
     *         action literals, and after an unreported change of a closed file
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException if the document URI is invalid
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if a policy or provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public List<LspCodeAction> codeActions(@NotNull final LspCodeActionParams params,
                                           @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final String uri = params.textDocument().uri();
        final FileId file = context.fileOf(uri);
        final Set<CodeActionKind> only = CodeActionConversions.wantedKinds(params.context().only());
        if (file == null || only == null || !context.client().supports(ProtocolFeature.CODE_ACTION_LITERALS)) {
            return List.of();
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return List.of();
        }
        final int start = positions.toOffset(params.range().start());
        final int end = positions.toOffset(params.range().end());
        final Integer trigger = params.context().triggerKind();
        final CodeActionRequest request = CodeActionRequest
                .of(file, TextRange.of(Math.min(start, end), Math.max(start, end)))
                .withOnly(only)
                .withTrigger(trigger != null && trigger == LspCodeActionContext.AUTOMATIC
                        ? CodeActionRequest.Trigger.AUTOMATIC : CodeActionRequest.Trigger.INVOKED)
                .withCheckedFiles(this.checkedFiles(file, context.analysis()));
        final Set<FileId> offerSources = new LinkedHashSet<>();
        final Set<FileId> read = new LinkedHashSet<>();
        final List<String> reasons = new ArrayList<>();
        final List<Computed> computed = CodeActionConversions.resolvesEdits(context.client())
                ? context.analysis().codeActions(request, context.cancellation()).stream()
                        .map(action -> new Computed(action, Set.of())).toList()
                : withEdits(context.analysis().codeActions(request, context.cancellation(), offerSources::add),
                        file, context, reasons, read);
        final Set<CodeAction> leftOut = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<LspCodeAction> answer = CodeActionConversions.codeActions(
                computed.stream().map(Computed::action).toList(), uri, this.session, params.context().diagnostics(),
                context, FeatureHandlers.memoizedPositions(context, file, positions), (action, reason) -> {
                    leftOut.add(action);
                    reasons.add(reason);
                });
        final Set<FileId> edited = new LinkedHashSet<>();
        for (final Computed sent : computed) {
            if (!leftOut.contains(sent.action())) {
                final WorkspaceEdit edit = sent.action().edit();
                edited.addAll(edit == null ? Set.of() : edit.files());
                read.addAll(sent.sources());
            }
        }
        if (!read.isEmpty()) {
            read.addAll(offerSources);
        }
        final List<FileId> changed = this.closedFiles.changed(edited, read, context);
        if (!changed.isEmpty()) {
            return List.of();
        }
        if (context.clientChannel() instanceof ClientChannel channel) {
            channel.reportLeftOut("textDocument/codeAction", "code action", reasons);
        }
        return answer;
    }

    /**
     * Adds the edit to a picked action that was offered without one.
     *
     * <p>The disk is compared whatever the provider answers. An old text of a closed file can be the reason for a
     * missing edit or a failure, and a client without file watching never reports the new one.
     *
     * @param action raw code action of the client
     * @param context captured request context
     * @return the same members with the edit, or {@code action} itself when it has an edit, no data of this server,
     *         names a document without text, or the language has nothing to change
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException with {@code content modified} if the action belongs to another session or revision or a
     *                      closed file that the analysis has read changed on disk, or with {@code request failed} if
     *                      the edit cannot be expressed for the client or reaches a file that must not be edited
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    public JsonObject resolve(@NotNull final JsonObject action, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(context, "context");
        final CodeActionConversions.LazyEdit lazy = CodeActionConversions.LazyEdit.of(action);
        if (lazy == null) {
            return action;
        }
        final Analysis analysis = context.analysis();
        if (!lazy.session().equals(this.session) || lazy.revision() != analysis.revision()) {
            throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
        }
        final FileId file = context.fileOf(lazy.uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return action;
        }
        final WorkspaceEdit edit;
        try {
            edit = analysis.resolveCodeAction(file, lazy.data(), context.cancellation());
        } catch (final QueryException failure) {
            this.requireUnchangedDisk(context);
            throw failure;
        }
        this.requireUnchangedDisk(context);
        if (edit == null) {
            return action;
        }
        final LspWorkspaceEdit converted = WorkspaceEditConversions.workspaceEdit(
                edit, context, FeatureHandlers.memoizedPositions(context, file, positions));
        if (converted == null) {
            throw new RpcException(
                    RpcErrorCodes.REQUEST_FAILED, "the edit of the code action cannot be sent to the client");
        }
        this.closedFiles.requireCurrent(context);
        return Wire.withMember(action, "edit", LspWorkspaceEdit.CODEC.encode(converted));
    }

    /**
     * Requires every closed file that the analysis has read to have the same text on disk.
     *
     * @param context captured request context
     * @throws RpcException with {@code content modified} if one changed; the next request sees its new text
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Blocking
    private void requireUnchangedDisk(@NotNull final LspRequestContext context) {
        if (!this.closedFiles.changedSources(context).isEmpty()) {
            throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
        }
    }

    /**
     * Collects the files whose checks can report into a file.
     *
     * @param file asked file
     * @param analysis captured analysis
     * @return the asked file and every such file known to the analysis
     */
    @NotNull
    private Set<FileId> checkedFiles(@NotNull final FileId file, @NotNull final Analysis analysis) {
        final Set<FileId> result = new LinkedHashSet<>();
        result.add(file);
        for (final VfsPath source : this.sources.apply(analysis.path(file))) {
            final FileId checked = analysis.fileId(source);
            if (checked != null) {
                result.add(checked);
            }
        }
        return result;
    }

    /**
     * Computes the edits of lazy actions for a client that takes only complete ones.
     *
     * @param actions offered actions
     * @param file asked document
     * @param context captured request context
     * @param reasons receives the reason for each action whose edit failed
     * @param read receives the files that the provider read for each action that is missing in the result
     * @return the actions in the same order, each with an edit, without those that change nothing or whose edit failed
     */
    @NotNull
    private static List<Computed> withEdits(@NotNull final List<CodeAction> actions, @NotNull final FileId file,
                                            @NotNull final LspRequestContext context,
                                            @NotNull final List<String> reasons,
                                            @NotNull final Set<FileId> read) {
        final List<Computed> result = new ArrayList<>(actions.size());
        for (final CodeAction action : actions) {
            final String data = action.data();
            if (data == null) {
                result.add(new Computed(action, Set.of()));
                continue;
            }
            final Set<FileId> sources = new LinkedHashSet<>();
            try {
                final WorkspaceEdit edit = context.analysis().resolveCodeAction(
                        file, data, context.cancellation(), sources::add);
                if (edit == null) {
                    read.addAll(sources);
                } else {
                    result.add(new Computed(CodeAction.of(action.title(), action.kind(), edit)
                            .withPreferred(action.isPreferred())
                            .withSolved(action.solved()), sources));
                }
            } catch (final QueryException failure) {
                read.addAll(sources);
                reasons.add(ClientChannel.exceptionText(failure));
            }
        }
        return result;
    }

    /**
     * Holds an action and the files that its late edit was computed from.
     *
     * @param action action to send
     * @param sources files that the provider read for the edit, the asked one included; empty for an action that was
     *                offered with its edit or keeps waiting for it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Computed(@NotNull CodeAction action, @NotNull Set<FileId> sources) {
    }
}
