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

package de.splatgames.aether.nodes.driver.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Encodes text as strict UTF-8 without replacing malformed UTF-16 input.
 *
 * <p>The encoder is stateless and thread-safe. It exists so output transactions, build-job buffers, and serialized
 * interfaces apply exactly the same malformed-input policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StrictUtf8 {

    /**
     * Prevents construction of the stateless encoder.
     */
    private StrictUtf8() {
    }

    /**
     * Encodes text as UTF-8 and rejects unpaired surrogates.
     *
     * @param text text to encode
     * @return a newly allocated byte array
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     */
    @NotNull
    public static byte[] encode(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final ByteBuffer encoded;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(text));
        } catch (final CharacterCodingException _) {
            throw new IllegalArgumentException("text contains an unpaired surrogate");
        }
        final byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        return bytes;
    }
}
