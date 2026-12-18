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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.SortedMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes deterministic manifest-first jar streams without directory entries, comments, or extra fields.
 *
 * <p>The algorithm mirrors {@code de.splatgames.aether.nodes.driver.output.ReproducibleJarWriter}; identical inputs
 * must produce identical bytes in both modules. Every entry receives the configured UTC local timestamp. STORED entries
 * declare size and CRC before opening; DEFLATED entries use the JDK's default compression level. The utility is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JarBytes {

    /**
     * Canonical generated manifest entry path.
     */
    @NotNull
    static final String MANIFEST_PATH = "META-INF/MANIFEST.MF";

    /**
     * Prevents construction of the stateless jar writer.
     */
    private JarBytes() {
    }

    /**
     * Generates main-section bytes equal to {@link java.util.jar.Manifest#write(java.io.OutputStream)}.
     *
     * <p>The first physical line contains at most 72 UTF-8 bytes. Continuation lines begin with one space and contain
     * at most 71 further bytes. UTF-8 sequences may be split because manifest wrapping is defined over encoded bytes.
     *
     * @param attributes validated additional attributes in insertion order
     * @return bytes ending in one empty CRLF line
     * @throws NullPointerException if {@code attributes} is {@code null}
     */
    static byte @NotNull [] manifestBytes(@NotNull final SequencedMap<String, String> attributes) {
        Objects.requireNonNull(attributes, "attributes");
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        writeManifestLine(output, "Manifest-Version: 1.0");
        for (final Map.Entry<String, String> attribute : attributes.entrySet()) {
            writeManifestLine(output, attribute.getKey() + ": " + attribute.getValue());
        }
        output.write('\r');
        output.write('\n');
        return output.toByteArray();
    }

    /**
     * Writes the generated manifest followed by naturally sorted entries.
     *
     * @param zip open zip stream owned by the caller
     * @param spec normalized immutable jar specification
     * @param entries entry bytes in natural path order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the stream rejects an entry or bytes
     */
    static void write(@NotNull final ZipOutputStream zip,
            @NotNull final JarSpec spec,
            @NotNull final SortedMap<String, byte[]> entries) throws IOException {
        Objects.requireNonNull(zip, "zip");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(entries, "entries");
        final LocalDateTime timestamp = LocalDateTime.ofInstant(spec.timestamp(), ZoneOffset.UTC);
        addEntry(zip, MANIFEST_PATH, manifestBytes(spec.manifestAttributes()), spec.compressed(), timestamp);
        for (final Map.Entry<String, byte[]> entry : entries.entrySet()) {
            addEntry(zip, entry.getKey(), entry.getValue(), spec.compressed(), timestamp);
        }
    }

    /**
     * Adds one timestamped ZIP entry with configured compression semantics.
     *
     * @param zip destination stream
     * @param name portable entry name
     * @param bytes complete entry bytes
     * @param compressed whether to use DEFLATED
     * @param timestamp normalized UTC local timestamp
     * @throws IOException if writing fails
     */
    private static void addEntry(@NotNull final ZipOutputStream zip,
            @NotNull final String name,
            @NotNull final byte[] bytes,
            final boolean compressed,
            @NotNull final LocalDateTime timestamp) throws IOException {
        final ZipEntry entry = new ZipEntry(name);
        entry.setTimeLocal(timestamp);
        if (compressed) {
            entry.setMethod(ZipEntry.DEFLATED);
        } else {
            final CRC32 crc = new CRC32();
            crc.update(bytes);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(bytes.length);
            entry.setCompressedSize(bytes.length);
            entry.setCrc(crc.getValue());
        }
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    /**
     * Writes one logical manifest line with byte-counted continuation wrapping.
     *
     * @param output manifest buffer
     * @param line unwrapped logical line
     */
    private static void writeManifestLine(@NotNull final ByteArrayOutputStream output,
            @NotNull final String line) {
        final byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        final int first = Math.min(72, bytes.length);
        output.write(bytes, 0, first);
        int offset = first;
        while (offset < bytes.length) {
            output.write('\r');
            output.write('\n');
            output.write(' ');
            final int count = Math.min(71, bytes.length - offset);
            output.write(bytes, offset, count);
            offset += count;
        }
        output.write('\r');
        output.write('\n');
    }
}
