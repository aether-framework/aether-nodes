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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Exposes the complete Mote lexer and parser through the language facade.
 *
 * <p>Mote is a small expression language with bindings, blocks, control flow, functions and calls. Parsing is lossless:
 * {@link SyntaxTree#text()} reproduces every comment and whitespace character. Malformed input returns a recovered tree
 * with diagnostics rather than throwing.
 *
 * <h2>Nesting</h2>
 * Mote limits parser nesting to 128 scopes so its recursive-descent grammar retains native-stack headroom. Parentheses
 * and blocks consume one scope per source level, calls and nested conditional expressions consume two, and nested
 * function declarations and {@code else if} arms consume one. Input that exceeds the corresponding boundary produces
 * {@code AN0202} and a recovered tree.
 *
 * <h2>Thread safety</h2>
 * The lexer, vocabulary and language configuration are immutable and shared safely. Each parse owns its token buffer,
 * parser and diagnostics, so calls may run concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MoteRunner
 */
public final class Mote {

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

    // @formatter:off
    // @start region="moteLanguage"
    /**
     * Reusable immutable facade for complete Mote syntax trees.
     */
    @NotNull
    public static final Language LANGUAGE = Language.builder("mote", MoteKind.KINDS, LEXER)
            .tree(MoteKind.FILE, MoteParser::new, MoteParser::file)
            .parseOptions(ParseOptions.defaults().withMaxNesting(128))
            .codes(MoteCodes.class)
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
    // @start region="moteExplain"
    /**
     * Finds the packaged explanation for one registered diagnostic identifier.
     *
     * @param id the case-insensitive diagnostic identifier
     * @return the Markdown explanation, or {@code null} for an unknown or unexplained code
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public static String explain(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final DiagnosticCode code = LANGUAGE.codes().find(id);
        return code == null ? null : code.space().explanation(code);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="moteMain"
    /**
     * Parses a UTF-8 file, explains one code, or parses a built-in broken program.
     *
     * <p>Diagnostics are printed to standard error and malformed input exits with status one. A successful parse is
     * printed as an S-expression to standard output.
     *
     * @param args an optional file, or {@code --explain ID}
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws IOException if the requested file cannot be read
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        if (args.length == 2 && "--explain".equals(args[0])) {
            final String explanation = explain(args[1]);
            if (explanation == null) {
                System.err.println("no explanation for " + args[1]);
                System.exit(1);
                return;
            }
            System.out.print(explanation);
            return;
        }
        final String name = args.length == 0 ? "<input>" : args[0];
        final String text = args.length == 0
                ? "1 + * 3"
                : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = parse(name, text);
        if (result.hasErrors()) {
            System.err.print(result.render());
            System.exit(1);
            return;
        }
        System.out.println(SyntaxDump.sexpr(result.valueOrThrow().root()));
    }
    // @end
    // @formatter:on
}
