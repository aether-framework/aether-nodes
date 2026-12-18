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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes lexical progress, lossless coverage, range consistency, and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureLexerFuzzTest {

    @FuzzTest
    void fuzzLexer(@NotNull final FuzzedDataProvider data) {
        final String text = arbitraryUtf16(data.consumeRemainingAsBytes());
        final TokenBuffer first = SignatureLexer.tokenize(SourceText.of("<fuzz>", text));
        final TokenBuffer second = SignatureLexer.tokenize(SourceText.of("<fuzz>", text));

        assertThat(first.size()).isLessThanOrEqualTo(text.length() + 1);
        int expectedStart = 0;
        for (int index = 0; index < first.size(); index++) {
            assertThat(first.start(index)).isEqualTo(expectedStart);
            assertThat(first.end(index)).isGreaterThanOrEqualTo(first.start(index));
            if (index + 1 < first.size()) {
                assertThat(first.end(index)).isGreaterThan(first.start(index));
            }
            expectedStart = first.end(index);
        }
        assertThat(expectedStart).isEqualTo(text.length());
        assertThat(first.dump()).isEqualTo(second.dump());
    }

    /**
     * Maps arbitrary bytes directly to UTF-16 code units, retaining lone surrogates and odd trailing bytes.
     *
     * @param bytes fuzzer-provided bytes
     * @return a string containing every generated code unit
     */
    @NotNull
    private static String arbitraryUtf16(@NotNull final byte @NotNull [] bytes) {
        final char[] chars = new char[(bytes.length + 1) / 2];
        for (int index = 0; index < chars.length; index++) {
            final int low = bytes[index * 2] & 0xFF;
            final int high = index * 2 + 1 < bytes.length ? bytes[index * 2 + 1] & 0xFF : 0;
            chars[index] = (char) (low | high << 8);
        }
        return new String(chars);
    }
}
