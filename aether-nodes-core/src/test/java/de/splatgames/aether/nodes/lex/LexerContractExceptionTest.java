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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexer contract exception context and constructor validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexerContractExceptionTest {

    @Test
    @DisplayName("retains the actionable message offset and exact modes")
    void retainsContext() {
        final ModeStack modes = TestLexers.baseModes();
        final LexerContractException exception = new LexerContractException("broken lexer", 7, modes);

        assertAll(
                () -> assertThat(exception).isInstanceOf(IllegalStateException.class),
                () -> assertThat(exception).hasMessage("broken lexer"),
                () -> assertThat(exception.offset()).isEqualTo(7),
                () -> assertThat(exception.modes()).isSameAs(modes),
                () -> assertThat(exception.getStackTrace()).isNotEmpty());
    }

    @Test
    @DisplayName("serialization retains the offset but deliberately omits non-serializable modes")
    void omitsModesDuringSerialization() {
        final LexerContractException original = new LexerContractException(
                "broken lexer", 7, TestLexers.baseModes());
        final LexerContractException restored = roundTrip(original);

        assertAll(
                () -> assertThat(restored).hasMessage("broken lexer"),
                () -> assertThat(restored.offset()).isEqualTo(7),
                () -> assertThat(restored.modes()).isNull());
    }

    @Test
    @DisplayName("rejects null constructor references by parameter name")
    void rejectsNulls() {
        final ModeStack modes = TestLexers.baseModes();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LexerContractException(null, 0, modes))
                        .withMessage("message"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LexerContractException("broken", 0, null))
                        .withMessage("modes"));
    }

    /**
     * Serializes and restores one exception through Java's standard object stream.
     *
     * @param exception the exception to round-trip
     * @return the restored exception
     */
    @NotNull
    private static LexerContractException roundTrip(@NotNull final LexerContractException exception) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
            try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (LexerContractException) input.readObject();
            }
        } catch (final IOException | ClassNotFoundException failure) {
            throw new AssertionError("exception serialization failed", failure);
        }
    }

    @Test
    @DisplayName("rejects a negative failure offset")
    void rejectsNegativeOffset() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LexerContractException("broken", -1, TestLexers.baseModes()))
                .withMessage("offset must be non-negative: -1");
    }
}
