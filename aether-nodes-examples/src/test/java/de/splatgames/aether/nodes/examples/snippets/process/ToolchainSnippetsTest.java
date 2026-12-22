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

import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles and exercises the toolchain discovery snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Toolchain snippets")
class ToolchainSnippetsTest {

    @Test
    @Timeout(60)
    @DisplayName("findClang returns an absence marker or a three-part version and absolute path")
    void findsClang() {
        final String found = ToolchainSnippets.findClang();
        assertTrue(
                found.equals("no clang installation")
                        || found.matches("\\d+\\.\\d+\\.\\d+ .+")
                        && Path.of(found.substring(found.indexOf(' ') + 1)).isAbsolute(),
                () -> "neither an absence marker nor a version and an absolute path: " + found);
    }

    @Test
    @DisplayName("configuredReport explains a missing configured path without falling back")
    void reportsMissingConfiguredPath(@TempDir @NotNull final Path temporary) {
        assertEquals(
                java.util.List.of("configured: not found"),
                ToolchainSnippets.configuredReport(temporary.resolve("missing-gcc")));
    }

    @Test
    @DisplayName("keyMaterial returns none when the configured compiler is missing")
    void reportsMissingKeyMaterial(@TempDir @NotNull final Path temporary) {
        final ToolchainProbe probe = ToolchainProbe.system()
                .withEnvironment(Map.of())
                .withConfigured(ToolKind.CC, temporary.resolve("missing-cc"));

        assertEquals("none", ToolchainSnippets.keyMaterial(probe));
    }
}
