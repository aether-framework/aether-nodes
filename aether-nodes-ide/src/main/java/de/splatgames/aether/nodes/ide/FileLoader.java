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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Loads immutable file text for paths that have no editor overlay.
 *
 * <p>An analysis host calls a loader lazily on the first read of a path. Calls are serialized per path and engine
 * generation but may run concurrently for distinct paths. A non-null result is memoized until the host receives
 * {@link WorkspaceChange.Builder#diskChanged(VfsPath)}, resets its source lineage or closes. A {@code null} result
 * means that the path does not exist and is memoized under the same rules. A thrown exception is not memoized and
 * becomes a query provider failure: {@link Analysis#parse(FileId, Cancellation)} throws it through a query exception,
 * while {@link Analysis#diagnostics(FileId, Cancellation)} reports {@code AN0950}. A cancellation exception only
 * reports host shutdown when the supplied lifetime token is cancelled; otherwise it is a provider failure.
 *
 * <p>A language server also calls the loader itself, before it sends an edit or places of references: a file that is
 * not open may have changed on disk without a report. Such a call carries the token of its request, can run while the
 * host loads the same path, and its result is only compared. An edit that a user asked for is compared with every file
 * the host has loaded, so the same path has to give the same text until the file changes.
 *
 * <p>In a call of the host, the supplied cancellation is the host lifetime token, cancelled by
 * {@link AnalysisHost#close()}, rather than an individual request token. The host renames returned text to the
 * requested path while preserving its content and BOM length. Implementations must not call the host or an
 * {@link Analysis} from inside {@link #load(VfsPath, Cancellation)}.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe because distinct paths can be loaded concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LoadedFile
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface FileLoader {

    /**
     * Loads one path or reports that it does not exist.
     *
     * @param path the canonical virtual-file path
     * @param cancellation the host lifetime cancellation token, or the token of a request in a call of a server
     * @return the loaded text and locationless load diagnostics, or {@code null} when the path does not exist
     * @throws NullPointerException if {@code path} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if host shutdown is observed
     */
    @Blocking
    @Nullable
    LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation);

    /**
     * Returns a shared loader that treats every path as absent.
     *
     * @return the immutable no-file loader
     */
    @NotNull
    @Contract(pure = true)
    static FileLoader none() {
        return NoFileLoader.INSTANCE;
    }
}

/**
 * Holds the shared allocation-free absent-file loader without publishing a mutable field on the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoFileLoader {

    /**
     * Shared stateless loader.
     */
    @NotNull
    static final FileLoader INSTANCE = (@NotNull final VfsPath path,
                                        @NotNull final Cancellation cancellation) -> {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(cancellation, "cancellation");
        return null;
    };

    /**
     * Prevents construction of the holder.
     */
    private NoFileLoader() {
        throw new AssertionError("no instances");
    }
}
