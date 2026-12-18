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

package de.splatgames.aether.nodes.examples.mote.part2;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Exposes the expression-only Mote lexer and parser at the end of tutorial part two.
 *
 * <p>Mote expressions contain literals, names, prefix operators, binary operators and parentheses. Parsing is lossless:
 * {@link SyntaxTree#text()} reproduces every comment and whitespace character. Malformed input returns a recovered tree
 * with diagnostics rather than throwing. Parser nesting is limited to 128 scopes; deeper input reports
 * {@code AN0202} and returns a recovered tree.
 *
 * <h2>Thread safety</h2>
 * The lexer, vocabulary and language configuration are immutable and shared safely. Each parse owns its token buffer,
 * parser and diagnostics, so calls may run concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Mote {

    // @formatter:off
    // @start region="motePart2Language"
    /**
     * Reusable immutable lexer configuration.
     */
    @NotNull
    static final Lexer LEXER = RuleLexer.builder(MoteKind.KINDS)
            .whitespace(CharClass.PATTERN_WHITE_SPACE, MoteKind.WHITESPACE)
            .lineComment("//", MoteKind.COMMENT)
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, MoteKind.IDENT)
            .number(NumberShape.decimalInteger(), MoteKind.INT)
            .quoted('"', '\\', false, MoteKind.STRING)
            .punctuation()
            .build();

    /**
     * Reusable immutable facade for part-two Mote syntax trees.
     */
    @NotNull
    public static final Language LANGUAGE = Language.builder("mote-part2", MoteKind.KINDS, LEXER)
            .tree(MoteKind.FILE, MoteParser::new, MoteParser::file)
            .parseOptions(ParseOptions.defaults().withMaxNesting(128))
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the language container.
     */
    private Mote() {
    }

    /**
     * Parses a complete named Mote source while retaining malformed text and diagnostics.
     *
     * @param name the source name shown in diagnostics
     * @param text the complete source text
     * @return the recovered lossless tree and its diagnostics
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LanguageResult<SyntaxTree> parse(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        return LANGUAGE.parse(name, text);
    }

    // @formatter:off
    // @start region="motePart2Main"
    /**
     * Parses a UTF-8 file or a built-in expression sample.
     *
     * <p>Diagnostics are printed to standard error and malformed input exits with status one. A successful parse is
     * printed as an S-expression to standard output.
     *
     * @param args an optional source-file path
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws IOException if the requested file cannot be read
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        final String name = args.length == 0 ? "part2.mote" : args[0];
        final String text = args.length == 0
                ? "1 + 2 * (3 - 4) < 5 && !done"
                : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = parse(name, text);
        if (result.hasErrors()) {
            System.err.print(result.render());
            System.exit(1);
            return;
        }
        final SyntaxTree tree = result.valueOrThrow();
        System.out.println(SyntaxDump.sexpr(tree.root()));
    }
    // @end
    // @formatter:on
}
