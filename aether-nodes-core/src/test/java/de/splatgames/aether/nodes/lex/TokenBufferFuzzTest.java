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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes token-buffer construction and indexed views against lossless invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferFuzzTest {

    /**
     * Token declarations selected by arbitrary data, including deliberate invalid categories.
     */
    @NotNull
    private static final LexKind[] KINDS = LexKind.values();

    /**
     * Lexer-settable flag combinations selected by arbitrary data.
     */
    @NotNull
    private static final int[] FLAGS = {
            0,
            TokenFlags.UNTERMINATED,
            TokenFlags.MALFORMED,
            TokenFlags.USER_1,
            TokenFlags.USER_2,
            TokenFlags.UNTERMINATED | TokenFlags.USER_2
    };

    @FuzzTest
    @DisplayName("arbitrary layouts either name an invariant or build a lossless queryable token input")
    void buildAndQueryNeverBreakInvariants(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeString(128);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("fuzz.lex", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary());
        final int count = data.consumeInt(0, 32);
        for (int index = 0; index < count; index++) {
            final LexKind declaration = KINDS[data.consumeInt(0, KINDS.length - 1)];
            final int start = data.consumeInt(0, text.length());
            final int flags = FLAGS[data.consumeInt(0, FLAGS.length - 1)];
            builder.add(kind(declaration), start, flags);
        }

        final TokenBuffer buffer;
        try {
            buffer = builder.build(text.length());
        } catch (final IllegalStateException failure) {
            assertThat(failure).hasMessageContaining("token buffer invariant T");
            return;
        }

        final StringBuilder reconstructed = new StringBuilder();
        for (int index = 0; index < buffer.size(); index++) {
            reconstructed.append(buffer.text(index));
            assertThat(buffer.kind(index).isToken()).isTrue();
            assertThat(buffer.kind(index).registry()).isSameAs(buffer.vocabulary().registry());
            assertThat(buffer.start(index)).isLessThanOrEqualTo(buffer.end(index));
            assertThat(buffer.flags(index) & ~TokenFlags.ALL).isZero();
        }
        assertAll(
                () -> assertThat(buffer.kind(buffer.size() - 1)).isSameAs(buffer.vocabulary().eof()),
                () -> assertThat(reconstructed.toString()).isEqualTo(text),
                () -> assertThat(buffer.isContiguous()).isTrue());
        for (int offset = 0; offset <= text.length(); offset++) {
            int expected = 0;
            for (int index = 0; index < buffer.size(); index++) {
                if (buffer.start(index) <= offset) {
                    expected = index;
                }
            }
            assertThat(buffer.indexAt(offset)).isEqualTo(expected);
        }

        final int first = data.consumeInt(0, buffer.size());
        final int second = data.consumeInt(0, buffer.size());
        final int from = Math.min(first, second);
        final int to = Math.max(first, second);
        final TokenInput slice = buffer.slice(from, to);
        final List<Integer> units = new ArrayList<>();
        for (int index = 0; index < slice.size(); index++) {
            units.add(slice.unitId(index));
            assertThat(slice.start(index)).isLessThanOrEqualTo(slice.end(index));
        }
        assertAll(
                () -> assertThat(slice.size()).isGreaterThanOrEqualTo(1),
                () -> assertThat(slice.kind(slice.size() - 1)).isSameAs(slice.vocabulary().eof()),
                () -> assertThat(slice.isContiguous()).isTrue(),
                () -> assertThat(units).containsOnly(unit.index()),
                () -> assertThat(buffer.dump().length()).isLessThanOrEqualTo(buffer.size() * 4_096));
    }

    /**
     * Resolves a test declaration to its interned kind.
     *
     * @param declaration the declaration
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }
}
