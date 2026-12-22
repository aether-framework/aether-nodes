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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Answers {@code textDocument/codeAction} and {@code codeAction/resolve} over one captured analysis scope.
 *
 * <p>Every answer is computed from the current texts. What the client sends about its diagnostics only decides which
 * of them an action names, never what is offered. A late {@code codeAction/resolve} is refused instead of computing
 * an edit for a text the user did not see.
 *
 * <p>The stateless handlers are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CodeActionHandlers {

    /**
     * Prevents construction of the stateless handler collection.
     */
    private CodeActionHandlers() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the actions at a range of one document.
     *
     * <p>A range whose start lies behind its end is read the other way round.
     *
     * @param params decoded code-action parameters
     * @param context captured request context
     * @param sources lookup of the files whose check reports into a file
     * @return actions in the order the user sees them; empty for a document without text and for a client that knows no
     *         action literals
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException if the document URI is invalid
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if a policy or provider fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspCodeAction> codeActions(@NotNull final LspCodeActionParams params,
            @NotNull final LspRequestContext context,
            @NotNull final Function<? super VfsPath, List<VfsPath>> sources) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(sources, "sources");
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
                .withCheckedFiles(checkedFiles(file, context.analysis(), sources));
        return CodeActionConversions.codeActions(
                context.analysis().codeActions(request, context.cancellation()),
                file, uri, params.context().diagnostics(), context,
                FeatureHandlers.memoizedPositions(context, file, positions));
    }

    /**
     * Adds the edit to a picked action that was offered without one.
     *
     * @param action raw code action of the client
     * @param context captured request context
     * @return the same members with the edit, or {@code action} itself when it has an edit, no data of this server, or
     *         names a document without text
     * @throws NullPointerException if an argument is {@code null}
     * @throws RpcException with {@code content modified} if the action belongs to another revision, or with
     *                      {@code request failed} if the edit has no exact positions
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider fails or has no edit
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @NotNull
    public static JsonObject resolve(@NotNull final JsonObject action, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(context, "context");
        final CodeActionConversions.LazyEdit lazy = CodeActionConversions.LazyEdit.of(action);
        if (lazy == null) {
            return action;
        }
        final Analysis analysis = context.analysis();
        if (lazy.revision() != analysis.revision()) {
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
            throw new RpcException(RpcErrorCodes.REQUEST_FAILED, "the edit of the code action has no exact positions");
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
     * @param sources lookup of the files whose check reports into a file
     * @return the asked file and every such file known to the analysis
     */
    @NotNull
    private static Set<FileId> checkedFiles(@NotNull final FileId file, @NotNull final Analysis analysis,
                                            @NotNull final Function<? super VfsPath, List<VfsPath>> sources) {
        final Set<FileId> result = new LinkedHashSet<>();
        result.add(file);
        for (final VfsPath source : sources.apply(analysis.path(file))) {
            final FileId checked = analysis.fileId(source);
            if (checked != null) {
                result.add(checked);
            }
        }
        return result;
    }
}
