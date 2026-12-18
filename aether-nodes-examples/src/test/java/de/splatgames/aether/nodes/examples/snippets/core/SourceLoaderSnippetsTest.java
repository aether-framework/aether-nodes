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

package de.splatgames.aether.nodes.examples.snippets.core;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled source-loader snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Source-loader snippets")
class SourceLoaderSnippetsTest {

    @Test
    @DisplayName("both loader examples summarize a decoded file identically")
    void summarizesDecodedFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("input.cfg");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);

        assertEquals(file + ": 3 characters", SourceLoaderSnippets.loadSourceFile(file));
        assertEquals(file + ": 3 characters", SourceLoaderSnippets.loadSourceSummary(file));
    }

    @Test
    @DisplayName("strict decoding reports the first malformed byte")
    void reportsMalformedByte() {
        assertEquals("MALFORMED_INPUT at byte 1", SourceLoaderSnippets.decodeStrictly());
    }

    @Test
    @DisplayName("replacement decoding preserves the replacement flag")
    void replacesMalformedByte() {
        assertEquals("a�b, true", SourceLoaderSnippets.replaceMalformedBytes());
    }

    @Test
    @DisplayName("both loader examples summarize a missing file identically")
    void summarizesMissingFile(@TempDir @NotNull final Path directory) {
        final Path file = directory.resolve("missing.cfg");
        final String original = SourceLoaderSnippets.loadSourceFile(file);

        assertEquals(original, SourceLoaderSnippets.loadSourceSummary(file));
        assertEquals(file + ": no such file", original);
    }
}
