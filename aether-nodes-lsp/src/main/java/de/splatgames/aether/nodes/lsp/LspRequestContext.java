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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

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
}
