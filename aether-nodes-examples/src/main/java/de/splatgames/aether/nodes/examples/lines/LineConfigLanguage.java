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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Defines a lossless line-oriented configuration language with modal lexing and resilient parsing.
 *
 * <p>A file contains section headers such as {@code [server]} and entries such as {@code port = 8080}. A number sign at
 * line start introduces a comment. Values are free text and may contain {@code ${ expression }} interpolations;
 * expressions support numbers, keys, parentheses, unary minus and the {@code +}, {@code -}, {@code *} and glued
 * {@code >>} operators. Keys are ASCII and compared case-sensitively.
 *
 * <p>The lexer records immutable mode states suitable for editor restarts. The parser records lossless CST events under
 * a facade-owned root, recovers at section boundaries, reports language-owned codes, and can replay the same event
 * shape into the record model represented by {@code LineAst}. Malformed input returns a tree and diagnostics rather
 * than throwing. {@link #prompt(String)} demonstrates how {@code InputStatus} distinguishes an incomplete REPL buffer
 * from invalid input.
 *
 * <h2>Thread safety</h2>
 * The language is immutable and each parse owns independent state.
 * {@link #tokenizeForEditor(SourceUnit, ModeTable)} may share its caller-supplied thread-safe mode table across
 * tokenizations.
 *
 * <h2>Performance</h2>
 * Tokenization and parsing are linear in source length. Record replay is linear in the event count and materializes the
 * source string once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LineConfigLanguage {

    // @formatter:off
    // @start region="linesLanguage"
    /**
     * Reusable language facade configured for modal lexing, tree parsing and language diagnostics.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder("lines", LineKind.KINDS, LineLexer.LEXER)
            .lexOptions(LineLexer.OPTIONS)
            .tree(LineKind.FILE, LineGrammar::new, LineGrammar::file)
            .codes(LineCodes.class)
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the program container.
     */
    private LineConfigLanguage() {
    }

    /**
     * Parses named in-memory source into a lossless syntax tree.
     *
     * <p>The source name is retained verbatim in diagnostic locations. Malformed text returns a recovered tree and
     * ordered diagnostics. A leading U+FEFF is ordinary input on this string path and reports {@code AN0100}.
     *
     * @param name the source display name, including an empty name
     * @param text the complete source contents
     * @return a finished result with a private source lineage
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LanguageResult<SyntaxTree> parse(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        return LANGUAGE.parse(name, text);
    }

    // @formatter:off
    // @start region="linesPrompt"
    /**
     * Classifies a prospective REPL buffer into a short prompt decision.
     *
     * @param buffer the complete accumulated REPL buffer
     * @return {@code ok}, {@code ...}, {@code error}, or an empty string for empty input
     * @throws NullPointerException if {@code buffer} is {@code null}
     */
    @NotNull
    public static String prompt(@NotNull final String buffer) {
        Objects.requireNonNull(buffer, "buffer");
        return switch (parse("<repl>", buffer).status()) {
            case COMPLETE -> "ok";
            case INCOMPLETE -> "...";
            case INVALID -> "error";
            case EMPTY -> "";
        };
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="linesRestartData"
    /**
     * Tokenizes a caller-owned source while retaining mode state and lookahead for editor restarts.
     *
     * <p>{@code states} must be created with {@code ModeTable.create(LineLexer.BASE)}. State ids have meaning only
     * within their originating table; a table with a foreign base is not validated by the tokenizer.
     *
     * @param unit the complete source unit to tokenize
     * @param states the append-only state table shared by related tokenizations
     * @return a lossless token buffer with mode ids and lookahead extents
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TokenBuffer tokenizeForEditor(@NotNull final SourceUnit unit, @NotNull final ModeTable states) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(states, "states");
        return Tokenizer.tokenize(
                unit,
                LineKind.KINDS.vocabulary(),
                LineLexer.LEXER,
                LineLexer.OPTIONS.withStates(states).withLookahead(true));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="linesRecordAst"
    /**
     * Parses source and replays its events into the example's compact record AST.
     *
     * <p>The record result is returned even when diagnostics describe malformed input. Unmodeled syntax and recovery
     * nodes appear as {@code LineAst.Other} records.
     *
     * @param text the complete source contents
     * @return a non-null recovered document record
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static LineAst parseAst(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("<ast>", text));
        final Diagnostics diagnostics = LANGUAGE.newDiagnostics();
        final LineAst ast = LANGUAGE.parse(
                unit, diagnostics, Cancellation.NONE,
                tokens -> SyntaxSink.building(tokens, new LineAst.Factory(tokens)));
        diagnostics.finish();
        return ast;
    }
    // @end
    // @formatter:on

    /**
     * Parses a supplied file or a built-in sample and prints its syntax tree and diagnostics.
     *
     * <p>File loading applies the facade's strict decoder, including byte-order-mark handling. An error exits with
     * status one after available output has been printed.
     *
     * @param args an optional path as the first argument
     * @throws IOException if the selected path cannot be read or decoded
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        final LanguageResult<SyntaxTree> result = args.length == 0
                ? parse("<sample>", "[server]\nport = ${base >> 1 + 2}\n")
                : LANGUAGE.parseFile(Path.of(args[0]));
        final SyntaxTree tree = result.value();
        if (tree != null) {
            IO.println(SyntaxDump.indented(tree.root()));
        }
        result.printDiagnostics();
        if (result.hasErrors()) {
            System.exit(1);
        }
    }
}
