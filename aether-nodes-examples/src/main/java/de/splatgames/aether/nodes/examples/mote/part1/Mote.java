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

package de.splatgames.aether.nodes.examples.mote.part1;

import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Tokenizes the arithmetic subset of Mote at the end of tutorial part one.
 *
 * <p>The token buffer preserves whitespace, line comments and malformed characters. Its dump displays exact UTF-16
 * ranges, spellings, token flags and lexer diagnostics.
 *
 * <h2>Thread safety</h2>
 * The vocabulary and lexer are immutable and shared safely. Each tokenization owns its source unit and token buffer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Mote {

    // @formatter:off
    // @start region="motePart1Lexer"
    /**
     * Reusable immutable lexer for the part-one vocabulary.
     */
    @NotNull
    static final Lexer LEXER = RuleLexer.builder(MoteKind.KINDS)
            .whitespace(CharClass.PATTERN_WHITE_SPACE, MoteKind.WHITESPACE)
            .lineComment("//", MoteKind.COMMENT)
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, MoteKind.IDENT)
            .number(NumberShape.decimalInteger(), MoteKind.INT)
            .punctuation()
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the lexer container.
     */
    private Mote() {
    }

    // @formatter:off
    // @start region="motePart1Main"
    /**
     * Tokenizes one complete string and retains lexer diagnostics in the buffer.
     *
     * @param text the complete Mote source text
     * @return the lossless token buffer
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static TokenBuffer tokenize(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("part1.mote", text));
        return Tokenizer.tokenize(unit, MoteKind.KINDS.vocabulary(), LEXER);
    }

    /**
     * Dumps command-line fragments joined by spaces, or a built-in token sample.
     *
     * @param args optional source fragments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final String text = args.length == 0 ? "total + 2 * (3 - 4) // sum" : String.join(" ", args);
        System.out.print(tokenize(text).dump());
    }
    // @end
    // @formatter:on
}
