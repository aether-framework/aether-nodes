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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Loads strict source text for canonical file paths while treating absent or non-file paths as absent.
 *
 * <p>File-system changes are normal values: missing files, directories and paths not representable on the local file
 * system return {@code null}. Decode and size failures return empty or replacement text plus locationless diagnostics.
 * Security failures propagate for the IDE host to isolate. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiskFileLoader implements FileLoader {

    /**
     * Shared strict loader.
     */
    @NotNull
    private static final DiskFileLoader STRICT = new DiskFileLoader(SourceLoader.strict());

    /**
     * Configured source-byte loader.
     */
    @NotNull
    private final SourceLoader loader;

    /**
     * Creates an adapter for one immutable source loader.
     *
     * @param loader configured source loader
     */
    private DiskFileLoader(@NotNull final SourceLoader loader) {
        this.loader = loader;
    }

    /**
     * Returns the shared strict UTF-8 disk loader.
     *
     * @return shared immutable loader
     */
    @NotNull
    public static DiskFileLoader strict() {
        return STRICT;
    }

    /**
     * Creates a disk adapter for a configured source loader.
     *
     * @param loader source loader controlling byte limits and decoding policy
     * @return a new immutable adapter
     * @throws NullPointerException if {@code loader} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static DiskFileLoader of(@NotNull final SourceLoader loader) {
        return new DiskFileLoader(Objects.requireNonNull(loader, "loader"));
    }

    /**
     * Loads one regular local file or reports that the path is absent.
     *
     * @param path canonical virtual-file path
     * @param cancellation host-lifetime cancellation token checked before file-system access
     * @return loaded text and locationless diagnostics, or {@code null} for an absent or non-file path
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested
     * @throws SecurityException if local file access is denied
     */
    @Blocking
    @Nullable
    @Override
    public LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final Path file = path.resource().toPath();
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        final LoadResult result = this.loader.load(file, path.value());
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceText text;
        if (result instanceof LoadResult.Loaded loaded) {
            SourceReports.loaded(diagnostics, loaded, null);
            text = loaded.text();
        } else {
            final LoadResult.Failed failed = (LoadResult.Failed) result;
            if (failed.problem().kind() == LoadProblem.Kind.IO && !Files.exists(file)) {
                return null;
            }
            SourceReports.loadFailed(diagnostics, failed.problem(), null);
            text = failed.replacement() == null ? SourceText.of(path.value(), "") : failed.replacement();
        }
        return new LoadedFile(text, diagnostics.finish().all());
    }

    /**
     * Returns a bounded adapter summary.
     *
     * @return configured source loader summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DiskFileLoader[" + this.loader + ']';
    }
}
