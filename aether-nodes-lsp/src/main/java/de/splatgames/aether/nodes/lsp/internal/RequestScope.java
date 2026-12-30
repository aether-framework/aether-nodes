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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements one immutable request context captured on the endpoint dispatcher.
 *
 * <p>The cancellation token is added when the asynchronous task starts, producing another immutable scope while every
 * other field continues to describe dispatch-time state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RequestScope implements LspRequestContext {

    /**
     * Captured analysis snapshot.
     */
    @NotNull
    private final Analysis analysis;

    /**
     * Captured client capabilities.
     */
    @NotNull
    private final ClientCapabilities client;

    /**
     * Session client channel.
     */
    @NotNull
    private final ClientChannel channel;

    /**
     * Session document URI registry.
     */
    @NotNull
    private final DocumentStore documents;

    /**
     * Captured workspace roots.
     */
    @NotNull
    private final List<String> roots;

    /**
     * States of the open documents when this request was accepted.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<VfsPath, DocumentStore.OpenDocument> opened;

    /**
     * Knows the documents whose version at the client is unknown.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Divergence divergence;

    /**
     * Compares closed files with the disk, or {@code null} for a scope that never does.
     *
     * @since 0.2.0
     */
    @Nullable
    private final ClosedFileCheck closedFiles;

    /**
     * Task cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Captures dispatch-time state of a session that publishes no diagnostics and compares no files.
     *
     * <p>{@link #documentVersionDiverged(FileId)} has no effect then, and {@link #changedOnDisk(Collection)} finds
     * nothing.
     *
     * @param analysis current analysis snapshot
     * @param client initialized client capabilities
     * @param channel client channel
     * @param documents document URI registry
     * @param roots copied workspace roots
     * @throws NullPointerException if an argument or root is {@code null}
     */
    public RequestScope(@NotNull final Analysis analysis,
                        @NotNull final ClientCapabilities client,
                        @NotNull final ClientChannel channel,
                        @NotNull final DocumentStore documents,
                        @NotNull final List<String> roots) {
        this(analysis, client, channel, documents, roots, documents.openDocuments(), new NoDivergence(), null,
                Cancellation.none());
    }

    /**
     * Captures dispatch-time state without request cancellation.
     *
     * <p>This includes the states of the open documents, so the call belongs on the dispatcher or into the change
     * that it describes, where no other change can come between {@code analysis} and the documents.
     *
     * @param analysis current analysis snapshot
     * @param client initialized client capabilities
     * @param channel client channel
     * @param documents document URI registry
     * @param roots copied workspace roots
     * @param divergence knows the documents whose version at the client is unknown
     * @param closedFiles comparison of closed files with the disk
     * @throws NullPointerException if an argument or root is {@code null}
     * @since 0.2.0
     */
    public RequestScope(@NotNull final Analysis analysis,
                        @NotNull final ClientCapabilities client,
                        @NotNull final ClientChannel channel,
                        @NotNull final DocumentStore documents,
                        @NotNull final List<String> roots,
                        @NotNull final Divergence divergence,
                        @NotNull final ClosedFileCheck closedFiles) {
        this(analysis, client, channel, documents, roots, documents.openDocuments(), divergence,
                Objects.requireNonNull(closedFiles, "closedFiles"), Cancellation.none());
    }

    /**
     * Stores complete immutable request state.
     *
     * @param analysis current analysis snapshot
     * @param client initialized client capabilities
     * @param channel client channel
     * @param documents document URI registry
     * @param roots copied workspace roots
     * @param opened immutable states of the open documents
     * @param divergence knows the documents whose version at the client is unknown
     * @param closedFiles comparison of closed files with the disk, or {@code null} for none
     * @param cancellation task cancellation token
     * @throws NullPointerException if an argument other than {@code closedFiles} or a root is {@code null}
     */
    private RequestScope(@NotNull final Analysis analysis,
                         @NotNull final ClientCapabilities client,
                         @NotNull final ClientChannel channel,
                         @NotNull final DocumentStore documents,
                         @NotNull final List<String> roots,
                         @NotNull final Map<VfsPath, DocumentStore.OpenDocument> opened,
                         @NotNull final Divergence divergence,
                         @Nullable final ClosedFileCheck closedFiles,
                         @NotNull final Cancellation cancellation) {
        this.analysis = Objects.requireNonNull(analysis, "analysis");
        this.client = Objects.requireNonNull(client, "client");
        this.channel = Objects.requireNonNull(channel, "channel");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.roots = List.copyOf(Objects.requireNonNull(roots, "roots"));
        this.opened = Objects.requireNonNull(opened, "opened");
        this.divergence = Objects.requireNonNull(divergence, "divergence");
        this.closedFiles = closedFiles;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Returns a copy using the task's linked cancellation token.
     *
     * @param value cancellation token
     * @return new immutable scope
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public RequestScope withCancellation(@NotNull final Cancellation value) {
        return new RequestScope(this.analysis, this.client, this.channel, this.documents, this.roots,
                this.opened, this.divergence, this.closedFiles, Objects.requireNonNull(value, "value"));
    }

    /**
     * Returns the captured analysis snapshot.
     *
     * @return captured analysis snapshot
     */
    @NotNull
    @Override
    public Analysis analysis() {
        return this.analysis;
    }

    /**
     * Returns the linked task cancellation.
     *
     * @return linked task cancellation
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the captured client capabilities.
     *
     * @return captured client capabilities
     */
    @NotNull
    @Override
    public ClientCapabilities client() {
        return this.client;
    }

    /**
     * Returns the session client channel.
     *
     * @return session client channel
     */
    @NotNull
    @Override
    public ClientChannel clientChannel() {
        return this.channel;
    }

    /**
     * Returns the immutable captured workspace roots.
     *
     * @return immutable captured workspace roots
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> workspaceRoots() {
        return this.roots;
    }

    /**
     * Finds a file id after canonicalizing a client URI.
     *
     * @param uri document URI
     * @return assigned file id, or {@code null} when unseen
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws RpcException if the URI is invalid
     */
    @Nullable
    @Override
    public FileId fileOf(@NotNull final String uri) {
        Objects.requireNonNull(uri, "uri");
        try {
            return this.analysis.fileId(DocumentUris.toPath(uri));
        } catch (final IllegalArgumentException failure) {
            final String bounded = ClientChannel.bounded(uri);
            this.channel.report(LspCodes.INVALID_URI, Arg.path("uri", bounded));
            throw new RpcException(RpcErrorCodes.INVALID_PARAMS, bounded + " is not a valid document URI");
        }
    }

    /**
     * Returns the retained client URI or a canonical rendering.
     *
     * @param file assigned file id
     * @return protocol URI text
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is unknown
     */
    @NotNull
    @Override
    public String uriOf(@NotNull final FileId file) {
        final VfsPath path = this.analysis.path(Objects.requireNonNull(file, "file"));
        final String retained = this.documents.uriOf(path);
        return retained == null ? DocumentUris.toUri(path) : retained;
    }

    /**
     * Creates a position converter for current snapshot text.
     *
     * @param file assigned file id
     * @return converter, or {@code null} when no text exists
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    @Override
    public PositionConverter positions(@NotNull final FileId file) {
        final SourceText text = this.analysis.text(Objects.requireNonNull(file, "file"), this.cancellation);
        return text == null ? null : PositionConverter.of(text);
    }

    /**
     * Returns the version of an open document as of dispatch.
     *
     * <p>Whether the client counts another version is asked at the moment of the call. An answer that is computed
     * while the client reports it then names no version that the client would refuse.
     *
     * @param file assigned file id
     * @return version, or {@code null} when the document was not open or its version at the client is unknown
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is unknown
     * @since 0.2.0
     */
    @Nullable
    @Override
    public Integer documentVersion(@NotNull final FileId file) {
        final VfsPath path = this.analysis.path(Objects.requireNonNull(file, "file"));
        final DocumentStore.OpenDocument document = this.opened.get(path);
        return document == null || this.divergence.isDiverged(path, document) ? null : document.version();
    }

    /**
     * Passes an open document on with its state as of dispatch, so that a later edit makes the call void.
     *
     * @param file assigned file id
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is unknown
     * @since 0.2.0
     */
    @Override
    public void documentVersionDiverged(@NotNull final FileId file) {
        final VfsPath path = this.analysis.path(Objects.requireNonNull(file, "file"));
        final DocumentStore.OpenDocument document = this.opened.get(path);
        if (document != null) {
            this.divergence.versionDiverged(path, document);
        }
    }

    /**
     * Compares closed files with the disk.
     *
     * @param files assigned file ids
     * @return changed files in the given order without repetition
     * @throws NullPointerException if {@code files} or an element is {@code null}
     * @throws IllegalArgumentException if a file is unknown
     * @throws IllegalStateException if called inside a provider and a file has to be compared
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @Unmodifiable
    @Override
    public List<FileId> changedOnDisk(@NotNull final Collection<FileId> files) {
        Objects.requireNonNull(files, "files");
        final ClosedFileCheck check = this.closedFiles;
        return check == null ? List.of() : check.changed(List.of(), files, this);
    }

    /**
     * Knows the document states whose version at the client is unknown.
     *
     * <p>Implementations are thread-safe, because requests call them on their own threads.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Divergence {

        /**
         * Records that the client counts another version of a document than the server.
         *
         * @param target canonical path of the document
         * @param document state of the document that the client spoke about; an older one than the current is ignored
         * @throws NullPointerException if an argument is {@code null}
         */
        void versionDiverged(@NotNull final VfsPath target, @NotNull final DocumentStore.OpenDocument document);

        /**
         * Tells whether the client counts another version of a document state than the server.
         *
         * @param target canonical path of the document
         * @param document state of the document that is asked about
         * @return whether an answer about this state must not name its version
         * @throws NullPointerException if an argument is {@code null}
         */
        boolean isDiverged(@NotNull final VfsPath target, @NotNull final DocumentStore.OpenDocument document);
    }

    /**
     * Records nothing, for a session that publishes no diagnostics.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record NoDivergence() implements Divergence {

        /**
         * Ignores a document.
         *
         * @param target canonical path of the document
         * @param document state of the document
         */
        @Override
        public void versionDiverged(@NotNull final VfsPath target,
                                    @NotNull final DocumentStore.OpenDocument document) {
        }

        /**
         * Denies that any version is unknown.
         *
         * @param target canonical path of the document
         * @param document state of the document
         * @return {@code false}
         */
        @Override
        public boolean isDiverged(@NotNull final VfsPath target, @NotNull final DocumentStore.OpenDocument document) {
            return false;
        }
    }
}
