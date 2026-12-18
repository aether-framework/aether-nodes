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
package de.splatgames.aether.nodes.maven.plugin.it;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Captures one completed nested Maven invocation.
 *
 * @param exitCode Maven process exit code
 * @param log combined standard output followed by standard error
 * @param elapsed measured process lifetime
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MavenLauncher#run(java.nio.file.Path, List, java.util.Map)
 */
record MavenRun(int exitCode, @NotNull String log, @NotNull Duration elapsed) {

    /**
     * Rejects incomplete process results before assertions inspect them.
     *
     * @throws NullPointerException if {@code log} or {@code elapsed} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    MavenRun {
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(elapsed, "elapsed");
    }

    /**
     * Splits the captured log only at LF boundaries and removes a terminal CR from each line.
     *
     * @return immutable log lines in capture order
     */
    @NotNull
    @Unmodifiable
    List<String> lines() {
        return Arrays.stream(this.log.split("\n", -1))
                .map(MavenRun::withoutTrailingCarriageReturn)
                .toList();
    }

    /**
     * Removes the CR half of a CRLF delimiter without changing other Unicode line characters.
     *
     * @param line one LF-delimited line
     * @return {@code line} without one trailing CR
     */
    @NotNull
    private static String withoutTrailingCarriageReturn(@NotNull final String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }
}
