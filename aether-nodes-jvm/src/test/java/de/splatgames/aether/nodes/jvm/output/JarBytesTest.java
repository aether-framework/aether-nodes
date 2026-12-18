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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies byte-exact manifest generation and deterministic ZIP entry writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarBytesTest {

    @Test
    @DisplayName("manifest bytes match the JDK for empty, ordinary, wrapped, and split UTF-8 attributes")
    void manifestMatchesJdk() throws IOException {
        assertManifestMatches(JarSpec.reproducible());
        assertManifestMatches(JarSpec.reproducible().withManifestAttribute("Main-Class", "example.Main"));
        assertManifestMatches(JarSpec.reproducible().withManifestAttribute("Long", "a".repeat(150)));
        assertManifestMatches(JarSpec.reproducible()
                .withManifestAttribute("X", "a".repeat(68) + "é-tail"));
    }

    @Test
    @DisplayName("writes the manifest first and entries in natural map order")
    void writesManifestThenSortedEntries() throws IOException {
        final JarSpec spec = JarSpec.reproducible()
                .withTimestamp(Instant.parse("2000-01-01T00:00:00Z"))
                .withCompression(false);
        final TreeMap<String, byte[]> entries = new TreeMap<>();
        entries.put("b/B.class", new byte[]{'B', 'B'});
        entries.put("a.txt", new byte[]{'A'});
        final byte[] jar = writeJar(spec, entries);

        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(jar))) {
            final ZipEntry manifest = input.getNextEntry();
            assertThat(manifest.getName()).isEqualTo("META-INF/MANIFEST.MF");
            assertThat(input.readAllBytes()).containsExactly(JarBytes.manifestBytes(spec.manifestAttributes()));

            final ZipEntry first = input.getNextEntry();
            assertThat(first.getName()).isEqualTo("a.txt");
            assertThat(first.getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(first.getSize()).isEqualTo(1L);
            assertThat(first.getCompressedSize()).isEqualTo(1L);
            assertThat(first.getCrc()).isEqualTo(3_554_254_475L);
            assertThat(first.getExtra()).isNullOrEmpty();
            assertThat(first.getComment()).isNull();
            assertThat(first.getTimeLocal()).isEqualTo(LocalDateTime.of(2000, 1, 1, 0, 0));
            assertThat(input.readAllBytes()).containsExactly('A');

            final ZipEntry second = input.getNextEntry();
            assertThat(second.getName()).isEqualTo("b/B.class");
            assertThat(second.getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(second.getSize()).isEqualTo(2L);
            assertThat(second.getCompressedSize()).isEqualTo(2L);
            assertThat(second.getExtra()).isNullOrEmpty();
            assertThat(second.getComment()).isNull();
            assertThat(second.getTimeLocal()).isEqualTo(LocalDateTime.of(2000, 1, 1, 0, 0));
            assertThat(input.readAllBytes()).containsExactly('B', 'B');
            assertThat(input.getNextEntry()).isNull();
        }
    }

    @Test
    @DisplayName("DEFLATED entries round-trip with the same timestamp and no extra field")
    void writesDeflatedEntries() throws IOException {
        final JarSpec spec = JarSpec.reproducible().withTimestamp(Instant.parse("2000-01-01T00:00:00Z"));
        final TreeMap<String, byte[]> entries = new TreeMap<>();
        entries.put("a.txt", new byte[]{1, 2, 3});
        final byte[] jar = writeJar(spec, entries);

        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(jar))) {
            input.getNextEntry();
            input.readAllBytes();
            final ZipEntry entry = input.getNextEntry();
            assertThat(entry.getName()).isEqualTo("a.txt");
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.DEFLATED);
            assertThat(entry.getTimeLocal()).isEqualTo(LocalDateTime.of(2000, 1, 1, 0, 0));
            assertThat(entry.getExtra()).isNullOrEmpty();
            assertThat(input.readAllBytes()).containsExactly(1, 2, 3);
        }
    }

    @Test
    @DisplayName("rejects null manifest and writer arguments")
    void rejectsNullArguments() throws IOException {
        assertThatNullPointerException().isThrownBy(() -> JarBytes.manifestBytes(null)).withMessage("attributes");
        final TreeMap<String, byte[]> entries = new TreeMap<>();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            assertThatNullPointerException()
                    .isThrownBy(() -> JarBytes.write(null, JarSpec.reproducible(), entries))
                    .withMessage("zip");
            assertThatNullPointerException()
                    .isThrownBy(() -> JarBytes.write(zip, null, entries))
                    .withMessage("spec");
            assertThatNullPointerException()
                    .isThrownBy(() -> JarBytes.write(zip, JarSpec.reproducible(), null))
                    .withMessage("entries");
        }
    }

    /**
     * Compares generated bytes with the JDK manifest writer for one specification.
     *
     * @param spec specification whose attributes are compared
     * @throws IOException if the reference writer fails
     */
    private static void assertManifestMatches(@NotNull final JarSpec spec) throws IOException {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (final var attribute : spec.manifestAttributes().entrySet()) {
            manifest.getMainAttributes().putValue(attribute.getKey(), attribute.getValue());
        }
        final ByteArrayOutputStream expected = new ByteArrayOutputStream();
        manifest.write(expected);

        assertThat(JarBytes.manifestBytes(spec.manifestAttributes())).containsExactly(expected.toByteArray());
    }

    /**
     * Writes one complete in-memory jar through the production byte writer.
     *
     * @param spec immutable jar specification
     * @param entries naturally ordered entry bytes
     * @return complete jar bytes
     * @throws IOException if writing fails
     */
    private static byte @NotNull [] writeJar(@NotNull final JarSpec spec,
            @NotNull final TreeMap<String, byte[]> entries) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            JarBytes.write(zip, spec, entries);
        }
        return bytes.toByteArray();
    }
}
