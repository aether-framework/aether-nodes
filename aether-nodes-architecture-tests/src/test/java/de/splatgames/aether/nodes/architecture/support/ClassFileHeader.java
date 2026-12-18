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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Represents the fixed eight-byte prefix of a JVM class file.
 *
 * <p>Fields are unsigned values decoded in big-endian order. The record deliberately accepts arbitrary field values so
 * architecture checks can describe malformed and unexpected files. Values are immutable and thread-safe.
 *
 * @param magic unsigned four-byte magic value held in a positive {@code long}
 * @param minorVersion unsigned two-byte class-file minor version
 * @param majorVersion unsigned two-byte class-file major version
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ClassFileHeader(long magic, int minorVersion, int majorVersion) {

    /**
     * Number of bytes in a complete class-file header prefix.
     */
    public static final int LENGTH = 8;

    /**
     * Unsigned JVM class-file magic value.
     */
    public static final long MAGIC = 0xCAFEBABEL;

    /**
     * Decodes a class-file header prefix in big-endian order.
     *
     * <p>Bytes after the first {@value #LENGTH} are ignored. A shorter array returns {@code null} rather than partially
     * describing a header.
     *
     * @param prefix bytes beginning at class-file offset zero
     * @return decoded header, or {@code null} when fewer than eight bytes are available
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ClassFileHeader parse(@NotNull final byte[] prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.length < LENGTH) {
            return null;
        }
        final long decodedMagic = ((long) prefix[0] & 0xFFL) << 24
                | ((long) prefix[1] & 0xFFL) << 16
                | ((long) prefix[2] & 0xFFL) << 8
                | (long) prefix[3] & 0xFFL;
        final int decodedMinor = (prefix[4] & 0xFF) << 8 | prefix[5] & 0xFF;
        final int decodedMajor = (prefix[6] & 0xFF) << 8 | prefix[7] & 0xFF;
        return new ClassFileHeader(decodedMagic, decodedMinor, decodedMajor);
    }

    /**
     * Reads and decodes only the fixed header prefix of a file.
     *
     * @param file file to read from offset zero
     * @return decoded header, or {@code null} when the file is shorter than eight bytes
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws UncheckedIOException if the file cannot be opened or read
     */
    @Nullable
    public static ClassFileHeader read(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        try (InputStream input = Files.newInputStream(file)) {
            return parse(input.readNBytes(LENGTH));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Reports whether the prefix carries the JVM class-file magic value.
     *
     * @return {@code true} when {@link #magic()} equals {@value #MAGIC}
     */
    @Contract(pure = true)
    public boolean isClassFile() {
        return this.magic == MAGIC;
    }
}
