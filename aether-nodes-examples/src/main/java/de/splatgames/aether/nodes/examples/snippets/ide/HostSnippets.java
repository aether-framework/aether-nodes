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

package de.splatgames.aether.nodes.examples.snippets.ide;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Supplies complete analysis-host, workspace, feature and VFS examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostSnippets {

    /**
     * Complete kind mapping for the host snippet language.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Publicly named vocabulary used by the restartable-lexer snippet.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Translation-local lexer for identifiers, plus signs, whitespace and malformed characters.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TinyKind.WHITESPACE);
        }
        if (context.eat('+')) {
            return kind(TinyKind.PLUS);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TinyKind.UNKNOWN);
    };

    /**
     * Reusable lossless language used by every host example.
     */
    @NotNull
    private static final Language TINY = Language.builder("tiny", KINDS, LEXER)
            .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
            .build();

    /**
     * Syntax-provider adapter shared by feature snippets and helper hosts.
     */
    @NotNull
    private static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the snippet container.
     */
    private HostSnippets() {
    }

    /**
     * Builds a language host, opens an overlay and returns its diagnostic locations.
     *
     * @return the literal diagnostic code and range list
     */
    @NotNull
    public static List<String> ideHostQuickStart() {
        // @formatter:off
        // @start region="ideHostQuickStart"
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///a.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a + + b", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            return analysis.diagnostics(file, Cancellation.NONE).stream()
                    .map(item -> item.diagnostic().code().id() + "@" + item.range())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Applies one exact editor replacement and reads the new revision and text.
     *
     * @return the literal revision and text pair
     */
    @NotNull
    public static List<Object> workspaceChangeEdits() {
        // @formatter:off
        // @start region="workspaceChangeEdits"
        final VfsPath path = VfsPath.of("mem:///edit.tiny");
        try (AnalysisHost host = host()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
            host.apply(WorkspaceChange.builder()
                    .setOverlay(path, "a + c", List.of(new TextReplacement(TextRange.of(4, 5), "c")))
                    .build());
            final Analysis analysis = host.snapshot();
            return List.of(analysis.revision(), analysis.text(analysis.fileId(path)).asString());
        }
        // @end
        // @formatter:on
    }

    /**
     * Reloads one disk-backed file after the file system reports a change.
     *
     * @return the updated revision and file text
     */
    @NotNull
    public static List<Object> diskChange() {
        // @formatter:off
        // @start region="diskChangeReload"
        final AtomicReference<String> disk = new AtomicReference<>("a");
        final FileLoader loader = (path, cancellation) ->
                new LoadedFile(SourceText.of(path.value(), disk.get()), List.of());
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(SYNTAX).build();
        final VfsPath path = VfsPath.of("mem:///disk.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "overlay", List.of()).build());
            disk.set("b");
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            host.apply(WorkspaceChange.builder().removeOverlay(path).build());
            final Analysis analysis = host.snapshot();
            return List.of(analysis.revision(), analysis.text(analysis.fileId(path)).asString());
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers a diagnostic provider and confirms that it emits its warning.
     *
     * @return {@code true} when diagnostics are supported and the provider emits its expected warning
     */
    public static boolean languageFeaturesDiagnostics() {
        // @formatter:off
        // @start region="languageFeaturesDiagnostics"
        final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
                Diagnostic.warning(context.unit().span(0, 1), "first token"));
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(SYNTAX)
                .diagnostics(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///diagnostics.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            return features.supports(LanguageFeatures.Feature.DIAGNOSTICS)
                    && analysis.diagnostics(file, Cancellation.NONE).stream().anyMatch(item ->
                    item.range().equals(TextRange.of(0, 1))
                            && item.diagnostic().message().toPlainString().equals("first token"));
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers a restartable lexer and returns the complete token count of one overlay.
     *
     * @return {@code 6}, including trivia and EOF
     */
    public static int languageFeaturesRelex() {
        // @formatter:off
        // @start region="languageFeaturesRelex"
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(SYNTAX)
                .restartableLexer(LEXER, VOCABULARY,
                        LexOptions.defaults()
                                .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
                                .withLookahead(true))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///tokens.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            return analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE).size();
        }
        // @end
        // @formatter:on
    }

    /**
     * Splits one VFS path into its final file name and extension.
     *
     * @return {@code ["a.tar.gz", "gz"]}
     */
    @NotNull
    public static List<String> vfsPathParts() {
        // @formatter:off
        // @start region="vfsPathParts"
        final VfsPath path = VfsPath.of("mem:///dir/a.tar.gz");
        return List.of(path.fileName(), path.extension());
        // @end
        // @formatter:on
    }

    /**
     * Maps an invalidated analysis handle to a content-modified result.
     *
     * @return {@code "content modified"}
     */
    @NotNull
    public static String analysisCancellation() {
        // @formatter:off
        // @start region="analysisCancellation"
        try (AnalysisHost host = host()) {
            final VfsPath path = VfsPath.of("mem:///old.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis old = host.snapshot();
            final FileId file = old.fileId(path);
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
            try {
                old.parse(file, Cancellation.NONE);
                return "not cancelled";
            } catch (final QueryCancelledException cancelled) {
                return switch (cancelled.reason()) {
                    case NEW_REVISION -> "content modified";
                    case REQUESTED -> "requested";
                    case CLOSED -> "closed";
                };
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Runs an own question about one file with its feature context.
     *
     * @return {@code "beta in names.tiny"}
     * @since 0.2.0
     */
    @Nullable
    public static String analysisInFile() {
        // @formatter:off
        // @start region="analysisInFile"
        try (AnalysisHost host = host()) {
            final VfsPath path = VfsPath.of("mem:///names.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "alpha + beta", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            return analysis.inFile(file, Cancellation.NONE, context -> {
                final SyntaxToken last = context.syntax().tree().root().tokenAtOffset(context.text().length()).left();
                return last == null ? null : last.text() + " in " + context.path().fileName();
            });
        }
        // @end
        // @formatter:on
    }

    /**
     * Creates a fresh host for snippets that focus on workspace or analysis behavior.
     *
     * @return a fresh caller-owned host
     */
    @NotNull
    private static AnalysisHost host() {
        return AnalysisHost.builder(LanguageFeatures.builder("tiny").syntax(SYNTAX).build()).build();
    }

    /**
     * Resolves one enum declaration to its registered syntax kind.
     *
     * @param declaration the kind declaration
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete token and tree vocabulary for host snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Plus operator token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Horizontal whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required malformed-input token.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required parser-recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Parses alternating identifiers and plus signs while retaining every token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyGrammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser the active parser cursor
         */
        private TinyGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes one complete expression with deterministic recovery.
         */
        private void file() {
            boolean expectsIdentifier = true;
            while (!this.parser.atEof()) {
                if (expectsIdentifier && this.parser.at(kind(TinyKind.IDENT))) {
                    this.parser.bump();
                    expectsIdentifier = false;
                } else if (!expectsIdentifier && this.parser.at(kind(TinyKind.PLUS))) {
                    this.parser.bump();
                    expectsIdentifier = true;
                } else {
                    this.parser.expected(expectsIdentifier ? "identifier" : "`+`");
                    this.parser.errorExpected();
                    this.parser.bump();
                }
            }
        }
    }
}
