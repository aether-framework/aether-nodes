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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Records one ordered discovery candidate and the result of considering it.
 *
 * <p>{@link #source()} identifies the configured, environment, {@code llvm-config}, {@code PATH}, or known-location
 * source. An accepted candidate has a {@link #reason()} of {@code version major.minor.patch}; a rejected candidate uses
 * a stable explanatory phrase. {@code not found} includes a configured or environment symbolic link whose target is
 * missing; {@code file attributes cannot be read} includes a symbolic-link loop. Values are immutable and thread-safe.
 *
 * @param path candidate path, or the empty path when no valid path can represent malformed input
 * @param source non-empty discovery source
 * @param accepted whether the version probe identified the requested kind
 * @param reason non-empty result phrase
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolchainProbe#report(ToolKind)
 */
public record ProbeCandidate(@NotNull Path path, @NotNull String source, boolean accepted, @NotNull String reason) {

    /**
     * Validates that every reference component is present and explanatory text is non-empty.
     *
     * @throws NullPointerException if a reference component is {@code null}
     * @throws IllegalArgumentException if {@code source} or {@code reason} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProbeCandidate {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(reason, "reason");
        if (source.isEmpty()) {
            throw new IllegalArgumentException("source must not be empty");
        }
        if (reason.isEmpty()) {
            throw new IllegalArgumentException("reason must not be empty");
        }
    }
}
