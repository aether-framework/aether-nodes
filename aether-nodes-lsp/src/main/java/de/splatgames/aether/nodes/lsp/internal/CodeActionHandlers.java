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
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionContext;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Answers {@code textDocument/codeAction} and {@code codeAction/resolve} over one captured analysis scope.
 *
 * <p>Every answer is computed from the current texts. What the client sends about its diagnostics only decides which
 * of them an action names, never what is offered. A late {@code codeAction/resolve} is refused instead of computing
 * an edit for a text the user did not see. An edit leaves only when it still fits: every closed file it changes has the
 * same text on disk, and for an edit that is computed late, every closed file the analysis has read.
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
     * Reports the failure of a single action whose request still succeeds.
     */
    @NotNull
    private final Consumer<? super QueryException> failures;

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
     * @param failures receives the failure of an action that is left out of an answer
     * @throws NullPointerException if an argument is {@code null}
     */
    public CodeActionHandlers(@NotNull final Function<? super VfsPath, List<VfsPath>> sources,
                              @NotNull final ClosedFileCheck closedFiles,
                              @NotNull final Consumer<? super QueryException> failures) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.closedFiles = Objects.requireNonNull(closedFiles, "closedFiles");
        this.failures = Objects.requireNonNull(failures, "failures");
    }

    /**
     * Computes the actions at a range of one document.
     *
     * <p>A range whose start lies behind its end is read the other way round. For a client that cannot resolve them,
     * the edits of lazy actions are computed here, in the same revision. An action whose edit cannot be computed is
     * reported and left out; the others stay.
     *
     * <p>When an edit reaches a closed file that changed on disk without a report, everything here belongs to an old
     * text. The answer is empty then, and the next request sees the new one. An edit of a lazy action that is computed
     * here is compared as strictly as in {@link #resolve}, with every closed file the analysis has read.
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
        final List<CodeAction> offered = context.analysis().codeActions(request, context.cancellation());
        final boolean late = !CodeActionConversions.resolvesEdits(context.client())
                && offered.stream().anyMatch(action -> action.data() != null);
        final List<CodeAction> actions = late ? this.withEdits(offered, file, context) : offered;
        final List<LspCodeAction> answer = CodeActionConversions.codeActions(
                actions, uri, this.session, params.context().diagnostics(), context,
                FeatureHandlers.memoizedPositions(context, file, positions));
        final List<FileId> changed = late ? this.closedFiles.changedSources(context)
                : this.closedFiles.changed(editedFiles(actions), context);
        return changed.isEmpty() ? answer : List.of();
    }

    /**
     * Adds the edit to a picked action that was offered without one.
     *
     * @param action raw code action of the client
     * @param context captured request context
     * @return the same members with the edit, or {@code action} itself when it has an edit, no data of this server, or
     *         names a document without text
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException with {@code content modified} if the action belongs to another session or revision or a
     *                      closed file that the analysis has read changed on disk, or with {@code request failed} if
     *                      the edit cannot be expressed for the client or reaches a file that must not be edited
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails or has no edit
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
        final WorkspaceEdit edit = analysis.resolveCodeAction(file, lazy.data(), context.cancellation());
        final LspWorkspaceEdit converted = WorkspaceEditConversions.workspaceEdit(
                edit, context, FeatureHandlers.memoizedPositions(context, file, positions));
        if (converted == null) {
            throw new RpcException(
                    RpcErrorCodes.REQUEST_FAILED, "the edit of the code action cannot be sent to the client");
        }
        if (!this.closedFiles.changedSources(context).isEmpty()) {
            throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
        }
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> member : action.members().entrySet()) {
            if (!member.getKey().equals("edit")) {
                result.put(member.getKey(), member.getValue());
            }
        }
        return result.put("edit", converted, LspWorkspaceEdit.CODEC).build();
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
     * @return the actions in the same order, each with an edit, without those whose edit failed
     */
    @NotNull
    private List<CodeAction> withEdits(@NotNull final List<CodeAction> actions, @NotNull final FileId file,
                                       @NotNull final LspRequestContext context) {
        final List<CodeAction> result = new ArrayList<>(actions.size());
        for (final CodeAction action : actions) {
            final String data = action.data();
            if (data == null) {
                result.add(action);
                continue;
            }
            try {
                final WorkspaceEdit edit = context.analysis().resolveCodeAction(file, data, context.cancellation());
                result.add(CodeAction.of(action.title(), action.kind(), edit)
                        .withPreferred(action.isPreferred())
                        .withSolved(action.solved()));
            } catch (final QueryException failure) {
                this.failures.accept(failure);
            }
        }
        return result;
    }

    /**
     * Collects the files that the edits of an answer change.
     *
     * @param actions actions of the answer
     * @return files in the order of first mention
     */
    @NotNull
    private static Set<FileId> editedFiles(@NotNull final List<CodeAction> actions) {
        final Set<FileId> result = new LinkedHashSet<>();
        for (final CodeAction action : actions) {
            if (action.edit() != null) {
                result.addAll(action.edit().files());
            }
        }
        return result;
    }
}
