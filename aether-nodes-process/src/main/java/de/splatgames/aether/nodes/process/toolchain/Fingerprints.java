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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Produces deterministic length-delimited SHA-256 tool-installation fingerprints.
 *
 * <p>Length prefixes distinguish field boundaries and stdout from stderr. Prefix arguments are joined with NUL, a unit
 * rejected inside command arguments, so distinct argument sequences cannot collide through concatenation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Fingerprints {

    /**
     * Prevents instantiation of the digest utility.
     */
    private Fingerprints() {
    }

    /**
     * Hashes file identity and observed version-command content in stable field order.
     *
     * @param kind requested tool kind
     * @param executable absolute as-found executable path
     * @param realPath real executable path at probe time
     * @param size real-file size at probe time
     * @param mtime real-file modification time at probe time
     * @param prefix prefix arguments supplied before the version command
     * @param stdout captured version-command standard output
     * @param stderr captured version-command standard error
     * @return 64 lower-case hexadecimal SHA-256 digits
     * @throws NullPointerException if a reference argument or prefix element is {@code null}
     * @throws IllegalArgumentException if {@code size} is negative
     */
    @NotNull
    @Contract(pure = true)
    static String of(@NotNull final ToolKind kind,
            @NotNull final Path executable,
            @NotNull final Path realPath,
            final long size,
            @NotNull final FileTime mtime,
            @NotNull final List<String> prefix,
            @NotNull final String stdout,
            @NotNull final String stderr) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(executable, "executable");
        Objects.requireNonNull(realPath, "realPath");
        Objects.requireNonNull(mtime, "mtime");
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative: " + size);
        }
        final StringBuilder prefixText = new StringBuilder();
        for (int index = 0; index < prefix.size(); index++) {
            final String argument = Objects.requireNonNull(prefix.get(index), "prefix contains null");
            if (index > 0) {
                prefixText.append('\0');
            }
            prefixText.append(argument);
        }
        final MessageDigest digest = sha256();
        add(digest, "kind", kind.name());
        add(digest, "executable", executable.toString());
        add(digest, "real", realPath.toString());
        add(digest, "size", Long.toString(size));
        add(digest, "mtime", mtime.toInstant().toString());
        add(digest, "prefix", prefixText.toString());
        add(digest, "stdout", stdout);
        add(digest, "stderr", stderr);
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Creates the JDK-required SHA-256 implementation.
     *
     * @return a fresh digest
     * @throws IllegalStateException if the running JDK violates its required-algorithm contract
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JDK does not provide SHA-256", exception);
        }
    }

    /**
     * Adds one UTF-8 field as {@code name:length:value} followed by LF.
     *
     * @param digest destination digest
     * @param name ASCII field name
     * @param value field value
     */
    private static void add(@NotNull final MessageDigest digest,
            @NotNull final String name,
            @NotNull final String value) {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((name + ':' + bytes.length + ':').getBytes(StandardCharsets.UTF_8));
        digest.update(bytes);
        digest.update((byte) '\n');
    }
}
