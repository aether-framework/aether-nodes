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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.process.toolchain.ProbeCandidate;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;

/**
 * Supplies complete external-tool discovery and cache-key examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ToolchainSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ToolchainSnippets() {
    }

    /**
     * Finds the first clang installation visible to the system probe.
     *
     * @return version and path, or an absence marker
     */
    @NotNull
    public static String findClang() {
        // @formatter:off
        // @start region="findClang"
        final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
        if (clang == null) {
            return "no clang installation";
        }
        return clang.version().number() + " " + clang.executable();
        // @end
        // @formatter:on
    }

    /**
     * Reports why one explicitly configured GCC path is accepted or rejected.
     *
     * @param executable configured executable path
     * @return immutable source and reason strings
     */
    @NotNull
    public static @Unmodifiable List<String> configuredReport(@NotNull final Path executable) {
        // @formatter:off
        // @start region="configuredReport"
        final List<ProbeCandidate> candidates = ToolchainProbe.system()
                .withConfigured(ToolKind.GCC, executable)
                .report(ToolKind.GCC);
        return candidates.stream()
                .map(candidate -> candidate.source() + ": " + candidate.reason())
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Returns a discovered C compiler's content-derived key material.
     *
     * @param probe configured probe
     * @return fingerprint or an absence marker
     */
    @NotNull
    public static String keyMaterial(@NotNull final ToolchainProbe probe) {
        // @formatter:off
        // @start region="keyMaterial"
        final ToolInstallation compiler = probe.find(ToolKind.CC);
        return compiler == null ? "none" : compiler.fingerprint();
        // @end
        // @formatter:on
    }
}
