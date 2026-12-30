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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Checks places in files against the texts of one snapshot, reading every file once.
 *
 * <p>A loader failure of another file escapes to the enclosing request runner, which reports it under the requesting
 * feature and file rather than inventing a separate request frame for the other file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class TargetCheck {

    /**
     * Open request snapshot used to load other files.
     */
    @NotNull
    private final Snapshot snapshot;

    /**
     * Host generation owning the registry and file inputs.
     */
    @NotNull
    private final HostEnvironment environment;

    /**
     * Words that name a checked place in a failure message, such as {@code navigation target}.
     */
    @NotNull
    private final String subject;

    /**
     * Texts read so far; a file without text maps to {@code null}.
     */
    @NotNull
    private final Map<FileId, SourceText> texts = new HashMap<>();

    /**
     * Creates a check that already knows the text of the requested file.
     *
     * @param snapshot the open request snapshot
     * @param environment the owning host generation
     * @param subject the words that name a checked place in a failure message
     * @param file the requested file
     * @param text its current text
     * @throws NullPointerException if an argument is {@code null}
     */
    TargetCheck(@NotNull final Snapshot snapshot, @NotNull final HostEnvironment environment,
                @NotNull final String subject, @NotNull final FileId file, @NotNull final SourceText text) {
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.texts.put(Objects.requireNonNull(file, "file"), Objects.requireNonNull(text, "text"));
    }

    /**
     * Validates that a range fits the current text of a known file.
     *
     * @param file the file the range refers to
     * @param range the range
     * @throws IllegalArgumentException if the file is unknown, has no text or is shorter than the range
     */
    void range(@NotNull final FileId file, @NotNull final TextRange range) {
        final VfsPath path = this.path(file);
        final SourceText text = this.text(file);
        if (text == null) {
            throw new IllegalArgumentException(
                    this.subject + " file " + FeatureOperations.bounded(path.value()) + " has no text");
        }
        if (range.end() > text.length()) {
            throw new IllegalArgumentException(
                    this.subject + " [" + range.start() + ", " + range.end() + ") ends beyond text length "
                            + text.length() + " of " + FeatureOperations.bounded(path.value()));
        }
    }

    /**
     * Validates that every replacement of an edit fits the current text of its file.
     *
     * <p>The replacements of one file are sorted and never overlap, so the last one ends last.
     *
     * @param edit the edit
     * @throws IllegalArgumentException if a file is unknown, has no text or is shorter than a range
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request or revision is cancelled
     */
    void edit(@NotNull final WorkspaceEdit edit) {
        for (final FileId file : edit.files()) {
            this.snapshot.cancellation().checkCancelled();
            this.range(file, edit.edits(file).getLast().range());
        }
    }

    /**
     * Returns the path of a known file.
     *
     * @param file the file to look up
     * @return its canonical path
     * @throws IllegalArgumentException if the file is unknown
     */
    @NotNull
    VfsPath path(@NotNull final FileId file) {
        final VfsPath path = this.environment.registry().path(file);
        if (path == null) {
            throw new IllegalArgumentException(this.subject + " names unknown file " + file);
        }
        return path;
    }

    /**
     * Returns the text of a known file in the snapshot, reading it at most once.
     *
     * @param file a registered file
     * @return the current text, or {@code null} when the file has none
     */
    @Nullable
    SourceText text(@NotNull final FileId file) {
        final SourceText known = this.texts.get(file);
        if (known != null || this.texts.containsKey(file)) {
            return known;
        }
        final FileTexts.CurrentText current = FileTexts.read(this.snapshot, this.environment, file);
        final SourceText text = current == null ? null : current.text();
        this.texts.put(file, text);
        return text;
    }
}
