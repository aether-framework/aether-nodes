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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shares deterministic configuration documents and host setup among IDE and LSP tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfIdeFixtures {

    /**
     * Main document containing one unknown key and one resolved include.
     */
    static final String APP = """
            @define PORT 8080
            @include "defaults.conf"
            [server]
            port = ${PORT}
            hots = backup.example.org
            """;

    /**
     * Valid included document defining the required host key.
     */
    static final String DEFAULTS = """
            [server]
            host = example.org
            """;

    /**
     * Valid standalone document used by minimal-client protocol tests.
     */
    static final String M = """
            @define PORT 8080
            [server]
            host = a
            port = ${PORT}
            """;

    /**
     * Unformatted standalone document with comments and repeated blank lines.
     */
    static final String U = "# Server block.\n[ server ]   # main\n\n\n\nhost=example.org   \n"
            + "  port   =   8080\n# trailing note";

    /**
     * Include variants covering macro expansion, failure, raw spelling and inactive branches.
     */
    static final String L = """
            @define D defaults
              @include ${D}.conf
            @include "nope.conf"
            @include defaults.conf
            [server]
            @if defined NOPE
            @include "defaults.conf"
            @endif
            """;

    /**
     * Prevents construction of the fixture namespace.
     */
    private ConfIdeFixtures() {
    }

    /**
     * Applies one ordered overlay update and captures its immutable analysis snapshot.
     *
     * @param host the host receiving the files
     * @param files file names to text in insertion order
     * @return the snapshot after the atomic update
     * @throws NullPointerException if an argument, key or value is {@code null}
     */
    @NotNull
    static Analysis open(@NotNull final AnalysisHost host, @NotNull final Map<String, String> files) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(files, "files");
        final WorkspaceChange.Builder change = WorkspaceChange.builder();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "file name");
            final String text = Objects.requireNonNull(entry.getValue(), "file text");
            change.setOverlay(VfsPath.of("mem:///ws/" + name), text, List.of());
        }
        host.apply(change.build());
        return host.snapshot();
    }

    /**
     * Returns the id assigned to one opened fixture file.
     *
     * @param analysis the snapshot containing the file
     * @param name the fixture file name
     * @return the assigned file id
     * @throws NullPointerException if an argument is {@code null} or the path was not opened
     */
    @NotNull
    static FileId file(@NotNull final Analysis analysis, @NotNull final String name) {
        Objects.requireNonNull(analysis, "analysis");
        Objects.requireNonNull(name, "name");
        return Objects.requireNonNull(analysis.fileId(VfsPath.of("mem:///ws/" + name)), "opened file");
    }
}
