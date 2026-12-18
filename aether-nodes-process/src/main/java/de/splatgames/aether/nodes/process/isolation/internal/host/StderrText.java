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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Decodes a byte-tail capture and renders bounded worker standard-error notes.
 *
 * <p>A truncated byte tail may begin inside a UTF-8 sequence. At most three leading continuation bytes are skipped so
 * the retained text does not begin with replacement characters caused only by the capture boundary. Note rendering is
 * the larger isolation counterpart of {@code ExecDiagnostics.stderrNote}'s bounded stderr-note rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StderrText {

    /**
     * Maximum stderr lines retained in a diagnostic note.
     */
    private static final int MAX_LINES = 64;

    /**
     * Maximum stderr body characters retained in a diagnostic note.
     */
    private static final int MAX_BODY_CHARS = 8_192;

    /**
     * Prevents construction of the static utility.
     */
    private StderrText() {
    }

    /**
     * Decodes a captured UTF-8 byte tail.
     *
     * @param tail captured bytes
     * @param truncated whether bytes were discarded before {@code tail}
     * @return decoded text, possibly containing replacement characters for malformed bytes within the capture
     * @throws NullPointerException if {@code tail} is {@code null}
     */
    @NotNull
    static String decode(@NotNull final byte[] tail, final boolean truncated) {
        Objects.requireNonNull(tail, "tail");
        int start = 0;
        if (truncated) {
            while (start < tail.length && start < 3 && isContinuation(tail[start])) {
                start++;
            }
        }
        return new String(tail, start, tail.length - start, StandardCharsets.UTF_8);
    }

    /**
     * Builds a bounded note from decoded worker standard error.
     *
     * @param tail decoded stderr tail
     * @return an empty string for blank input, otherwise a note containing at most the last 64 lines and 8,192 body
     *         characters
     * @throws NullPointerException if {@code tail} is {@code null}
     */
    @NotNull
    static String note(@NotNull final String tail) {
        Objects.requireNonNull(tail, "tail");
        if (tail.isBlank()) {
            return "";
        }
        final List<String> lines = tail.lines().toList();
        final int first = Math.max(0, lines.size() - MAX_LINES);
        final String body = String.join("\n", lines.subList(first, lines.size()));
        int start = Math.max(0, body.length() - MAX_BODY_CHARS);
        if (start > 0 && start < body.length() && Character.isLowSurrogate(body.charAt(start))
                && Character.isHighSurrogate(body.charAt(start - 1))) {
            start++;
        }
        return "worker stderr ended with:\n" + body.substring(start);
    }

    /**
     * Tests the UTF-8 continuation-byte prefix without sign extension.
     *
     * @param value byte to test
     * @return {@code true} when the high bits are {@code 10}
     */
    private static boolean isContinuation(final byte value) {
        return (value & 0xC0) == 0x80;
    }
}
