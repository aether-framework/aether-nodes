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

package de.splatgames.aether.nodes.ide.relex;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes incremental relexing over raw-byte state, limit, edit and text choices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalRelexerFuzzTest {

    /**
     * Fragment alphabet selected by the low nibble of each payload byte.
     */
    @NotNull
    private static final List<String> FRAGMENTS = List.of(
            "a", "bc", " ", "\n", "\n  ", "\"", "${", "}", "{", "/*", "*/", "+", "12", "\r\n", "😀", "x");

    /**
     * Maximum payload fragments decoded from one fuzz input.
     */
    private static final int MAX_FRAGMENTS = 256;

    @FuzzTest
    @DisplayName("incremental relexing equals full tokenization for every decoded edit")
    void relexEqualsFull(@NotNull final byte[] data) {
        final Inputs inputs = decode(data);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                inputs.lexer(), RelexTestLanguage.KINDS.vocabulary(), inputs.options());
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(inputs.oldText()));
        final String after = inputs.edit().applyTo(inputs.oldText());
        final SourceUnit changed = RelexTestLanguage.unit(after);
        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(inputs.edit()));
        final TokenBuffer full = relexer.tokenize(changed);

        assertAll(
                () -> assertThat(RelexVerifier.firstDifference(result.tokens(), full)).isNull(),
                () -> assertThat(result.tokens().size())
                        .isEqualTo(previous.size() - result.removed() + result.inserted()));
    }

    @Test
    @DisplayName("committed seeds reach their named lexer and edit shapes")
    void committedSeedsReachTheirShapes() throws IOException {
        final Inputs unclosed = decode(seed("unclosed-quote"));
        final Inputs interpolation = decode(seed("interpolation-edit"));
        final Inputs virtual = decode(seed("virtual-stepback"));
        final Inputs sync = decode(seed("sync-stepback"));
        final Inputs crlf = decode(seed("crlf-split"));
        final Inputs depth = decode(seed("depth-limit"));

        assertAll(
                () -> assertThat(unclosed.oldText()).isEqualTo("a"),
                () -> assertThat(unclosed.edit()).isEqualTo(
                        new TextReplacement(TextRange.empty(0), "\"")),
                () -> assertThat(interpolation.oldText()).contains("${"),
                () -> assertThat(interpolation.edit().newText()).isEqualTo("{"),
                () -> assertThat(virtual.oldText()).isEqualTo("\n   "),
                () -> assertThat(virtual.edit()).isEqualTo(
                        new TextReplacement(TextRange.of(2, 3), "\n")),
                () -> assertThat(sync.oldText()).contains("${"),
                () -> assertThat(sync.edit().newText()).isEqualTo("*/"),
                () -> assertThat(crlf.oldText()).contains("\r\n"),
                () -> assertThat(crlf.edit().range()).isEqualTo(TextRange.empty(2)),
                () -> assertThat(depth.profile()).isEqualTo(2),
                () -> assertThat(depth.oldText()).contains("${\""));
    }

    /**
     * Decodes a bounded fragment payload, one edit and one lexer-limit profile.
     *
     * <p>Byte zero selects restart policy and one of four option profiles. Bytes one and two select edit endpoints as
     * fractions of the old text. Byte three selects how many trailing payload fragments form the replacement; preceding
     * payload fragments form the old text. Missing header bytes are zero.
     *
     * @param data raw fuzz bytes
     * @return bounded deterministic lexer inputs
     */
    @NotNull
    private static Inputs decode(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        final int selector = unsigned(data, 0);
        final int profile = (selector >>> 1) & 3;
        final Lexer lexer = (selector & 1) == 0
                ? RelexTestLanguage.BASE_RESTART : RelexTestLanguage.ALL_RESTART;
        final ModeTable table = profile == 3
                ? ModeTable.create(LexOptions.defaults().initialModes(), 2)
                : RelexTestLanguage.table();
        final LexOptions base = RelexTestLanguage.options(table);
        final LexOptions options = switch (profile) {
            case 1 -> base.withMaxTokens(20);
            case 2 -> base.withMaxModeDepth(3);
            default -> base;
        };

        final int payloadLength = Math.min(Math.max(0, data.length - 4), MAX_FRAGMENTS);
        final int replacementFragments = payloadLength == 0
                ? 0 : unsigned(data, 3) % (payloadLength + 1);
        final int oldFragments = payloadLength - replacementFragments;
        final StringBuilder oldText = new StringBuilder();
        final StringBuilder replacementText = new StringBuilder();
        for (int index = 0; index < payloadLength; index++) {
            final String fragment = FRAGMENTS.get(data[index + 4] & 15);
            if (index < oldFragments) {
                oldText.append(fragment);
            } else {
                replacementText.append(fragment);
            }
        }

        final int start = scaledEndpoint(unsigned(data, 1), oldText.length() + 1);
        final int end = start + scaledEndpoint(unsigned(data, 2), oldText.length() - start + 1);
        final TextReplacement edit = new TextReplacement(
                TextRange.of(start, end), replacementText.toString());
        return new Inputs(oldText.toString(), edit, lexer, options, profile);
    }

    /**
     * Reads one unsigned header byte, returning zero when the input is shorter.
     *
     * @param data raw fuzz bytes
     * @param index header index
     * @return an unsigned byte value
     */
    private static int unsigned(@NotNull final byte[] data, final int index) {
        return index < data.length ? Byte.toUnsignedInt(data[index]) : 0;
    }

    /**
     * Scales an unsigned byte into {@code [0, bound)} without overflow.
     *
     * @param value unsigned byte value
     * @param bound positive exclusive bound
     * @return the selected endpoint component
     */
    private static int scaledEndpoint(final int value, final int bound) {
        return (value * bound) >>> 8;
    }

    /**
     * Loads one committed seed without initializing Jazzer's driver implementation.
     *
     * @param name seed resource name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "IncrementalRelexerFuzzTestInputs/relexEqualsFull/" + name;
        try (final InputStream input = Objects.requireNonNull(
                IncrementalRelexerFuzzTest.class.getResourceAsStream(path), path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Stores one complete fuzz-decoder result.
     *
     * @param oldText text before the edit
     * @param edit decoded replacement
     * @param lexer selected restart-policy variant
     * @param options selected bounded options
     * @param profile numeric option profile
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Inputs(@NotNull String oldText, @NotNull TextReplacement edit, @NotNull Lexer lexer,
                          @NotNull LexOptions options, int profile) {

        /**
         * Validates reference components produced by the decoder.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Inputs {
            Objects.requireNonNull(oldText, "oldText");
            Objects.requireNonNull(edit, "edit");
            Objects.requireNonNull(lexer, "lexer");
            Objects.requireNonNull(options, "options");
        }
    }
}
