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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Exposes immutable server state captured when one typed request was dispatched.
 *
 * <p>The context remains valid only during its handler call. Its immutable fields and thread-safe collaborators make
 * it safe for that virtual-thread call. URI lookup canonicalizes client input and reports {@code AN0976} before
 * rejecting invalid URI text as invalid request parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface LspRequestContext {

    /**
     * Returns the analysis snapshot captured at dispatch.
     *
     * @return analysis snapshot captured at dispatch
     */
    @NotNull
    Analysis analysis();

    /**
     * Returns cancellation combining client cancellation, shutdown and deadline.
     *
     * @return cancellation for the handler call
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns client capabilities captured after initialization.
     *
     * @return initialized client capabilities
     */
    @NotNull
    ClientCapabilities client();

    /**
     * Returns the non-blocking channel to the connected client.
     *
     * @return client channel for notifications and requests
     */
    @NotNull
    LspClient clientChannel();

    /**
     * Returns the workspace-root URI spellings captured at dispatch.
     *
     * @return immutable copied workspace roots in client order
     */
    @NotNull
    @Unmodifiable
    List<String> workspaceRoots();

    /**
     * Finds the snapshot file assigned to a client document URI.
     *
     * @param uri document URI
     * @return assigned file id, or {@code null} when unseen
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws de.splatgames.aether.nodes.json.rpc.RpcException if the URI is invalid
     */
    @Nullable
    FileId fileOf(@NotNull final String uri);

    /**
     * Returns the client's retained URI spelling or renders a URI for an unnamed path.
     *
     * @param file file assigned by the captured analysis
     * @return protocol URI text
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis lineage
     */
    @NotNull
    String uriOf(@NotNull final FileId file);

    /**
     * Builds a UTF-16 position converter for current snapshot text.
     *
     * @param file file assigned by the captured analysis
     * @return converter, or {@code null} when this revision has no text
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if analysis was cancelled
     */
    @Nullable
    PositionConverter positions(@NotNull final FileId file);

    /**
     * Returns the version the client had given an open document when this request was accepted.
     *
     * <p>An answer that carries edits names this version, because the edits belong to the text of {@link #analysis()}.
     * The document may have a newer version by the time the handler asks; that one is never returned.
     *
     * <p>After {@link #documentVersionDiverged(FileId)} the version that the client counts is unknown, and the result
     * is {@code null} until the client changes, closes or opens the document again. Pass the {@code null} on in the
     * edit. A client applies an edit without a version and may refuse one with a version that is not its own. So
     * {@code null} does not mean that the file is closed; {@link Analysis#openFiles()} has the open ones.
     *
     * <p>The client cannot refuse an edit without a version, even when it no longer fits the text. So a handler that
     * computes an edit itself calls {@link #changedOnDisk(Collection)} with all files of the edit as its last step,
     * directly before it answers. That call finds the closed files that have changed, and it ends the request with an
     * exception when an open file has changed since the request was accepted.
     *
     * @param file file assigned by the captured analysis
     * @return version of the document, or {@code null} when it was not open or the version at the client is unknown
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis lineage
     * @since 0.2.0
     */
    @Nullable
    default Integer documentVersion(@NotNull final FileId file) {
        return null;
    }

    /**
     * Tells the server that the client counts another version of an open document than the one it last reported.
     *
     * <p>Some clients raise the version of a document without a {@code textDocument/didChange}, for example IntelliJ
     * after it has reloaded a file whose text is the same. Such a client drops every diagnostics list that names the
     * version known to the server. The call belongs in a request that the client sends after a reload.
     *
     * <p>The client may ask for this only while its text of the document equals the one of the server. The server
     * cannot check that. With another text, the messages and edits that name no version hit the wrong characters, and
     * the client has no way to notice. When the text differs, the client sends the change instead.
     *
     * <p>The server sends the current diagnostics of the document at once and names no version, which the protocol
     * allows and such a client accepts. It sends them also when they are the same as before or none. When the current
     * text has not been checked yet, nothing is sent now and the result of the check follows. Until the client
     * changes, closes or opens the document again, every later list for it names no version either. The same holds for
     * the edits of renames and code actions, because the client may refuse one that names the old version.
     *
     * <p>A second call sends the list once more. The call has no effect for a file that was not open when this request
     * was accepted, and none when the client has changed, closed or opened the document since. From now on
     * {@link #documentVersion(FileId)} returns {@code null} for the document, also in this request; the text of
     * {@link #analysis()} stays. The call does not wait for a check and is also allowed inside the action of
     * {@link #inFile(FileId, Function)}. The list can reach the client before the answer to this request. A client
     * that asks for an edit next waits for this answer first.
     *
     * <p>The default implementation does nothing. The context that a server passes to its handlers overrides it.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=reloadedDocumentRequest :
     * server.request("tiny/documentReloaded", LineCountParams.CODEC, JsonCodecs.RAW, (params, context) -> {
     *     final FileId file = context.fileOf(params.uri());
     *     if (file != null) {
     *         context.documentVersionDiverged(file);
     *     }
     *     return null;
     * });
     * }
     * <!-- @formatter:on -->
     *
     * @param file file assigned by the captured analysis
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis lineage
     * @since 0.2.0
     */
    default void documentVersionDiverged(@NotNull final FileId file) {
        Objects.requireNonNull(file, "file");
    }

    /**
     * Finds the closed files among some files whose text on disk is not the one of {@link #analysis()}.
     *
     * <p>The server keeps the text of a closed file until the client reports a change, and a client without file
     * watching never does. Positions in such a file then point at other characters. A handler asks here before it
     * answers with places in files that may be closed. The built-in requests for references, renames and code actions
     * do the same.
     *
     * <p>Every file that was not open when this request was accepted is loaded once more and compared, so name only
     * the files of your answer. A file that is gone or cannot be loaded counts as changed. An open file and one whose
     * text the server never read are left out. The server does not look for changes in files that you do not name.
     *
     * <p>When the result is not empty, the server has dropped the old texts, and the analysis of this request can
     * compute nothing more. The next request sees the new texts. End this one with an error, as in the example, so
     * that the client can ask again.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=closedFileRequest :
     * server.request("tiny/lastLine", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
     *     final FileId file = context.fileOf(params.uri());
     *     final PositionConverter positions = file == null ? null : context.positions(file);
     *     if (positions == null) {
     *         return null;
     *     }
     *     final int line = positions.toPosition(positions.text().length()).line();
     *     if (!context.changedOnDisk(List.of(file)).isEmpty()) {
     *         throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
     *     }
     *     return line;
     * });
     * }
     * <!-- @formatter:on -->
     *
     * @param files files assigned by the captured analysis, repetitions allowed
     * @return changed files in the given order without repetition; empty when the answer still fits
     * @throws NullPointerException if {@code files} or an element is {@code null}
     * @throws IllegalArgumentException if a file does not belong to the analysis lineage
     * @throws IllegalStateException if called inside the action of {@link #inFile(FileId, Function)} and a file has to
     *                               be compared
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if anything in the workspace changed since this
     *                                                                  request was accepted, or if the session closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if {@link #cancellation()} is cancelled
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @Unmodifiable
    default List<FileId> changedOnDisk(@NotNull final Collection<FileId> files) {
        Objects.requireNonNull(files, "files");
        return List.of();
    }

    /**
     * Runs one action with the feature context of a file, under the cancellation of this request.
     *
     * <p>This is {@link Analysis#inFile(FileId, Cancellation, Function)} on {@link #analysis()} with
     * {@link #cancellation()}. The action sees the same text, syntax tree, settings and queries as a hover or
     * definition provider, all of one revision. Its context ends with the action, so the action returns what the
     * response needs. The action must not call a computing method of the analysis or wait for another thread that does.
     *
     * <p>A handler lets the declared exceptions pass. The server answers a cancellation by the client, by the
     * deadline or by a newer revision with the matching protocol error, and every other failure with an internal error
     * and {@code AN0975}. That includes an {@link de.splatgames.aether.nodes.json.rpc.RpcException} thrown by the
     * action; throw a protocol error of your own outside the action.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=typedFileRequest :
     * server.request("tiny/firstWord", LineCountParams.CODEC, JsonCodecs.STRING, (params, context) -> {
     *     final FileId file = context.fileOf(params.uri());
     *     return file == null ? null : context.inFile(file, features -> {
     *         final SyntaxToken first = features.syntax().tree().root().firstToken();
     *         return first == null ? null : first.text();
     *     });
     * });
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> the action's result type
     * @param file file assigned by the captured analysis
     * @param action the action to run; its result may be {@code null}
     * @return the action's result, or {@code null} when the action returned {@code null}, the file has no text or its
     *         text exceeds the document limit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called on the thread of an action or a provider of the same host
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request, its revision or the host ended
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if loading, parsing, a query or the action fails
     * @since 0.2.0
     */
    @Blocking
    @Nullable
    default <T> T inFile(@NotNull final FileId file,
                         @NotNull final Function<? super FeatureContext, ? extends T> action) {
        return this.analysis().inFile(file, this.cancellation(), action);
    }
}
