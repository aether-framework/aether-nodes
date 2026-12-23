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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspClient;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Changes the workspace while an answer is converted, as a notification on the dispatcher does.
 *
 * <p>The conversion of an edit asks for the URI of every file after the edit was computed. That is the moment of the
 * change.
 *
 * @param scope captured request
 * @param change change of the documents and the host
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ChangingContext(@NotNull RequestScope scope, @NotNull Runnable change) implements LspRequestContext {

    /**
     * Returns the analysis of the request.
     *
     * @return captured analysis
     */
    @NotNull
    @Override
    public Analysis analysis() {
        return this.scope.analysis();
    }

    /**
     * Returns the cancellation of the request.
     *
     * @return captured cancellation
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.scope.cancellation();
    }

    /**
     * Returns the abilities of the client.
     *
     * @return captured capabilities
     */
    @NotNull
    @Override
    public ClientCapabilities client() {
        return this.scope.client();
    }

    /**
     * Returns the channel to the client.
     *
     * @return captured channel
     */
    @NotNull
    @Override
    public LspClient clientChannel() {
        return this.scope.clientChannel();
    }

    /**
     * Returns the workspace folders.
     *
     * @return captured folders
     */
    @NotNull
    @Override
    public List<String> workspaceRoots() {
        return this.scope.workspaceRoots();
    }

    /**
     * Finds a file.
     *
     * @param uri document URI
     * @return its id, or {@code null} when unknown
     */
    @Nullable
    @Override
    public FileId fileOf(@NotNull final String uri) {
        return this.scope.fileOf(uri);
    }

    /**
     * Makes the change and returns a URI.
     *
     * @param file file of the edit
     * @return its URI
     */
    @NotNull
    @Override
    public String uriOf(@NotNull final FileId file) {
        this.change.run();
        return this.scope.uriOf(file);
    }

    /**
     * Returns the positions of a file.
     *
     * @param file the file
     * @return its converter, or {@code null} without a text
     */
    @Nullable
    @Override
    public PositionConverter positions(@NotNull final FileId file) {
        return this.scope.positions(file);
    }

    /**
     * Returns the version of a file.
     *
     * @param file the file
     * @return version when the request was accepted, or {@code null} for a closed file
     */
    @Nullable
    @Override
    public Integer documentVersion(@NotNull final FileId file) {
        return this.scope.documentVersion(file);
    }
}
