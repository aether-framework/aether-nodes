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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Reads the effective file text by preferring an editor overlay over lazy disk content.
 *
 * <p>The query-context overload records dependencies. The snapshot overload performs root reads for public analysis
 * methods; those reads are intentionally not dependencies of another memo.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FileTexts {

    /**
     * Names every file whose text a query asked for, also one without a text. A request that has to know which files
     * its answer depends on collects the names from the memos, because a memoized query reads nothing again.
     *
     * @since 0.2.0
     */
    @NotNull
    static final Accumulator<FileId> READ_FILES = Accumulator.of("ide.readFiles");

    /**
     * Prevents construction of the static helper.
     */
    private FileTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads effective text as tracked query inputs and names the file in {@link #READ_FILES}.
     *
     * @param context the running query context
     * @param environment the owning host generation
     * @param file the registered file
     * @return the effective current text, or {@code null} when neither source exists
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static CurrentText read(@NotNull final QueryContext context,
                                   @NotNull final HostEnvironment environment,
                                   @NotNull final FileId file) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        context.accumulate(READ_FILES, file);
        final SourceText overlay = context.inputOrNull(HostInputs.OVERLAY, file);
        if (overlay != null) {
            return new CurrentText(overlay, true, List.of());
        }
        final LoadedFile disk = context.inputOrNull(HostInputs.DISK, new DiskKey(environment, file));
        return disk == null ? null : new CurrentText(disk.text(), false, disk.loadDiagnostics());
    }

    /**
     * Reads effective text as an untracked snapshot root input.
     *
     * @param snapshot the open analysis snapshot
     * @param environment the owning host generation
     * @param file the registered file
     * @return the effective current text, or {@code null} when neither source exists
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static CurrentText read(@NotNull final Snapshot snapshot,
                                   @NotNull final HostEnvironment environment,
                                   @NotNull final FileId file) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        final SourceText overlay = snapshot.inputOrNull(HostInputs.OVERLAY, file);
        if (overlay != null) {
            return new CurrentText(overlay, true, List.of());
        }
        final LoadedFile disk = snapshot.inputOrNull(HostInputs.DISK, new DiskKey(environment, file));
        return disk == null ? null : new CurrentText(disk.text(), false, disk.loadDiagnostics());
    }

    /**
     * Carries effective text, its source tier and any locationless load diagnostics.
     *
     * @param text the effective immutable text
     * @param fromOverlay whether the text came from an editor overlay
     * @param loadDiagnostics locationless diagnostics from disk loading
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record CurrentText(@NotNull SourceText text, boolean fromOverlay,
                              @NotNull @Unmodifiable List<Diagnostic> loadDiagnostics) {

        /**
         * Validates components and copies the load diagnostic list.
         *
         * @throws NullPointerException if a reference component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CurrentText {
            Objects.requireNonNull(text, "text");
            loadDiagnostics = List.copyOf(Objects.requireNonNull(loadDiagnostics, "loadDiagnostics"));
        }
    }
}
