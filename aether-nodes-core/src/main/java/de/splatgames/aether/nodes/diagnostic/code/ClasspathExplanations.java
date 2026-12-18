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

package de.splatgames.aether.nodes.diagnostic.code;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads bounded strict UTF-8 explanations relative to the diagnostic code's runtime class.
 *
 * <p>The singleton stores no decoder because {@link java.nio.charset.CharsetDecoder} is stateful and not thread-safe.
 * Every lookup creates independent decoding state, which makes the shared source safe for concurrent callers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ClasspathExplanations implements ExplanationSource {

    /**
     * Largest explanation resource accepted by the class-path source, in bytes.
     */
    static final int MAXIMUM_BYTES = 65_536;

    /**
     * Shared source returned by the public factory.
     */
    @NotNull
    static final ClasspathExplanations INSTANCE = new ClasspathExplanations();

    /**
     * Restricts construction to the eager stateless singleton.
     */
    private ClasspathExplanations() {
    }

    /**
     * Reads one resource through the code's runtime class and decodes its bytes strictly.
     *
     * @param code the code whose explanation is requested
     * @return the decoded resource text, or {@code null} when the resource is absent
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalArgumentException if the code's own space rejects its id
     * @throws IllegalStateException if the resource cannot be read, is oversized or is not valid UTF-8
     */
    @Nullable
    @Blocking
    @Override
    public String find(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        final String resourcePath = ExplanationSource.resourcePath(code);
        try (final InputStream stream = code.getClass().getResourceAsStream("/" + resourcePath)) {
            if (stream == null) {
                return null;
            }
            final byte[] bytes = stream.readNBytes(MAXIMUM_BYTES + 1);
            return decode(bytes, resourcePath);
        } catch (final IOException exception) {
            throw new IllegalStateException("cannot read explanation resource " + resourcePath, exception);
        }
    }

    /**
     * Decodes a complete bounded byte array without replacing malformed input or normalizing decoded text.
     *
     * @param bytes the complete resource bytes
     * @param resourcePath the path used in failure messages
     * @return the decoded text, including any byte-order mark and original line endings
     * @throws NullPointerException if {@code bytes} or {@code resourcePath} is {@code null}
     * @throws IllegalStateException if the resource exceeds {@link #MAXIMUM_BYTES} or is not valid UTF-8
     */
    @NotNull
    static String decode(@NotNull final byte[] bytes, @NotNull final String resourcePath) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(resourcePath, "resourcePath");
        if (bytes.length > MAXIMUM_BYTES) {
            throw new IllegalStateException(
                    "explanation resource " + resourcePath + " exceeds " + MAXIMUM_BYTES + " bytes");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new IllegalStateException(
                    "explanation resource " + resourcePath + " is not valid UTF-8", exception);
        }
    }

    /**
     * Returns a stable public factory expression.
     *
     * @return {@code ExplanationSource.classpath()}
     */
    @NotNull
    @Override
    public String toString() {
        return "ExplanationSource.classpath()";
    }
}
