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
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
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
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Decides whether an edit still fits the texts it was computed for, right before it is sent.
 *
 * <p>The host keeps the text of a closed file until the client reports a change, and a client without file watching
 * never does. An edit computed from an old text would hit other characters, and no version in it lets the client
 * notice. The same holds for an open document when the client takes edits without versions. So every feature that sends
 * an edit asks here last, after the edit was computed and converted. An answer with places in closed files, such as
 * references, asks for these files only.
 *
 * <p>There are two ways to ask. {@link #changed} looks at the files that the edit changes and at those that it was
 * computed from, as far as the caller knows them, which is cheap enough for a request on every move of the caret.
 * {@link #changedSources} looks at every closed file that the analysis has read. An
 * edit that has to be complete, such as a rename, needs that: a closed file without a place in the edit can have one by
 * now. Between the answer and the moment the editor applies it a short gap remains; no server can close it.
 *
 * <p>Instances are thread-safe when their loader and callback are.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ClosedFileCheck {

    /**
     * Loader of the host, which knows the files that the host has read.
     */
    @NotNull
    private final RecordingLoader loader;

    /**
     * Returns the latest revision of the host, or a number that no analysis has while a change is being applied.
     */
    @NotNull
    private final LongSupplier revision;

    /**
     * Drops the kept texts of files from the host.
     */
    @NotNull
    private final Consumer<? super List<VfsPath>> diskChanged;

    /**
     * Creates a check for one session.
     *
     * @param loader loader that the analysis host of the session uses
     * @param revision returns the latest revision of that host, or a number that no analysis has while a change is
     *                 being applied; from the moment the loader forgets a file until the host has dropped its text, it
     *                 must not return the old revision
     * @param diskChanged receives all files that changed for one edit at once; called on the request thread, outside of
     *                    any analysis call
     * @throws NullPointerException if an argument is {@code null}
     */
    public ClosedFileCheck(@NotNull final RecordingLoader loader,
                           @NotNull final LongSupplier revision,
                           @NotNull final Consumer<? super List<VfsPath>> diskChanged) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.revision = Objects.requireNonNull(revision, "revision");
        this.diskChanged = Objects.requireNonNull(diskChanged, "diskChanged");
    }

    /**
     * Finds the closed files among the targets and sources of an edit whose text on disk is not the text the edit was
     * computed with, and makes the host forget the old texts.
     *
     * <p>A file that was open when the request was accepted is never read: the client reports each of its changes.
     * Neither is a target that {@linkplain WorkspaceEditConversions#mayEdit no edit may reach}. Every other file is
     * loaded once. A file that is gone or cannot be loaded counts as changed; the reason of a failure reaches the user
     * through the diagnostics that follow. When the result is not empty, the revision of {@code context} is over: the
     * caller sends no edit, and the next request sees the new texts.
     *
     * @param edited files of the edits, repetitions allowed
     * @param read files that the edits were computed from, repetitions allowed; one that the host never
     *             loaded is ignored
     * @param context captured request context the edits were computed in
     * @return changed files in the order of {@code edited}, then of {@code read}; empty when the edits may be sent
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if a file does not belong to the analysis of {@code context}
     * @throws IllegalStateException if the callback rejects the call although the request is not cancelled
     * @throws QueryCancelledException if anything in the workspace changed since the request was accepted, open
     *                                 documents included, or if the session closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed; it is polled
     *                                                               for every file
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FileId> changed(@NotNull final Collection<FileId> edited, @NotNull final Collection<FileId> read,
                                @NotNull final LspRequestContext context) {
        Objects.requireNonNull(edited, "edited");
        Objects.requireNonNull(read, "read");
        Objects.requireNonNull(context, "context");
        final Set<FileId> files = new LinkedHashSet<>();
        edited.stream().filter(file -> WorkspaceEditConversions.mayEdit(file, context)).forEach(files::add);
        if (!read.isEmpty()) {
            final Set<VfsPath> loaded = Set.copyOf(this.loader.readFiles());
            read.stream().filter(file -> loaded.contains(context.analysis().path(file))).forEach(files::add);
        }
        return this.compare(List.copyOf(files), context);
    }

    /**
     * Finds all closed files that the analysis has read and whose text on disk is another one by now, and makes the
     * host forget the old texts.
     *
     * <p>This includes files that did not exist when they were read and files that no edit may reach. It costs one load
     * for each closed file the host has read, so it belongs to requests that a user starts. When the result is not
     * empty, the revision of {@code context} is over, as for {@link #changed}.
     *
     * @param context captured request context
     * @return changed files in canonical path order; empty when everything the analysis has read is current
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the callback rejects the call although the request is not cancelled
     * @throws QueryCancelledException if anything in the workspace changed since the request was accepted, open
     *                                 documents included, or if the session closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed; it is polled
     *                                                               for every file
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FileId> changedSources(@NotNull final LspRequestContext context) {
        final Analysis analysis = Objects.requireNonNull(context, "context").analysis();
        return this.compare(this.loader.readFiles().stream()
                .map(analysis::fileId).filter(Objects::nonNull).toList(), context);
    }

    /**
     * Requires the request to belong to the latest revision of the host.
     *
     * <p>{@link #changed} and {@link #changedSources} end with this. A caller that still converts its edit afterwards
     * calls it once more, directly before it returns the edit.
     *
     * @param context captured request context
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws QueryCancelledException if anything in the workspace changed since the request was accepted, or is
     *                                 changing now
     */
    public void requireCurrent(@NotNull final LspRequestContext context) {
        if (Objects.requireNonNull(context, "context").analysis().revision() != this.revision.getAsLong()) {
            throw QueryCancelledException.of(CancelReason.NEW_REVISION);
        }
    }

    /**
     * Compares the closed ones of some files with the disk and then requires the latest revision.
     *
     * @param files files without repetition
     * @param context captured request context
     * @return changed files in the given order
     */
    @NotNull
    @Unmodifiable
    private List<FileId> compare(@NotNull final List<FileId> files, @NotNull final LspRequestContext context) {
        final Map<FileId, VfsPath> changed = new LinkedHashMap<>();
        for (final FileId file : files) {
            if (!WorkspaceEditConversions.isOpen(file, context)) {
                context.cancellation().checkCancelled();
                final VfsPath path = context.analysis().path(file);
                if (!this.isCurrent(file, path, context)) {
                    changed.put(file, path);
                }
            }
        }
        this.requireCurrent(context);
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
     * <p>A text that the analysis cannot read is one it did not use, so the file counts as changed.
     *
     * @param file closed file
     * @param path its canonical path
     * @param context captured request context
     * @return whether both texts are equal or both are missing; a byte order mark does not count
     */
    private boolean isCurrent(@NotNull final FileId file, @NotNull final VfsPath path,
                              @NotNull final LspRequestContext context) {
        final LoadedFile loaded;
        final SourceText known;
        try {
            loaded = this.loader.disk().load(path, context.cancellation());
            known = context.analysis().text(file, context.cancellation());
        } catch (final QueryCancelledException ended) {
            throw ended;
        } catch (final RuntimeException ignored) {
            // The host loads the file again and reports the failure where the user sees it.
            context.cancellation().checkCancelled();
            return false;
        }
        return loaded == null || known == null ? loaded == null && known == null
                : loaded.text().asString().equals(known.asString());
    }
}
