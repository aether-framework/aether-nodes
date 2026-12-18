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

package de.splatgames.aether.nodes.driver.output;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies manifest byte parity and manifest-first sorted entry writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReproducibleJarWriterTest {

    @Test
    @DisplayName("generated manifest bytes equal the JDK writer for zero, one, and wrapped attributes")
    void matchesJdkManifestWriter() throws IOException {
        final JarOptions empty = JarOptions.reproducible(Map.of());
        final JarOptions one = empty.withManifestAttribute("Main-Class", "demo.Main");
        final JarOptions three = one
                .withManifestAttribute("X-Wrapped", "é".repeat(40))
                .withManifestAttribute("X-End", "yes");
        assertThat(ReproducibleJarWriter.manifestBytes(empty)).containsExactly(jdkManifest(empty));
        assertThat(ReproducibleJarWriter.manifestBytes(one)).containsExactly(jdkManifest(one));
        assertThat(ReproducibleJarWriter.manifestBytes(three)).containsExactly(jdkManifest(three));
    }

    @Test
    @DisplayName("jar writing emits the manifest first, then sorted entries, without extra fields")
    void writesSortedEntriesWithoutExtras() throws IOException {
        final TreeMap<OutputPath, byte[]> entries = new TreeMap<>();
        entries.put(OutputPath.of("b/B.class"), new byte[]{'B'});
        entries.put(OutputPath.of("a.txt"), new byte[]{'A'});
        final byte[] jar = writeJar(JarOptions.reproducible(Map.of()).withCompression(false), entries);

        final List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
                assertThat(entry.getExtra() == null || entry.getExtra().length == 0).isTrue();
                zip.readAllBytes();
            }
        }
        assertThat(names).containsExactly("META-INF/MANIFEST.MF", "a.txt", "b/B.class");
    }

    /**
     * Writes a JDK manifest from the same validated option sequence.
     *
     * @param options jar options
     * @return JDK manifest bytes
     * @throws IOException if the in-memory stream unexpectedly fails
     */
    private static byte @NotNull [] jdkManifest(@NotNull final JarOptions options) throws IOException {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (final Map.Entry<String, String> entry : options.manifestAttributes().entrySet()) {
            manifest.getMainAttributes().put(new Attributes.Name(entry.getKey()), entry.getValue());
        }
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        manifest.write(output);
        return output.toByteArray();
    }

    /**
     * Writes one in-memory jar fixture.
     *
     * @param options jar options
     * @param entries sorted output entries
     * @return complete jar bytes
     * @throws IOException if the in-memory stream unexpectedly fails
     */
    private static byte @NotNull [] writeJar(@NotNull final JarOptions options,
            @NotNull final SortedMap<OutputPath, byte[]> entries) throws IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            ReproducibleJarWriter.write(zip, options, entries);
        }
        return output.toByteArray();
    }
}
