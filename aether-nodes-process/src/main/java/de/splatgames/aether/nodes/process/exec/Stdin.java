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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Selects the complete standard-input source for an external program.
 *
 * <p>{@link Empty} closes the child pipe immediately, {@link Bytes} writes an immutable byte snapshot on a platform
 * daemon thread, and {@link FromFile} asks the operating system to read a file directly. Implementations are immutable
 * and thread-safe. The permitted set is complete and will not grow.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Command#withStdin(Stdin)
 */
public sealed interface Stdin permits Stdin.Empty, Stdin.Bytes, Stdin.FromFile {

    /**
     * Returns the shared source that presents immediate end-of-file to the child.
     *
     * @return {@link Empty#INSTANCE}
     */
    @NotNull
    @Contract(pure = true)
    static Stdin empty() {
        return Empty.INSTANCE;
    }

    /**
     * Copies bytes that will be written in order and followed by end-of-file.
     *
     * @param bytes the complete child input
     * @return a new identity-valued immutable byte source
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Stdin of(@NotNull final byte @NotNull [] bytes) {
        return new Bytes(bytes);
    }

    /**
     * Encodes text as UTF-8 bytes that will be followed by end-of-file.
     *
     * <p>Unpaired UTF-16 surrogates use the replacement behaviour of {@link String#getBytes(java.nio.charset.Charset)}.
     *
     * @param text the complete child input text
     * @return a new identity-valued immutable byte source
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Stdin utf8(@NotNull final String text) {
        return new Bytes(Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Selects a file for operating-system-backed standard input.
     *
     * <p>A relative path is resolved by the JDK against the current JVM directory when the process starts. The file
     * must then be a readable regular file in the default file system or the execution settles as {@link
     * ExecOutcome.FailedToStart} with {@link StartFailure#IO_ERROR}.
     *
     * @param file the input file
     * @return a new immutable file source
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Stdin fromFile(@NotNull final Path file) {
        return new FromFile(file);
    }

    /**
     * Represents immediate standard-input end-of-file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Empty implements Stdin {

        /**
         * Shared empty-input value.
         */
        INSTANCE
    }

    /**
     * Holds a defensive snapshot of bytes written to the child by a daemon platform thread.
     *
     * <p>Values deliberately retain identity equality because potentially large byte sequences are command payloads,
     * not
     * map keys. Accessors copy the array. Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Bytes implements Stdin {

        /**
         * Complete immutable input snapshot.
         */
        private final byte @NotNull [] bytes;

        /**
         * Copies one complete input payload.
         *
         * @param bytes source bytes
         * @throws NullPointerException if {@code bytes} is {@code null}
         */
        private Bytes(@NotNull final byte @NotNull [] bytes) {
            this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        }

        /**
         * Returns a defensive copy of the complete input.
         *
         * @return a fresh byte array
         */
        public byte @NotNull [] bytes() {
            return this.bytes.clone();
        }

        /**
         * Returns the number of bytes that will be written.
         *
         * @return the non-negative payload length
         */
        public int length() {
            return this.bytes.length;
        }

        /**
         * Returns a bounded description that never exposes input bytes.
         *
         * @return text containing only the payload length
         */
        @NotNull
        @Override
        public String toString() {
            return "Stdin.Bytes[length=" + this.bytes.length + ']';
        }
    }

    /**
     * Selects a regular readable file as the direct standard-input source.
     *
     * <p>Values are immutable and thread-safe.
     *
     * @param file path passed to the process redirect
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FromFile(@NotNull Path file) implements Stdin {

        /**
         * Rejects an absent path.
         *
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FromFile {
            Objects.requireNonNull(file, "file");
        }
    }
}
