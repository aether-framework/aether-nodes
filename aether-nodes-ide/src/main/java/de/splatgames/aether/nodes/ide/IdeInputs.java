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

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Declares workspace-wide inputs available to language queries in an analysis host.
 *
 * <p>Only the host owns the incremental engine's writer. Language queries read these definitions through their query
 * context with the {@link #WORKSPACE} key. Open files are sorted by {@link VfsPath}, not by {@link FileId}. File text
 * is exposed through {@link FeatureContext} and host queries rather than as a public input because disk loading
 * requires per-host state.
 *
 * <h2>Compatibility</h2>
 * The input surface is experimental and may change before promotion to stable API.
 *
 * <h2>Thread safety</h2>
 * Definitions are immutable process-wide values and are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IdeQueries
 */
@ApiStatus.Experimental
public final class IdeInputs {

    /**
     * Shared key used for every workspace-wide input.
     */
    @NotNull
    public static final String WORKSPACE = "workspace";

    /**
     * Current immutable workspace settings, stored with medium durability.
     */
    @NotNull
    public static final InputDef<String, IdeSettings> SETTINGS = InputDef.of("ide.settings");

    /**
     * Current immutable open-overlay file list in path order, stored with medium durability.
     */
    @NotNull
    public static final InputDef<String, List<FileId>> OPEN_FILES = InputDef.of("ide.openFiles");

    /**
     * Current immutable workspace folders in the order of the client, stored with medium durability.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final InputDef<String, List<VfsPath>> FOLDERS = InputDef.of("ide.folders");

    /**
     * Prevents construction of the static definition holder.
     */
    private IdeInputs() {
        throw new AssertionError("no instances");
    }
}
