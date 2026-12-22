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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Compares the closed files of an edit with the disk before the edit is sent.
 *
 * <p>The host keeps the text of a closed file until the client reports a change, and a client without file watching
 * never does. An edit computed from an old text would hit other characters, and no version in it lets the client
 * notice. So every feature whose edits can reach a closed file asks here last, after the edit was computed and
 * converted. Between the answer and the moment the editor writes the file a short gap remains; no server can close it.
 *
 * <p>Instances are thread-safe when their loader and callback are.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ClosedFileCheck {

    /**
     * Loader of the server, which reads the disk without the memory of the host.
     */
    @NotNull
    private final FileLoader loader;

    /**
     * Drops the kept texts of files from the host.
     */
    @NotNull
    private final Consumer<? super List<VfsPath>> diskChanged;

    /**
     * Creates a check for one session.
     *
     * @param loader loader that the analysis host of the session uses too
     * @param diskChanged receives all files that changed for one edit at once; called on the request thread, outside of
     *                    any analysis call
     * @throws NullPointerException if an argument is {@code null}
     */
    public ClosedFileCheck(@NotNull final FileLoader loader,
                           @NotNull final Consumer<? super List<VfsPath>> diskChanged) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.diskChanged = Objects.requireNonNull(diskChanged, "diskChanged");
    }

    /**
     * Finds the closed files whose text on disk is not the text the edit was computed for, and makes the host forget
     * the old texts.
     *
     * <p>A file that was open when the request was accepted is never read: its edit carries a version. Neither is a
     * file that {@linkplain WorkspaceEditConversions#mayEdit no edit may reach}. Every other file is loaded once. A
     * file that is gone or cannot be loaded counts as changed; the reason of a failure reaches the user through the
     * diagnostics that follow. When the result is not empty, the revision of {@code context} is over: the caller sends
     * no edit, and the next request sees the new texts.
     *
     * @param files files of the edits, repetitions allowed
     * @param context captured request context the edits were computed in
     * @return changed files in the order of {@code files}; empty when the edits may be sent
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if a file does not belong to the analysis of {@code context}
     * @throws IllegalStateException if the callback rejects the call although the request is not cancelled
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if a document changed or was opened since the
     *                                                                  request was accepted, or if the session closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed; it is polled
     *                                                               for every file
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FileId> changed(@NotNull final Collection<FileId> files, @NotNull final LspRequestContext context) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(context, "context");
        final Map<FileId, VfsPath> changed = new LinkedHashMap<>();
        for (final FileId file : new LinkedHashSet<>(files)) {
            if (context.documentVersion(file) == null && WorkspaceEditConversions.mayEdit(file, context)) {
                context.cancellation().checkCancelled();
                final VfsPath path = context.analysis().path(file);
                if (!this.isCurrent(file, path, context)) {
                    changed.put(file, path);
                }
            }
        }
        if (!changed.isEmpty()) {
            try {
                this.diskChanged.accept(List.copyOf(changed.values()));
            } catch (final IllegalStateException failure) {
                // The session can close here, which ends the request like any other cancellation.
                context.cancellation().checkCancelled();
                throw failure;
            }
        }
        return List.copyOf(changed.keySet());
    }

    /**
     * Loads one closed file and compares its characters with the text of the analysis.
     *
     * <p>The text of the analysis is read last. That read fails when a document was opened meanwhile, so an edit
     * without a version never goes to a document that has one by now.
     *
     * @param file closed file
     * @param path its canonical path
     * @param context captured request context
     * @return whether both texts exist and are equal; a byte order mark does not count
     */
    private boolean isCurrent(@NotNull final FileId file, @NotNull final VfsPath path,
                              @NotNull final LspRequestContext context) {
        LoadedFile loaded;
        try {
            loaded = this.loader.load(path, context.cancellation());
        } catch (final RuntimeException ignored) {
            // The host loads the file again and reports the failure where the user sees it.
            context.cancellation().checkCancelled();
            loaded = null;
        }
        final SourceText known = context.analysis().text(file, context.cancellation());
        return loaded != null && known != null && loaded.text().asString().equals(known.asString());
    }
}
