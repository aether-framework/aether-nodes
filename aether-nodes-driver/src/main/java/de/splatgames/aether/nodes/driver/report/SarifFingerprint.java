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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;

/**
 * Computes stable SARIF partial fingerprints with WTF-8 text encoding.
 *
 * <p>WTF-8 preserves lone UTF-16 surrogates instead of replacing both with the same byte sequence. The private
 * encoder intentionally mirrors the independent cache-key encoder in
 * {@code de.splatgames.aether.nodes.driver.cache.KeyWriter}; changes to either copy must update the other. Its
 * scalar byte layout also matches {@link SarifLocations}, which replaces lone surrogates before percent encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifFingerprint {

    /**
     * Number of lower-case SHA-256 hex characters exposed by the SARIF fingerprint.
     */
    private static final int HEX_LENGTH = 32;

    /**
     * Prevents construction of the helper namespace.
     */
    private SarifFingerprint() {
    }

    /**
     * Computes the version-one fingerprint over stable rule, message, artifact and source-line inputs.
     *
     * @param code diagnostic code, or {@code null}
     * @param message structured headline
     * @param artifactUri emitted artifact URI, or {@code null}
     * @param firstLine physical display line, or {@code null}
     * @return 128-bit lower-case hexadecimal prefix of SHA-256
     */
    @NotNull
    static String compute(@Nullable final DiagnosticCode code,
            @NotNull final Message message,
            @Nullable final String artifactUri,
            @Nullable final String firstLine) {
        final String stableMessage = message instanceof final Message.Formatted formatted
                ? formatted.template().pattern() : message.toPlainString();
        final String material = (code == null ? "-" : code.id()) + '\0'
                + stableMessage + '\0'
                + (artifactUri == null ? "" : artifactUri) + '\0'
                + (firstLine == null ? "" : firstLine.strip());
        return Digest.of(wtf8(material)).toHex().substring(0, HEX_LENGTH);
    }

    /**
     * Encodes UTF-16 as WTF-8, retaining lone surrogate code units.
     *
     * @param value input text
     * @return encoded bytes
     */
    private static byte @NotNull [] wtf8(@NotNull final String value) {
        final ByteArrayOutputStream result = new ByteArrayOutputStream(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char first = value.charAt(index);
            final int codePoint;
            if (Character.isHighSurrogate(first)
                    && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1))) {
                codePoint = Character.toCodePoint(first, value.charAt(++index));
            } else {
                codePoint = first;
            }
            appendCodePoint(result, codePoint);
        }
        return result.toByteArray();
    }

    /**
     * Appends one scalar or lone-surrogate value with UTF-8 bit layout.
     *
     * @param result byte destination
     * @param codePoint scalar or surrogate code-unit value
     */
    private static void appendCodePoint(@NotNull final ByteArrayOutputStream result,
            final int codePoint) {
        if (codePoint <= 0x7F) {
            result.write(codePoint);
        } else if (codePoint <= 0x7FF) {
            result.write(0xC0 | codePoint >>> 6);
            result.write(0x80 | codePoint & 0x3F);
        } else if (codePoint <= 0xFFFF) {
            result.write(0xE0 | codePoint >>> 12);
            result.write(0x80 | codePoint >>> 6 & 0x3F);
            result.write(0x80 | codePoint & 0x3F);
        } else {
            result.write(0xF0 | codePoint >>> 18);
            result.write(0x80 | codePoint >>> 12 & 0x3F);
            result.write(0x80 | codePoint >>> 6 & 0x3F);
            result.write(0x80 | codePoint & 0x3F);
        }
    }
}
