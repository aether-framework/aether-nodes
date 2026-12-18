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

package de.splatgames.aether.nodes.jvm.output;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes deterministic jar writing and validates each archive through the JDK ZIP and manifest readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarBytesFuzzTest {

    /**
     * Attribute-name alphabet containing valid and invalid positions.
     */
    @NotNull
    private static final List<String> NAME_ALPHABET = List.of("A", "b", "0", "-", "_", ".");

    /**
     * Attribute-value alphabet containing multibyte and forbidden text.
     */
    @NotNull
    private static final List<String> VALUE_ALPHABET = List.of("a", "é", "-", "\n", "\0");

    /**
     * Resource-path alphabet containing valid, ambiguous, and invalid spellings.
     */
    @NotNull
    private static final List<String> PATH_ALPHABET =
            List.of("a", "A", "b", "/", ".", "é", "é", "K", "k", "\\", "\0");

    @FuzzTest
    void readsBackSortedEntries(@NotNull final FuzzedDataProvider data) throws IOException {
        run(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("committed seeds reach empty, one-resource, and wrapped-attribute shapes")
    void committedSeedsReachIntendedShapes() throws IOException {
        final byte[] empty = seed("empty");
        final byte[] oneEntry = seed("one-entry");
        final byte[] wrappedAttribute = seed("wrapped-attribute");

        assertThat(decode(empty).resourcePaths()).isEmpty();
        assertThat(decode(oneEntry).resourcePaths()).containsExactly("a");
        assertThat(decode(oneEntry).resource("a")).containsExactly('X');
        assertThat(decode(wrappedAttribute).manifestAttributes().get("A"))
                .isEqualTo("a".repeat(150));

        run(empty);
        run(oneEntry);
        run(wrappedAttribute);
    }

    /**
     * Writes one decoded specification twice and validates deterministic sorted read-back.
     *
     * @param bytes raw fuzz payload
     * @throws IOException if the in-memory archive cannot be written or read
     */
    private static void run(@NotNull final byte[] bytes) throws IOException {
        final JarSpec spec = decode(bytes);
        final TreeMap<String, byte[]> entries = resources(spec);
        final byte[] first = write(spec, entries);
        final byte[] second = write(spec, entries);
        assertThat(first).containsExactly(second);

        final List<String> names = new ArrayList<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(first))) {
            final ZipEntry manifestEntry = input.getNextEntry();
            assertThat(manifestEntry).isNotNull();
            assertThat(manifestEntry.getName()).isEqualTo(JarBytes.MANIFEST_PATH);
            assertThat(manifestEntry.getExtra()).isNullOrEmpty();
            final Manifest actualManifest = new Manifest(new ByteArrayInputStream(input.readAllBytes()));
            assertThat(actualManifest.getMainAttributes()).isEqualTo(referenceManifest(spec).getMainAttributes());

            for (final Map.Entry<String, byte[]> expected : entries.entrySet()) {
                final ZipEntry entry = input.getNextEntry();
                assertThat(entry).isNotNull();
                names.add(entry.getName());
                assertThat(entry.getName()).isEqualTo(expected.getKey());
                assertThat(entry.getTimeLocal())
                        .isEqualTo(LocalDateTime.ofInstant(spec.timestamp(), ZoneOffset.UTC));
                assertThat(entry.getExtra()).isNullOrEmpty();
                assertThat(input.readAllBytes()).containsExactly(expected.getValue());
            }
            assertThat(input.getNextEntry()).isNull();
        }
        assertThat(names).containsExactlyElementsOf(spec.resourcePaths());
    }

    /**
     * Decodes a bounded immutable specification through public validation methods.
     *
     * @param bytes raw fuzz payload
     * @return validated jar specification
     */
    @NotNull
    private static JarSpec decode(@NotNull final byte[] bytes) {
        final Input input = new Input(bytes);
        JarSpec spec = JarSpec.reproducible().withCompression(input.nextInt(2) == 1);
        final int attributeCount = input.nextInt(5);
        for (int index = 0; index < attributeCount; index++) {
            final String name = input.nextString(NAME_ALPHABET, input.nextInt(16) + 1);
            final String value = input.nextString(VALUE_ALPHABET, input.nextInt(181));
            try {
                spec = spec.withManifestAttribute(name, value);
            } catch (final IllegalArgumentException _) {
                // Invalid fuzz attributes are deliberately skipped.
            }
        }
        final int resourceCount = input.nextInt(9);
        for (int index = 0; index < resourceCount; index++) {
            final String path = input.nextString(PATH_ALPHABET, input.nextInt(65) + 1);
            final byte[] content = input.nextBytes(input.nextInt(33));
            try {
                spec = spec.withResource(path, content);
            } catch (final IllegalArgumentException _) {
                // Invalid or conflicting fuzz resources are deliberately skipped.
            }
        }
        return spec;
    }

    /**
     * Copies all decoded resource arrays into the sorted writer map.
     *
     * @param spec decoded specification
     * @return naturally sorted entries
     */
    @NotNull
    private static TreeMap<String, byte[]> resources(@NotNull final JarSpec spec) {
        final TreeMap<String, byte[]> entries = new TreeMap<>();
        for (final String path : spec.resourcePaths()) {
            entries.put(path, spec.resource(path));
        }
        return entries;
    }

    /**
     * Builds the JDK reference manifest from validated ordered attributes.
     *
     * @param spec decoded specification
     * @return reference manifest
     */
    @NotNull
    private static Manifest referenceManifest(@NotNull final JarSpec spec) {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (final Map.Entry<String, String> attribute : spec.manifestAttributes().entrySet()) {
            manifest.getMainAttributes().putValue(attribute.getKey(), attribute.getValue());
        }
        return manifest;
    }

    /**
     * Writes a complete in-memory archive.
     *
     * @param spec decoded specification
     * @param entries naturally sorted entries
     * @return complete jar bytes
     * @throws IOException if writing fails
     */
    private static byte @NotNull [] write(@NotNull final JarSpec spec,
            @NotNull final TreeMap<String, byte[]> entries) throws IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            JarBytes.write(zip, spec, entries);
        }
        return output.toByteArray();
    }

    /**
     * Reads one committed seed without loading Jazzer's driver implementation.
     *
     * @param name seed file name
     * @return complete seed bytes
     * @throws IOException if the seed cannot be read
     */
    private static byte @NotNull [] seed(@NotNull final String name) throws IOException {
        final String resource = "/de/splatgames/aether/nodes/jvm/output/JarBytesFuzzTestInputs/"
                + "readsBackSortedEntries/" + name;
        try (InputStream input = JarBytesFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing seed " + resource);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Consumes raw fuzz bytes from front to back without depending on Jazzer's regression driver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Input {

        /**
         * Owned fuzz payload.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Next unread byte index.
         */
        private int offset;

        /**
         * Copies one raw fuzz payload.
         *
         * @param bytes source bytes
         */
        private Input(@NotNull final byte[] bytes) {
            this.bytes = Arrays.copyOf(bytes, bytes.length);
        }

        /**
         * Consumes one bounded unsigned value, returning zero after exhaustion.
         *
         * @param bound exclusive positive bound
         * @return value from zero through {@code bound - 1}
         */
        private int nextInt(final int bound) {
            if (this.offset >= this.bytes.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.bytes[this.offset++]) % bound;
        }

        /**
         * Consumes a fixed number of alphabet indexes, stopping at input exhaustion.
         *
         * @param alphabet strings selected by each byte
         * @param length maximum selected element count
         * @return decoded text
         */
        @NotNull
        private String nextString(@NotNull final List<String> alphabet, final int length) {
            final StringBuilder result = new StringBuilder(length);
            for (int index = 0; index < length && this.offset < this.bytes.length; index++) {
                result.append(alphabet.get(nextInt(alphabet.size())));
            }
            return result.toString();
        }

        /**
         * Copies the requested number of remaining raw bytes.
         *
         * @param length maximum byte count
         * @return consumed bytes
         */
        private byte @NotNull [] nextBytes(final int length) {
            final int count = Math.min(length, this.bytes.length - this.offset);
            final byte[] result = Arrays.copyOfRange(this.bytes, this.offset, this.offset + count);
            this.offset += count;
            return result;
        }
    }
}
