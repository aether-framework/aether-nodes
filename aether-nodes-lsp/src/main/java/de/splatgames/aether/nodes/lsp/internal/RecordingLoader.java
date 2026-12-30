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
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads files for the analysis host of one session and remembers which ones the host has read.
 *
 * <p>The host keeps the text of a file, or that there is none, until it hears of a change. So the remembered files are
 * all that an answer can depend on besides the open documents, whichever request read them first. A file can stay here
 * although the host no longer needs it; none that the host still holds is missing.
 *
 * <p>Instances are thread-safe when the wrapped loader is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class RecordingLoader implements FileLoader {

    /**
     * Loader that reads the disk.
     */
    @NotNull
    private final FileLoader disk;

    /**
     * Paths whose answer the host may still hold.
     */
    @NotNull
    private final Set<VfsPath> read = ConcurrentHashMap.newKeySet();

    /**
     * Wraps the loader of a server.
     *
     * @param disk loader that reads the disk
     * @throws NullPointerException if {@code disk} is {@code null}
     */
    public RecordingLoader(@NotNull final FileLoader disk) {
        this.disk = Objects.requireNonNull(disk, "disk");
    }

    /**
     * Loads one path for the host and remembers it, also when there is no such file.
     *
     * <p>A failure is not remembered, because the host does not keep it either.
     *
     * @param path the canonical virtual-file path
     * @param cancellation the host lifetime cancellation token
     * @return the answer of the wrapped loader
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if host shutdown is observed
     */
    @Blocking
    @Nullable
    @Override
    public LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
        final LoadedFile loaded = this.disk.load(path, cancellation);
        this.read.add(path);
        return loaded;
    }

    /**
     * Returns the loader that reads the disk without remembering anything.
     *
     * @return the wrapped loader
     */
    @NotNull
    public FileLoader disk() {
        return this.disk;
    }

    /**
     * Returns the remembered files.
     *
     * @return paths in canonical order, detached from this loader
     */
    @NotNull
    @Unmodifiable
    public List<VfsPath> readFiles() {
        return this.read.stream().sorted().toList();
    }

    /**
     * Forgets files that the host is about to forget.
     *
     * <p>Call this before the host drops the texts: a file that is loaded again in between is remembered again. Until
     * the host has a new revision, no answer may rely on {@link #readFiles}, because the forgotten files are missing.
     *
     * @param paths files whose texts the host drops
     * @throws NullPointerException if {@code paths} or an element is {@code null}
     */
    public void forget(@NotNull final Collection<VfsPath> paths) {
        Objects.requireNonNull(paths, "paths").forEach(this.read::remove);
    }
}
