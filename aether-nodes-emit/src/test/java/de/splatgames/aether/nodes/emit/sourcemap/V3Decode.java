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

package de.splatgames.aether.nodes.emit.sourcemap;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Decodes the fixed Source Map v3 schema emitted by tests without sharing writer logic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class V3Decode {

    /**
     * Prevents construction of the test decoder.
     */
    private V3Decode() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses JSON and decodes its mappings field according to ECMA-426 delta rules.
     *
     * @param json the compact writer output
     * @return decoded source and name tables plus ordered segments
     * @throws AssertionError if the fixed schema or mappings are malformed
     */
    @NotNull
    static DecodedMap decode(@NotNull final String json) {
        final JsonReader reader = new JsonReader(json);
        reader.expect('{');
        reader.expectString("version");
        reader.expect(':');
        reader.expect('3');
        reader.expect(',');
        reader.expectString("file");
        reader.expect(':');
        reader.string();
        reader.expect(',');
        String key = reader.string();
        reader.expect(':');
        if (key.equals("sourceRoot")) {
            reader.string();
            reader.expect(',');
            key = reader.string();
            reader.expect(':');
        }
        if (!key.equals("sources")) {
            throw new AssertionError("expected sources field");
        }
        final List<String> sources = reader.stringArray();
        reader.expect(',');
        key = reader.string();
        reader.expect(':');
        if (key.equals("sourcesContent")) {
            final List<String> contents = reader.stringArray();
            if (contents.size() != sources.size()) {
                throw new AssertionError("sourcesContent is not aligned with sources");
            }
            reader.expect(',');
            key = reader.string();
            reader.expect(':');
        }
        if (!key.equals("names")) {
            throw new AssertionError("expected names field");
        }
        final List<String> names = reader.stringArray();
        reader.expect(',');
        reader.expectString("mappings");
        reader.expect(':');
        final String mappings = reader.string();
        reader.expect('}');
        reader.end();
        return new DecodedMap(sources, names, decodeMappings(mappings, sources, names));
    }

    /**
     * Applies map-wide original deltas and per-line generated-column deltas.
     *
     * @param mappings encoded mappings field
     * @param sources decoded source table
     * @param names decoded name table
     * @return ordered decoded segments
     */
    @NotNull
    private static List<Segment> decodeMappings(@NotNull final String mappings, @NotNull final List<String> sources,
                                                @NotNull final List<String> names) {
        final ArrayList<Segment> result = new ArrayList<>();
        int generatedLine = 0;
        int generatedColumn = 0;
        int source = 0;
        int originalLine = 0;
        int originalColumn = 0;
        int name = 0;
        int index = 0;
        boolean firstOnLine = true;
        while (index < mappings.length()) {
            final char marker = mappings.charAt(index);
            if (marker == ';') {
                generatedLine++;
                generatedColumn = 0;
                firstOnLine = true;
                index++;
                continue;
            }
            if (marker == ',') {
                firstOnLine = false;
                index++;
                continue;
            }
            final ArrayList<Integer> fields = new ArrayList<>(5);
            while (index < mappings.length() && mappings.charAt(index) != ',' && mappings.charAt(index) != ';') {
                final long decoded = Base64Vlq.decode(mappings, index);
                if (decoded == Base64Vlq.MALFORMED) {
                    throw new AssertionError("malformed VLQ field at " + index);
                }
                fields.add(Base64Vlq.value(decoded));
                index = Base64Vlq.nextIndex(decoded);
            }
            if (fields.size() != 1 && fields.size() != 4 && fields.size() != 5) {
                throw new AssertionError("segment has " + fields.size() + " fields");
            }
            generatedColumn = (firstOnLine ? 0 : generatedColumn) + fields.get(0);
            if (generatedColumn < 0) {
                throw new AssertionError("negative generated column");
            }
            if (fields.size() == 1) {
                result.add(new Segment(generatedLine, generatedColumn, null, -1, -1, null));
            } else {
                source += fields.get(1);
                originalLine += fields.get(2);
                originalColumn += fields.get(3);
                if (source < 0 || source >= sources.size() || originalLine < 0 || originalColumn < 0) {
                    throw new AssertionError("invalid original position");
                }
                String decodedName = null;
                if (fields.size() == 5) {
                    name += fields.get(4);
                    if (name < 0 || name >= names.size()) {
                        throw new AssertionError("invalid name index");
                    }
                    decodedName = names.get(name);
                }
                result.add(new Segment(
                        generatedLine,
                        generatedColumn,
                        sources.get(source),
                        originalLine,
                        originalColumn,
                        decodedName));
            }
            firstOnLine = false;
        }
        return List.copyOf(result);
    }

    /**
     * Holds a decoded Source Map v3 subset.
     *
     * @param sources source table in JSON order
     * @param names name table in JSON order
     * @param segments decoded generated-position order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DecodedMap(@NotNull List<String> sources, @NotNull List<String> names,
                      @NotNull List<Segment> segments) {

        /**
         * Copies decoded collections to prevent test oracles from mutating them.
         */
        @SuppressWarnings("RequireJavadocComplete")
        DecodedMap {
            sources = List.copyOf(sources);
            names = List.copyOf(names);
            segments = List.copyOf(segments);
        }
    }

    /**
     * Holds one decoded generated segment.
     *
     * @param generatedLine zero-based generated line
     * @param generatedColumn zero-based generated column
     * @param source source entry, or {@code null} for an unmapped segment
     * @param originalLine zero-based original line, or {@code -1}
     * @param originalColumn zero-based original column, or {@code -1}
     * @param name optional decoded name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Segment(int generatedLine, int generatedColumn, @Nullable String source,
                   int originalLine, int originalColumn, @Nullable String name) {
    }

    /**
     * Parses strings and arrays from the writer's fixed compact JSON schema.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class JsonReader {

        /**
         * Input JSON.
         */
        @NotNull
        private final String text;

        /**
         * Next unread UTF-16 offset.
         */
        private int index;

        /**
         * Creates a reader over one compact object.
         *
         * @param text JSON text
         */
        private JsonReader(@NotNull final String text) {
            this.text = text;
        }

        /**
         * Requires one structural character.
         *
         * @param expected expected code unit
         * @throws AssertionError if the next code unit differs
         */
        private void expect(final char expected) {
            if (this.index >= this.text.length() || this.text.charAt(this.index) != expected) {
                throw new AssertionError("expected '" + expected + "' at " + this.index);
            }
            this.index++;
        }

        /**
         * Requires one decoded string value.
         *
         * @param expected expected string
         * @throws AssertionError if the decoded value differs
         */
        private void expectString(@NotNull final String expected) {
            final String actual = this.string();
            if (!actual.equals(expected)) {
                throw new AssertionError("expected string " + expected + " at " + this.index);
            }
        }

        /**
         * Parses one JSON string including surrogate-preserving escapes.
         *
         * @return decoded UTF-16 string
         * @throws AssertionError if the string is malformed
         */
        @NotNull
        private String string() {
            this.expect('"');
            final StringBuilder result = new StringBuilder();
            while (this.index < this.text.length()) {
                final char character = this.text.charAt(this.index++);
                if (character == '"') {
                    return result.toString();
                }
                if (character != '\\') {
                    result.append(character);
                    continue;
                }
                if (this.index == this.text.length()) {
                    throw new AssertionError("unterminated escape");
                }
                final char escaped = this.text.charAt(this.index++);
                switch (escaped) {
                    case '"', '\\', '/' -> result.append(escaped);
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> result.append(this.unicode());
                    default -> throw new AssertionError("invalid escape at " + (this.index - 1));
                }
            }
            throw new AssertionError("unterminated string");
        }

        /**
         * Parses one array containing only strings.
         *
         * @return immutable strings in input order
         */
        @NotNull
        private List<String> stringArray() {
            this.expect('[');
            final ArrayList<String> values = new ArrayList<>();
            if (this.index < this.text.length() && this.text.charAt(this.index) == ']') {
                this.index++;
                return List.of();
            }
            while (true) {
                values.add(this.string());
                if (this.index < this.text.length() && this.text.charAt(this.index) == ']') {
                    this.index++;
                    return List.copyOf(values);
                }
                this.expect(',');
            }
        }

        /**
         * Parses exactly four hexadecimal digits after a Unicode escape marker.
         *
         * @return decoded UTF-16 code unit
         */
        private char unicode() {
            if (this.index + 4 > this.text.length()) {
                throw new AssertionError("short Unicode escape");
            }
            int value = 0;
            for (int digit = 0; digit < 4; digit++) {
                final int hex = Character.digit(this.text.charAt(this.index++), 16);
                if (hex < 0) {
                    throw new AssertionError("invalid Unicode escape");
                }
                value = value * 16 + hex;
            }
            return (char) value;
        }

        /**
         * Requires the complete input to have been consumed.
         *
         * @throws AssertionError if trailing input remains
         */
        private void end() {
            if (this.index != this.text.length()) {
                throw new AssertionError("trailing JSON at " + this.index);
            }
        }
    }
}
