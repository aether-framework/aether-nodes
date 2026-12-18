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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies public IDE query definitions and host-managed incremental tokenization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IdeQueriesTest {

    @Test
    @DisplayName("publishes the required backdating policies")
    void exposesBackdatingPolicies() {
        assertThat(IdeQueries.PARSE.backdates()).isFalse();
        assertThat(IdeQueries.CHECK_FILE.backdates()).isTrue();
        assertThat(IdeQueries.TOKENS.backdates()).isFalse();
    }

    @Test
    @DisplayName("incremental token edits equal full tokenization without divergence diagnostics")
    void relexesValidEdit() {
        final LanguageFeatures features = relexFeatures(HostTestLanguage.LEXER);
        final VfsPath path = VfsPath.of("mem:///tokens.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withRelexVerification(1))
                .build()) {
            final FileId file = open(host, path, "a + b");
            host.snapshot().query(IdeQueries.TOKENS, file, Cancellation.NONE);

            host.apply(WorkspaceChange.builder().setOverlay(
                    path, "a + cd", List.of(new TextReplacement(TextRange.of(4, 5), "cd"))).build());
            final Analysis edited = host.snapshot();
            final TokenBuffer tokens = edited.query(IdeQueries.TOKENS, file, Cancellation.NONE);

            assertExact(tokens, Objects.requireNonNull(features.relexer()));
            assertThat(edited.diagnostics(file, Cancellation.NONE))
                    .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED);
        }
    }

    @Test
    @DisplayName("combines sequential overlay replacements into one exact incremental edit")
    void combinesSequentialReplacements() {
        final LanguageFeatures features = relexFeatures(HostTestLanguage.LEXER);
        final VfsPath path = VfsPath.of("mem:///sequential.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withRelexVerification(1))
                .build()) {
            final FileId file = open(host, path, "ab");
            host.snapshot().query(IdeQueries.TOKENS, file, Cancellation.NONE);

            host.apply(WorkspaceChange.builder()
                    .setOverlay(path, "abc", List.of(new TextReplacement(TextRange.of(2, 2), "c")))
                    .setOverlay(path, "xabc", List.of(new TextReplacement(TextRange.of(0, 0), "x")))
                    .build());
            final Analysis edited = host.snapshot();
            final TokenBuffer tokens = edited.query(IdeQueries.TOKENS, file, Cancellation.NONE);

            assertThat(edited.text(file).asString()).isEqualTo("xabc");
            assertExact(tokens, Objects.requireNonNull(features.relexer()));
            assertThat(edited.diagnostics(file, Cancellation.NONE))
                    .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED);
        }
    }

    @Test
    @DisplayName("inconsistent metadata and removed overlays force full tokenization")
    void fallsBackForUnknownEdits() {
        final LanguageFeatures features = relexFeatures(nonTranslationLocalLexer());
        final VfsPath path = VfsPath.of("mem:///fallback.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withRelexVerification(1))
                .build()) {
            final FileId file = open(host, path, "abc");
            host.snapshot().query(IdeQueries.TOKENS, file, Cancellation.NONE);

            host.apply(WorkspaceChange.builder().setOverlay(
                    path, "x", List.of(new TextReplacement(TextRange.of(5, 9), "x"))).build());
            Analysis analysis = host.snapshot();
            assertExact(analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE),
                    Objects.requireNonNull(features.relexer()));
            assertThat(analysis.diagnostics(file, Cancellation.NONE))
                    .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED);

            host.apply(WorkspaceChange.builder().setOverlay(
                    path, "y", List.of(new TextReplacement(TextRange.of(0, 1), "z"))).build());
            analysis = host.snapshot();
            assertExact(analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE),
                    Objects.requireNonNull(features.relexer()));
            assertThat(analysis.diagnostics(file, Cancellation.NONE))
                    .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED);

            host.apply(WorkspaceChange.builder()
                    .setOverlay(path, "temporary", List.of(new TextReplacement(TextRange.of(0, 1), "temporary")))
                    .removeOverlay(path)
                    .build());
            assertThat(host.snapshot().text(file)).isNull();
            host.apply(WorkspaceChange.builder().setOverlay(
                    path, "again", List.of(new TextReplacement(TextRange.of(0, 1), "again"))).build());
            analysis = host.snapshot();
            assertExact(analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE),
                    Objects.requireNonNull(features.relexer()));
            assertThat(analysis.diagnostics(file, Cancellation.NONE))
                    .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED);
        }
    }

    @Test
    @DisplayName("verification reports divergent incremental tokens and substitutes a full result")
    void reportsRelexDivergence() {
        final LanguageFeatures features = relexFeatures(nonTranslationLocalLexer());
        final VfsPath path = VfsPath.of("mem:///diverged.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withRelexVerification(1))
                .build()) {
            final FileId file = open(host, path, "a + b");
            host.snapshot().query(IdeQueries.TOKENS, file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().setOverlay(
                    path, "a + cd", List.of(new TextReplacement(TextRange.of(4, 5), "cd"))).build());
            final Analysis edited = host.snapshot();

            assertThat(edited.diagnostics(file, Cancellation.NONE))
                    .filteredOn(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED)
                    .singleElement()
                    .satisfies(item -> assertThat(item.diagnostic().message().toPlainString())
                            .startsWith("incremental relexing of mem:///diverged.tiny diverged from a full relex: "));
            final TokenBuffer tokens = edited.query(IdeQueries.TOKENS, file, Cancellation.NONE);
            assertExact(tokens, Objects.requireNonNull(features.relexer()));
        }
    }

    @Test
    @DisplayName("token queries fail without a registered restartable lexer")
    void rejectsTokensWithoutRelexer() {
        final VfsPath path = VfsPath.of("mem:///no-lexer.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            final FileId file = open(host, path, "a");

            assertThatThrownBy(() -> host.snapshot().query(IdeQueries.TOKENS, file, Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.getCause())
                                    .isInstanceOf(IllegalStateException.class)
                                    .hasMessage("no restartable lexer is registered"));
        }
    }

    @Test
    @DisplayName("IDE queries reject incremental engines that have no analysis host environment")
    void rejectsForeignEngines() {
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(IdeQueries.PARSE, new FileId(0)))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.getCause())
                                    .isInstanceOf(IllegalStateException.class)
                                    .hasMessage("IDE queries run only inside an analysis host"));
        }
    }

    /**
     * Creates test features with one restartable lexer.
     *
     * @param lexer the token-query lexer
     * @return fresh test features
     */
    @NotNull
    private static LanguageFeatures relexFeatures(@NotNull final Lexer lexer) {
        return LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .restartableLexer(lexer, HostTestLanguage.KINDS.vocabulary(), HostTestLanguage.relexOptions())
                .build();
    }

    /**
     * Creates a lexer whose word kind depends on the configured range start.
     *
     * @return a lexer that deliberately violates translation locality
     */
    @NotNull
    private static Lexer nonTranslationLocalLexer() {
        return context -> {
            final SyntaxKind kind = HostTestLanguage.LEXER.next(context);
            if (context.rangeStart() > 0 && kind.equals(
                    HostTestLanguage.KINDS.kind(HostTestLanguage.TestKind.WORD))) {
                return HostTestLanguage.KINDS.kind(HostTestLanguage.TestKind.PLUS);
            }
            return kind;
        };
    }

    /**
     * Opens one overlay and returns its host-local id.
     *
     * @param host the host to update
     * @param path the overlay path
     * @param text the complete text
     * @return the assigned file id
     */
    @NotNull
    private static FileId open(@NotNull final AnalysisHost host, @NotNull final VfsPath path,
                               @NotNull final String text) {
        host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
        return Objects.requireNonNull(host.snapshot().fileId(path));
    }

    /**
     * Compares one host token result with a fresh full tokenization of the same unit.
     *
     * @param tokens the host query result
     * @param relexer the registered relexer
     */
    private static void assertExact(@NotNull final TokenBuffer tokens,
                                    @NotNull final IncrementalRelexer relexer) {
        final TokenBuffer full = relexer.tokenize(tokens.unit());
        assertThat(RelexVerifier.firstDifference(tokens, full)).isNull();
    }
}
