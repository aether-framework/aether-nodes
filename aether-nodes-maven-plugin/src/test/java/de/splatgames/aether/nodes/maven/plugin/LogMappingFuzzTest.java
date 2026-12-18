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

package de.splatgames.aether.nodes.maven.plugin;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes log chunk boundaries and output-timestamp rejection totality with raw replay bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogMappingFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary append chunking preserves complete non-empty lines")
    void chunkingPreservesLines(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.UTF_8);
        final List<String> whole = writeWhole(text);
        final List<String> chunked = writeChunked(text, data);

        assertThat(chunked).isEqualTo(whole);
        for (final String entry : chunked) {
            final String line = entry.substring(entry.indexOf('|') + 1);
            assertThat(line).isNotEmpty().doesNotContain("\r", "\n");
        }
    }

    @FuzzTest
    @DisplayName("every timestamp either normalizes to decimal seconds, disables conversion, or is rejected")
    void timestampParsesOrRejects(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.UTF_8);
        try {
            final String result = OutputTimestamp.sourceDateEpoch(text);
            if (result != null) {
                assertThat(result).matches("-?[0-9]+");
            }
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).hasMessageStartingWith("invalid outputTimestamp \"");
        }
    }

    /**
     * Appends all decoded text in one call and finalizes it.
     *
     * @param text decoded fuzz text
     * @return recorded Maven entries
     */
    @NotNull
    private static List<String> writeWhole(@NotNull final String text) {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);
        writer.append(text);
        writer.finish();
        return log.entries();
    }

    /**
     * Appends decoded text in positive chunks selected by the raw bytes and finalizes it.
     *
     * @param text decoded fuzz text
     * @param data raw bytes controlling chunk sizes
     * @return recorded Maven entries
     */
    @NotNull
    private static List<String> writeChunked(@NotNull final String text, @NotNull final byte[] data) {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);
        int offset = 0;
        int selector = 0;
        while (offset < text.length()) {
            final int chunk = data.length == 0
                    ? 1
                    : Byte.toUnsignedInt(data[selector % data.length]) % 17 + 1;
            final int end = Math.min(text.length(), offset + chunk);
            writer.append(text, offset, end);
            offset = end;
            selector++;
        }
        writer.finish();
        return log.entries();
    }
}
