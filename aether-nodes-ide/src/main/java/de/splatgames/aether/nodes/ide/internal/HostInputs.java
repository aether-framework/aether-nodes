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
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Declares generation-specific inputs used by the static IDE queries.
 *
 * <p>The environment input gives query functions their owning host state. Overlay text is written eagerly by host
 * changes. Disk text is loaded lazily through a key that names both the generation and file, allowing one process-wide
 * input definition to serve every host without ambient state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HostInputs {

    /**
     * Shared key for the generation environment input.
     */
    @NotNull
    public static final String HOST = "host";

    /**
     * Current engine-generation environment, seeded once with high durability.
     */
    @NotNull
    public static final InputDef<String, HostEnvironment> ENVIRONMENT = InputDef.of("ide.environment");

    /**
     * Current editor overlay text per file, stored with low durability.
     */
    @NotNull
    public static final InputDef<FileId, SourceText> OVERLAY = InputDef.of("ide.overlay");

    /**
     * Memoized lazy disk text per generation and file.
     */
    @NotNull
    public static final InputDef<DiskKey, LoadedFile> DISK = InputDef
            .<DiskKey, LoadedFile>builder("ide.disk")
            .loader(key -> key.environment().loadDisk(key.file()))
            .build();

    /**
     * Reads the owning environment or rejects use of IDE queries in another engine.
     *
     * @param context the running query context
     * @return the host environment seeded in the current engine
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the engine is not owned by an analysis host
     */
    @NotNull
    static HostEnvironment environment(@NotNull final QueryContext context) {
        final HostEnvironment environment = java.util.Objects.requireNonNull(context, "context")
                .inputOrNull(ENVIRONMENT, HOST);
        if (environment == null) {
            throw new IllegalStateException("IDE queries run only inside an analysis host");
        }
        return environment;
    }

    /**
     * Prevents construction of the static definition holder.
     */
    private HostInputs() {
        throw new AssertionError("no instances");
    }
}
