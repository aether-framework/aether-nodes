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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.Writer;
import java.util.Objects;

/**
 * Finishes compact JSON records with line-safe escaping and one line feed.
 *
 * <p>The JSON writer deliberately leaves U+2028 and U+2029 raw. JSON Lines consumers commonly treat those code points
 * as physical line separators, so this boundary escapes them before appending the record-delimiting U+000A line feed.
 * Compact JSON can contain either code point only inside a string value, making the replacement unambiguous.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonLine {

    /**
     * Text containing the single U+2028 character.
     */
    @NotNull
    private static final String LINE_SEPARATOR = String.valueOf((char) 0x2028);

    /**
     * Text containing the single U+2029 character.
     */
    @NotNull
    private static final String PARAGRAPH_SEPARATOR = String.valueOf((char) 0x2029);

    /**
     * Prevents construction of the stateless namespace.
     */
    private JsonLine() {
    }

    /**
     * Returns one complete compact JSON record with exactly one terminating line feed.
     *
     * @param compactWriter completed compact JSON writer
     * @return escaped JSON followed by U+000A
     * @throws NullPointerException if {@code compactWriter} is {@code null}
     * @throws IllegalStateException if the JSON document is incomplete
     */
    @NotNull
    static String line(@NotNull final JsonWriter compactWriter) {
        Objects.requireNonNull(compactWriter, "compactWriter");
        return compactWriter.toJson()
                .replace(LINE_SEPARATOR, "\\u2028")
                .replace(PARAGRAPH_SEPARATOR, "\\u2029")
                + '\n';
    }

    /**
     * Writes a fully assembled record with one call to the underlying writer.
     *
     * @param out destination writer
     * @param line complete line to write
     * @throws NullPointerException if {@code out} or {@code line} is {@code null}
     * @throws IOException if the destination rejects the write
     */
    static void write(@NotNull final Writer out, @NotNull final String line) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(line, "line");
        out.write(line);
    }
}
