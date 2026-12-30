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

package de.splatgames.aether.nodes.ide;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Describes an ordered atomic update to an {@link AnalysisHost} workspace.
 *
 * <p>Operations are interpreted in builder call order. An overlay replaces disk text while an editor buffer is open;
 * removing it falls back to {@link FileLoader}. {@link Builder#diskChanged(VfsPath)} forgets a memoized loader result,
 * and {@link Builder#settings(IdeSettings)} and {@link Builder#folders(List)} replace the workspace settings and
 * folders. Multiple operations of these two kinds are permitted and the last one of each kind wins.
 *
 * <p>For an overlay update, the optional replacement list describes sequential edits from the previous overlay text to
 * the new text. Each range is relative to the result of its predecessor. An empty or inconsistent list is safe and only
 * forces full tokenization; the host never rejects the text because edit metadata is wrong.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=workspaceChangeEdits :
 * final VfsPath path = VfsPath.of("mem:///edit.tiny");
 * try (AnalysisHost host = host()) {
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
 *     host.apply(WorkspaceChange.builder()
 *             .setOverlay(path, "a + c", List.of(new TextReplacement(TextRange.of(4, 5), "c")))
 *             .build());
 *     final Analysis analysis = host.snapshot();
 *     return List.of(analysis.revision(), analysis.text(analysis.fileId(path)).asString());
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Built changes are immutable and thread-safe. A builder is mutable, reusable and confined to one thread; each
 * {@link Builder#build()} takes an independent snapshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisHost#apply(WorkspaceChange)
 */
public final class WorkspaceChange {

    /**
     * Operations in exact builder call order.
     */
    @NotNull
    private final List<Operation> operations;

    /**
     * Copies one builder snapshot.
     *
     * @param operations the operation snapshot
     */
    private WorkspaceChange(@NotNull final List<Operation> operations) {
        this.operations = List.copyOf(operations);
    }

    /**
     * Starts an empty reusable change builder.
     *
     * @return a new builder confined to the calling thread
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Reports whether the change contains no operations.
     *
     * @return {@code true} when applying the change has no effect
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.operations.isEmpty();
    }

    /**
     * Returns the internal operation snapshot in call order.
     *
     * @return the immutable operations consumed by the host
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    List<Operation> operations() {
        return this.operations;
    }

    /**
     * Returns a bounded summary without path or text contents.
     *
     * @return the number of recorded operations
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "WorkspaceChange[operations=" + this.operations.size() + "]";
    }

    /**
     * Marks the closed set of internal operation shapes interpreted by the host.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Operation permits SetOverlay, RemoveOverlay, DiskChanged, SettingsChange, FoldersChange {
    }

    /**
     * Opens or replaces an editor overlay with optional sequential edit metadata.
     *
     * @param path the changed path
     * @param text the complete new overlay text
     * @param applied the copied sequential replacements
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SetOverlay(@NotNull VfsPath path, @NotNull String text,
                      @NotNull @Unmodifiable List<TextReplacement> applied) implements Operation {
    }

    /**
     * Removes an editor overlay so reads fall back to the file loader.
     *
     * @param path the closed path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RemoveOverlay(@NotNull VfsPath path) implements Operation {
    }

    /**
     * Invalidates one memoized disk load.
     *
     * @param path the externally changed path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DiskChanged(@NotNull VfsPath path) implements Operation {
    }

    /**
     * Replaces all workspace settings.
     *
     * @param settings the new immutable settings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SettingsChange(@NotNull IdeSettings settings) implements Operation {
    }

    /**
     * Replaces all workspace folders.
     *
     * @param folders the new folders without duplicates, each ending in a slash when it is hierarchical
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record FoldersChange(@NotNull @Unmodifiable List<VfsPath> folders) implements Operation {
    }

    /**
     * Accumulates ordered workspace operations before an atomic host update.
     *
     * <p>The builder retains no mutable collection supplied by a caller and remains usable after every build.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Mutable operation sequence owned by the builder.
         */
        @NotNull
        private final List<Operation> operations = new ArrayList<>();

        /**
         * Creates an empty builder through {@link WorkspaceChange#builder()}.
         */
        private Builder() {
        }

        /**
         * Opens or replaces one editor overlay.
         *
         * @param path the canonical path whose overlay changes
         * @param text the complete new overlay text
         * @param applied sequential replacements from the preceding overlay text; empty means unknown
         * @return this builder
         * @throws NullPointerException if an argument or replacement element is {@code null}
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder setOverlay(@NotNull final VfsPath path, @NotNull final String text,
                                  @NotNull final List<TextReplacement> applied) {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(text, "text");
            final List<TextReplacement> copy = List.copyOf(Objects.requireNonNull(applied, "applied"));
            this.operations.add(new SetOverlay(path, text, copy));
            return this;
        }

        /**
         * Removes one editor overlay.
         *
         * @param path the canonical path whose buffer closed
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder removeOverlay(@NotNull final VfsPath path) {
            this.operations.add(new RemoveOverlay(Objects.requireNonNull(path, "path")));
            return this;
        }

        /**
         * Invalidates one memoized loader result.
         *
         * @param path the canonical path changed outside the editor
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder diskChanged(@NotNull final VfsPath path) {
            this.operations.add(new DiskChanged(Objects.requireNonNull(path, "path")));
            return this;
        }

        /**
         * Replaces workspace settings when the change is applied.
         *
         * @param settings the complete immutable settings
         * @return this builder
         * @throws NullPointerException if {@code settings} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder settings(@NotNull final IdeSettings settings) {
            this.operations.add(new SettingsChange(Objects.requireNonNull(settings, "settings")));
            return this;
        }

        /**
         * Replaces the workspace folders when the change is applied.
         *
         * <p>A folder is stored as {@link de.splatgames.aether.nodes.source.ResourceId#parent()} spells it, with
         * a slash at the end, so that the path of a file in it starts with the path of the folder. A missing slash is
         * added. A folder that occurs again is left out.
         *
         * <p>A hierarchical folder of another scheme than {@code file} is left out as well when it has a query or a
         * fragment, such as {@code vscode-vfs://github/a/b?ref=1}. The files in it carry the same query behind their
         * own names, so no path of a folder is the start of theirs. In a {@code file} path the two marks are ordinary
         * characters.
         *
         * @param folders the complete folders in the order of the client; copied
         * @return this builder
         * @throws NullPointerException if {@code folders} or an element is {@code null}
         * @since 0.2.0
         * @see FeatureContext#folders()
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder folders(@NotNull final List<VfsPath> folders) {
            Objects.requireNonNull(folders, "folders");
            final LinkedHashSet<VfsPath> distinct = new LinkedHashSet<>();
            for (final VfsPath folder : folders) {
                final VfsPath path = asFolder(Objects.requireNonNull(folder, "folder"));
                if (path != null) {
                    distinct.add(path);
                }
            }
            this.operations.add(new FoldersChange(List.copyOf(distinct)));
            return this;
        }

        /**
         * Adds the slash at the end of a hierarchical path when it is missing.
         *
         * @param path the path of a folder
         * @return the path with a slash at the end, the same path when it has one or is opaque, or {@code null} when a
         *         query or fragment follows the path
         * @since 0.2.0
         */
        @Nullable
        private static VfsPath asFolder(@NotNull final VfsPath path) {
            final String value = path.value();
            if (!value.startsWith("/", value.indexOf(':') + 1)) {
                return path;
            }
            if (!value.startsWith("file:") && (value.indexOf('?') >= 0 || value.indexOf('#') >= 0)) {
                return null;
            }
            return value.endsWith("/") ? path : VfsPath.of(value + '/');
        }

        /**
         * Takes an immutable snapshot of the current operation sequence.
         *
         * @return a new independent workspace change
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public WorkspaceChange build() {
            return new WorkspaceChange(this.operations);
        }
    }
}
