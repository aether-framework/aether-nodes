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

import java.util.List;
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
     * @param file file assigned by the captured analysis
     * @return version of the document, or {@code null} when it was not open
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file does not belong to the analysis lineage
     * @since 0.2.0
     */
    @Nullable
    default Integer documentVersion(@NotNull final FileId file) {
        return null;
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
