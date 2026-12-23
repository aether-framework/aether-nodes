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

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static de.splatgames.aether.nodes.ide.CodeActionFixture.MAIN;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.MARK_ALL;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.OTHER;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.applied;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.ask;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.file;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.fix;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.open;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.problem;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the actions of a language, the computation of lazy edits, failures and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisCodeActionTest {

    @Test
    @DisplayName("the provider gets the diagnostics at the range and its actions follow the fixes in its order")
    void runsProvider() {
        final AtomicReference<List<FileDiagnostic>> seen = new AtomicReference<>();
        final AtomicReference<CodeActionRequest> asked = new AtomicReference<>();
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> {
            seen.set(diagnostics);
            asked.set(request);
            return List.of(
                    CodeAction.of("Upper", CodeActionKind.REFACTOR_REWRITE, replace(context.file(), 0, 1, "A")),
                    CodeAction.lazy("Later", CodeActionKind.of("quickfix.later"), "key"),
                    CodeAction.of("All", CodeActionKind.SOURCE, replace(context.file(), 0, 0, "// ")));
        })) {
            assertThat(ask(host, 1, 1)).extracting(CodeAction::title)
                    .containsExactly("Change to `x`", "Upper", "Later", "All");
            assertThat(seen.get()).hasSize(1);
            assertThat(asked.get().range()).isEqualTo(TextRange.of(1, 1));

            assertThat(ask(host, 3, 3)).extracting(CodeAction::title).containsExactly("Upper", "Later", "All");
            assertThat(seen.get()).as("the problem is elsewhere").isEmpty();

            assertThat(ask(host, 1, 1, CodeActionKind.QUICK_FIX)).extracting(CodeAction::title)
                    .containsExactly("Change to `x`", "Later");
            assertThat(ask(host, 1, 1, CodeActionKind.SOURCE)).extracting(CodeAction::title).containsExactly("All");
            assertThat(ask(host, 1, 1, CodeActionKind.REFACTOR_EXTRACT)).isEmpty();
        }
    }

    @Test
    @DisplayName("the provider gets a problem of an included file once, however many files include it")
    void reportsSharedIncludeOnce() {
        final AtomicReference<List<FileDiagnostic>> seen = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (!context.path().equals(OTHER)) {
                        final SourceUnit root = context.unit();
                        final SourceUnit included = root.map().addIncluded(
                                root.span(0, 1), SourceText.of(OTHER.value(), "abc"), OTHER.resource());
                        diagnostics.emit(problem(included.span(0, 1), "shared"));
                        diagnostics.emit(problem(included.span(0, 1), "of " + context.path().value()));
                        diagnostics.emit(problem(included.span(1, 2), "shared"));
                    }
                })
                .codeActions((context, request, diagnostics) -> {
                    seen.set(diagnostics);
                    return List.of();
                }, Set.of())
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final List<VfsPath> including = List.of(MAIN, VfsPath.of("mem:///x.tiny"), VfsPath.of("mem:///y.tiny"));
            including.forEach(path -> set(host, path, "i"));
            set(host, OTHER, "abc");
            final Analysis analysis = host.snapshot();

            analysis.codeActions(CodeActionRequest.of(file(analysis, OTHER), TextRange.of(0, 3))
                    .withCheckedFiles(including.stream().map(path -> file(analysis, path)).toList()),
                    Cancellation.NONE);

            assertThat(seen.get()).extracting(problem -> problem.range().start() + " "
                            + problem.diagnostic().message().toPlainString())
                    .containsExactly("0 shared", "0 of mem:///main.tiny", "0 of mem:///x.tiny",
                            "0 of mem:///y.tiny", "1 shared");
        }
    }

    @Test
    @DisplayName("of equal problems in a shared include the provider gets that of the first path for each set of fixes")
    void keepsDifferentFixesOfSharedInclude() {
        final List<VfsPath> including = List.of(
                MAIN, VfsPath.of("mem:///x.tiny"), VfsPath.of("mem:///y.tiny"), VfsPath.of("mem:///z.tiny"));
        final AtomicReference<List<FileDiagnostic>> seen = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    final int index = including.indexOf(context.path());
                    if (index >= 0) {
                        final SourceUnit root = context.unit();
                        final SourceUnit included = root.map().addIncluded(
                                root.span(0, 1), SourceText.of(OTHER.value(), "abc"), OTHER.resource());
                        final Suggestion fix = fix("fix", TextEdit.replace(
                                included.span(0, 1), index == 1 ? "port" : "host"));
                        diagnostics.emit(problem(included.span(0, 1), "shared", index == 3
                                ? fix.withApplicability(Applicability.MAYBE_INCORRECT) : fix));
                    }
                })
                .codeActions((context, request, diagnostics) -> {
                    seen.set(diagnostics);
                    return List.of();
                }, Set.of())
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            including.forEach(path -> set(host, path, "i"));
            set(host, OTHER, "abc");
            final Analysis analysis = host.snapshot();

            analysis.codeActions(CodeActionRequest.of(file(analysis, OTHER), TextRange.of(0, 0))
                    .withCheckedFiles(including.reversed().stream().map(path -> file(analysis, path)).toList()),
                    Cancellation.NONE);

            assertThat(seen.get()).extracting(problem ->
                            analysis.path(problem.includedFrom().getFirst().file()).value() + " "
                                    + problem.diagnostic().suggestions().getFirst().edits().getFirst().replacement())
                    .containsExactly("mem:///main.tiny host", "mem:///x.tiny port", "mem:///z.tiny host");
        }
    }

    @Test
    @DisplayName("fix-all stands behind the actions of the provider")
    void ordersFixAllLast() {
        try (AnalysisHost host = open("abc", context -> List.of(problem(context.unit().span(0, 1), "p",
                fix("fix", TextEdit.delete(context.unit().span(0, 1))))), builder -> builder.quickFixes(MARK_ALL)
                .codeActions((context, request, diagnostics) -> List.of(CodeAction.of(
                        "Sort", CodeActionKind.SOURCE, replace(context.file(), 0, 0, "x"))), Set.of()))) {
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE)).extracting(CodeAction::title)
                    .containsExactly("Sort", "Apply all safe fixes");
        }
    }

    @Test
    @DisplayName("of 300 provider actions the first 256 wanted ones are returned")
    void boundsProvider() {
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> Collections.nCopies(
                300, CodeAction.of("own", CodeActionKind.REFACTOR, replace(context.file(), 0, 0, "x"))))) {
            assertThat(ask(host, 3, 3)).hasSize(256);
            assertThat(ask(host, 1, 1)).hasSize(257);
        }
    }

    @Test
    @DisplayName("a host can choose a smaller bound, which counts fixes and actions of the provider separately")
    void obeysLimit() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    for (final String title : List.of("first", "second", "third")) {
                        diagnostics.emit(problem(context.unit().span(0, 1), title,
                                fix(title, TextEdit.replace(context.unit().span(0, 1), title))));
                    }
                })
                .codeActions((context, request, diagnostics) -> Collections.nCopies(
                        3, CodeAction.lazy("own", CodeActionKind.REFACTOR, "x")), Set.of())
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withMaxCodeActions(2)).build()) {
            set(host, MAIN, "abc");
            assertThat(ask(host, 0, 0)).extracting(CodeAction::title)
                    .containsExactly("Change to `first`", "Change to `second`", "own", "own");
        }
    }

    @Test
    @DisplayName("an edit of the provider beyond its text, in an unknown file or in one without text fails the request")
    void validatesProviderEdits() {
        assertProviderFailure((context, request, diagnostics) -> List.of(CodeAction.of(
                        "a", CodeActionKind.SOURCE, replace(context.file(), 2, 4, "x"))),
                "code action edit [2, 4) ends beyond text length 3 of mem:///main.tiny");
        assertProviderFailure((context, request, diagnostics) -> List.of(CodeAction.of(
                        "a", CodeActionKind.SOURCE, replace(new FileId(4_711), 0, 1, "x"))),
                "code action edit names unknown file FileId[index=4711]");
        assertProviderFailure((context, request, diagnostics) -> List.of(CodeAction.of(
                        "a", CodeActionKind.SOURCE, replace(file(context.analysis(), OTHER), 0, 1, "x"))),
                "code action edit file mem:///other.tiny has no text");
    }

    @Test
    @DisplayName("a provider may edit another file of the host")
    void acceptsOtherFile() {
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> List.of(CodeAction.of(
                "other", CodeActionKind.REFACTOR, replace(file(context.analysis(), OTHER), 0, 3, "x"))))) {
            set(host, OTHER, "abc");

            assertThat(ask(host, 3, 3)).singleElement().satisfies(action ->
                    assertThat(action.edit().files()).containsExactly(file(host.snapshot(), OTHER)));
        }
    }

    @Test
    @DisplayName("a null list, a null action and an exception of the provider or the policy fail with one frame")
    void framesFailures() {
        assertProviderFailure((context, request, diagnostics) -> null, "code action provider result");
        assertProviderFailure((context, request, diagnostics) -> Arrays.asList((CodeAction) null),
                "code action provider result element");
        assertProviderFailure((context, request, diagnostics) -> {
            throw new IllegalStateException("boom");
        }, "boom");
        assertProviderFailure((context, request, diagnostics) -> {
            throw CancelledException.shared();
        }, "operation cancelled");
        assertRequestFailure(builder -> builder.quickFixes((context, diagnostic, suggestion) -> {
            throw new IllegalStateException("policy");
        }), "policy");
        assertRequestFailure(builder -> builder.quickFixes((context, diagnostic, suggestion) ->
                        QuickFix.of(suggestion).withKind(CodeActionKind.SOURCE)),
                "the kind of a quick fix is `quickfix` or starts with `quickfix.`, but it is `source`");
    }

    @Test
    @DisplayName("a failed check gives no fixes, and the actions of the language are still offered")
    void toleratesFailedCheck() {
        final AtomicBoolean broken = new AtomicBoolean();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (broken.get()) {
                        throw new IllegalStateException("check");
                    }
                })
                .codeActions((context, request, diagnostics) -> List.of(CodeAction.of(
                        "own", CodeActionKind.REFACTOR, replace(context.file(), 0, 0, "x"))), Set.of())
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .fileLoader((path, cancellation) -> {
                    throw new IllegalStateException("disk");
                }).build()) {
            broken.set(true);
            set(host, MAIN, "abc");
            assertThat(ask(host, 0, 0)).extracting(CodeAction::title).containsExactly("own");

            set(host, OTHER, "abc");
            host.apply(WorkspaceChange.builder().removeOverlay(OTHER).build());
            final Analysis analysis = host.snapshot();
            assertThat(analysis.codeActions(CodeActionRequest.of(file(analysis, MAIN), TextRange.of(0, 0))
                    .withCheckedFiles(List.of(file(analysis, OTHER))), Cancellation.NONE))
                    .as("the text of the checked file cannot be loaded")
                    .extracting(CodeAction::title).containsExactly("own");
        }
    }

    @Test
    @DisplayName("a lazy action gets its edit from the provider, validated like any other")
    void resolvesLazyActions() {
        final CodeActionProvider provider = new LazyProvider();
        try (AnalysisHost host = open("abc", context -> List.of(), builder ->
                builder.codeActions(provider, Set.of()))) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis, MAIN);

            assertThat(analysis.resolveCodeAction(file, "good", Cancellation.NONE))
                    .isEqualTo(replace(file, 0, 3, "abc!"));
            assertThat(analysis.resolveCodeAction(file, "none", Cancellation.NONE)).isNull();
            assertThat(analysis.resolveCodeAction(file, "empty", Cancellation.NONE)).isNull();
            assertResolveFailure(analysis, "beyond",
                    "code action edit [0, 9) ends beyond text length 3 of mem:///main.tiny");
            assertResolveFailure(analysis, "boom", "boom");

            assertThatNullPointerException().isThrownBy(() ->
                    analysis.resolveCodeAction(null, "a", Cancellation.NONE)).withMessage("file");
            assertThatNullPointerException().isThrownBy(() ->
                    analysis.resolveCodeAction(file, null, Cancellation.NONE)).withMessage("data");
            assertThatNullPointerException().isThrownBy(() ->
                    analysis.resolveCodeAction(file, "a", null)).withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.resolveCodeAction(new FileId(99), "a", Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.resolveCodeAction(file, "x".repeat(4_097), Cancellation.NONE));

            host.apply(WorkspaceChange.builder().removeOverlay(MAIN).build());
            assertThat(host.snapshot().resolveCodeAction(file, "good", Cancellation.NONE)).as("no text").isNull();
        }
    }

    @Test
    @DisplayName("a caller that asks learns which files a late edit depends on, and all of them after a failed query")
    void namesReadFiles() {
        final QueryDef<FileId, String> text = QueryDef.of("test.text",
                (context, file) -> context.get(IdeQueries.PARSE, file).text().asString());
        final QueryDef<String, String> broken = QueryDef.of("test.broken", (context, key) -> {
            throw new IllegalStateException("broken");
        });
        final CodeActionProvider provider = new CodeActionProvider() {

            @NotNull
            @Override
            public List<CodeAction> actions(@NotNull final FeatureContext context,
                                            @NotNull final CodeActionRequest request,
                                            @NotNull final List<FileDiagnostic> diagnostics) {
                context.query(text, file(context.analysis(), OTHER));
                return request.range().isEmpty() ? List.of(CodeAction.lazy("a", CodeActionKind.REFACTOR, "a"))
                        : List.of(CodeAction.of("b", CodeActionKind.REFACTOR, replace(context.file(), 0, 1, "b")));
            }

            @Nullable
            @Override
            public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                if (data.equals("broken")) {
                    assertThatThrownBy(() -> context.query(broken, "")).isInstanceOf(QueryException.class);
                }
                return data.equals("none") ? null : replace(context.file(), 0, 1, "x");
            }
        };
        final VfsPath unread = VfsPath.of("mem:///unread.tiny");
        try (AnalysisHost host = open("abc", context -> List.of(), builder ->
                builder.codeActions(provider, Set.of()))) {
            set(host, OTHER, "o");
            set(host, unread, "u");
            final Analysis analysis = host.snapshot();
            final FileId main = file(analysis, MAIN);
            final Set<FileId> read = new HashSet<>();

            for (int run = 0; run < 2; run++) {
                read.clear();
                analysis.codeActions(CodeActionRequest.of(main, TextRange.of(0, 0)), Cancellation.NONE, read::add);
                assertThat(read).as("the second run reads a memo").containsOnly(main, file(analysis, OTHER));
            }
            read.clear();
            analysis.codeActions(CodeActionRequest.of(main, TextRange.of(0, 1)), Cancellation.NONE, read::add);
            assertThat(read).as("no late edit").isEmpty();
            assertThat(analysis.resolveCodeAction(main, "none", Cancellation.NONE, read::add)).isNull();
            assertThat(read).as("no edit in these texts").containsOnly(main);
            assertThat(analysis.resolveCodeAction(main, "a", Cancellation.NONE, read::add)).isNotNull();
            assertThat(read).containsOnly(main);
            assertThat(analysis.resolveCodeAction(main, "broken", Cancellation.NONE, read::add)).isNotNull();
            assertThat(read).containsOnly(main, file(analysis, OTHER), file(analysis, unread));
        }
    }

    @Test
    @DisplayName("a caller that asks learns which files a provider read before it failed")
    void namesReadFilesOfFailure() {
        final CodeActionProvider provider = new CodeActionProvider() {

            @NotNull
            @Override
            public List<CodeAction> actions(@NotNull final FeatureContext context,
                                            @NotNull final CodeActionRequest request,
                                            @NotNull final List<FileDiagnostic> diagnostics) {
                return List.of();
            }

            @NotNull
            @Override
            public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                context.syntax(file(context.analysis(), OTHER));
                throw new IllegalStateException("nothing to change");
            }
        };
        try (AnalysisHost host = open("abc", context -> List.of(), builder ->
                builder.codeActions(provider, Set.of()))) {
            set(host, OTHER, "o");
            set(host, VfsPath.of("mem:///unread.tiny"), "u");
            final Analysis analysis = host.snapshot();
            final FileId main = file(analysis, MAIN);
            final Set<FileId> read = new HashSet<>();

            assertThatThrownBy(() -> analysis.resolveCodeAction(main, "", Cancellation.NONE, read::add))
                    .isInstanceOf(QueryFailedException.class).hasRootCauseMessage("nothing to change");
            assertThat(read).containsOnly(main, file(analysis, OTHER));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"fatal", "cancelled", "budget"})
    @DisplayName("a query that ended with a signal instead of a query exception counts as failed")
    void namesAllFilesAfterSignalOfQuery(@NotNull final String signal) {
        final QueryDef<String, String> broken = QueryDef.of("test.signal", (context, key) -> {
            throw switch (key) {
                case "fatal" -> Diagnostics.create().fatal(
                        Diagnostic.builder(Severity.ERROR, Message.text("fatal")).build());
                case "cancelled" -> CancelledException.shared();
                default -> new BudgetExceededException(BudgetDimension.STEPS, 1, null);
            };
        });
        try (AnalysisHost host = open("abc", context -> List.of(), builder ->
                builder.codeActions((context, request, diagnostics) -> {
                    assertThatThrownBy(() -> context.query(broken, signal)).isInstanceOf(RuntimeException.class);
                    return List.of(CodeAction.lazy("later", CodeActionKind.REFACTOR, ""));
                }, Set.of()))) {
            set(host, OTHER, "o");
            final Analysis analysis = host.snapshot();
            final FileId main = file(analysis, MAIN);
            final Set<FileId> read = new HashSet<>();

            assertThat(analysis.codeActions(
                    CodeActionRequest.of(main, TextRange.of(0, 0)), Cancellation.NONE, read::add)).hasSize(1);
            assertThat(read).containsOnly(main, file(analysis, OTHER));
        }
    }

    @Test
    @DisplayName("without a provider, and with one that offers no lazy actions, there is nothing to resolve")
    void resolvesNothingWithoutLazyActions() {
        try (AnalysisHost host = open("abc", context -> List.of(), UnaryOperator.identity())) {
            final Analysis analysis = host.snapshot();
            assertThat(analysis.resolveCodeAction(file(analysis, MAIN), "a", Cancellation.NONE)).isNull();
        }
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> List.of())) {
            final Analysis analysis = host.snapshot();
            assertThat(analysis.resolveCodeAction(file(analysis, MAIN), "a", Cancellation.NONE)).isNull();
        }
    }

    @Test
    @DisplayName("null arguments, unknown files and a range beyond the text are rejected before anything runs")
    void rejectsInvalidRequests() {
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> {
            throw new AssertionError("not reached");
        })) {
            final Analysis analysis = host.snapshot();
            final CodeActionRequest request = CodeActionRequest.of(file(analysis, MAIN), TextRange.of(0, 4));

            assertThatNullPointerException().isThrownBy(() -> analysis.codeActions(null, Cancellation.NONE))
                    .withMessage("request");
            assertThatNullPointerException().isThrownBy(() -> analysis.codeActions(request, null))
                    .withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.codeActions(request, Cancellation.NONE))
                    .withMessage("code action range ends beyond text length: 4 > 3");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.codeActions(
                    CodeActionRequest.of(new FileId(99), TextRange.of(0, 0)), Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.codeActions(
                    CodeActionRequest.of(file(analysis, MAIN), TextRange.of(0, 0))
                            .withCheckedFiles(List.of(new FileId(99))), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("a file without text or over the document limit has no actions")
    void ignoresUnusableTexts() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX)
                .codeActions((context, request, diagnostics) -> List.of(CodeAction.of(
                        "own", CodeActionKind.REFACTOR, replace(context.file(), 0, 0, "x"))), Set.of())
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withMaxDocumentLength(3)).build()) {
            set(host, MAIN, "abc");
            assertThat(ask(host, 0, 0)).hasSize(1);
            set(host, MAIN, "abcd");
            assertThat(ask(host, 0, 0)).isEmpty();
            host.apply(WorkspaceChange.builder().removeOverlay(MAIN).build());
            assertThat(ask(host, 0, 0)).isEmpty();
        }
    }

    @Test
    @DisplayName("a computing call inside policy or provider is rejected, and their contexts are dead afterwards")
    void confinesContexts() {
        final AtomicReference<FeatureContext> ofPolicy = new AtomicReference<>();
        final AtomicReference<FeatureContext> ofProvider = new AtomicReference<>();
        final Consumer<FeatureContext> nested = context -> assertThatIllegalStateException().isThrownBy(() ->
                context.analysis().codeActions(
                        CodeActionRequest.of(context.file(), TextRange.of(0, 0)), Cancellation.NONE));
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
            ofPolicy.set(context);
            nested.accept(context);
            return QuickFix.of(suggestion);
        };
        try (AnalysisHost host = open("abc", context -> List.of(problem(context.unit().span(0, 1), "p",
                fix("fix", TextEdit.delete(context.unit().span(0, 1))))), builder -> builder.quickFixes(policy)
                .codeActions((context, request, diagnostics) -> {
                    ofProvider.set(context);
                    nested.accept(context);
                    return List.of();
                }, Set.of()))) {
            assertThat(ask(host, 0, 0)).hasSize(1);

            assertThat(ofPolicy.get()).isNotSameAs(ofProvider.get());
            assertThatIllegalStateException().isThrownBy(() -> ofPolicy.get().text());
            assertThatIllegalStateException().isThrownBy(() -> ofProvider.get().text());
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a cancelled request ends policy and provider with reason REQUESTED")
    void mapsRequestedCancellation() {
        try (CancellationSource source = CancellationSource.create();
             AnalysisHost host = openWithProblem((context, request, diagnostics) -> {
                 source.cancel();
                 context.cancellation().checkCancelled();
                 return List.of();
             })) {
            final Analysis analysis = host.snapshot();
            final CodeActionRequest request = CodeActionRequest.of(file(analysis, MAIN), TextRange.of(0, 0));

            assertThatThrownBy(() -> analysis.codeActions(request, source.token()))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
        }
    }

    @Test
    @DisplayName("a change or the end of the host ends a running provider and a running policy with its reason")
    void mapsOutsideCancellation() throws Exception {
        for (final boolean inPolicy : new boolean[] {false, true}) {
            assertEndedFromOutside(inPolicy, CancelReason.NEW_REVISION, host -> set(host, MAIN, "b"));
            assertEndedFromOutside(inPolicy, CancelReason.CLOSED, AnalysisHost::close);
        }
    }

    @Test
    @DisplayName("two requests run at the same time on one analysis")
    void runsInParallel() throws Exception {
        final CountDownLatch bothInside = new CountDownLatch(2);
        try (AnalysisHost host = openWithProblem((context, request, diagnostics) -> {
            bothInside.countDown();
            try {
                assertThat(bothInside.await(30, TimeUnit.SECONDS)).as("both providers run").isTrue();
            } catch (final InterruptedException exception) {
                throw new AssertionError(exception);
            }
            return List.of();
        }); ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<List<CodeAction>> first = executor.submit(() -> ask(host, 0, 0));
            final Future<List<CodeAction>> second = executor.submit(() -> ask(host, 0, 0));

            assertThat(first.get(50, TimeUnit.SECONDS)).hasSize(1).isEqualTo(second.get(50, TimeUnit.SECONDS));
            assertThat(applied(host, first.get(1, TimeUnit.SECONDS).getFirst())).isEqualTo("xbc");
        }
    }

    /**
     * Opens the text {@code abc} with one problem at its first character and a provider.
     *
     * @param provider the provider of the language
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost openWithProblem(@NotNull final CodeActionProvider provider) {
        return openWithProblem(builder -> builder.codeActions(provider, Set.of()));
    }

    /**
     * Opens the text {@code abc} with one problem at its first character.
     *
     * @param features registers further providers
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost openWithProblem(@NotNull final UnaryOperator<LanguageFeatures.Builder> features) {
        return open("abc", context -> context.text().length() < 1 ? List.of() : List.of(
                problem(context.unit().span(0, 1), "p",
                        fix("fix", TextEdit.replace(context.unit().span(0, 1), "x")))), features);
    }

    /**
     * Creates an edit with one replacement.
     *
     * @param file the file to change
     * @param start the start of the range
     * @param end the end of the range
     * @param text the new text
     * @return the edit
     */
    @NotNull
    private static WorkspaceEdit replace(@NotNull final FileId file, final int start, final int end,
                                         @NotNull final String text) {
        return WorkspaceEdit.of(file, List.of(new TextReplacement(TextRange.of(start, end), text)));
    }

    /**
     * Requires a request to fail in the provider.
     *
     * @param provider the failing provider
     * @param message the message of the cause
     */
    private static void assertProviderFailure(@NotNull final CodeActionProvider provider,
                                              @NotNull final String message) {
        assertRequestFailure(builder -> builder.codeActions(provider, Set.of()), message);
    }

    /**
     * Requires a request to fail with the frame of code actions.
     *
     * @param features registers the failing part
     * @param message the message of the cause
     */
    private static void assertRequestFailure(@NotNull final UnaryOperator<LanguageFeatures.Builder> features,
                                             @NotNull final String message) {
        try (AnalysisHost host = openWithProblem(features)) {
            set(host, OTHER, "gone");
            host.apply(WorkspaceChange.builder().removeOverlay(OTHER).build());

            assertThatThrownBy(() -> ask(host, 0, 0)).isInstanceOfSatisfying(QueryFailedException.class, failure -> {
                assertThat(failure.failedFrame().description()).isEqualTo("ide.codeAction of mem:///main.tiny");
                assertThat(failure.getCause()).hasMessage(message);
            });
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires the computation of a lazy edit in the main file to fail with its frame.
     *
     * @param analysis the analysis to ask
     * @param data the data of the action
     * @param message the message of the cause
     */
    private static void assertResolveFailure(@NotNull final Analysis analysis, @NotNull final String data,
                                             @NotNull final String message) {
        final FileId file = file(analysis, MAIN);
        assertThatThrownBy(() -> analysis.resolveCodeAction(file, data, Cancellation.NONE))
                .isInstanceOfSatisfying(QueryFailedException.class, failure -> {
                    assertThat(failure.failedFrame().description())
                            .isEqualTo("ide.codeActionResolve of mem:///main.tiny");
                    assertThat(failure.getCause()).hasMessage(message);
                });
    }

    /**
     * Requires a callback that polls its context to end when another thread changes or closes the host.
     *
     * @param inPolicy whether the policy waits, otherwise the provider does
     * @param reason the expected cancellation reason
     * @param interruption the call of the other thread; it has to return once the callback has ended
     * @throws Exception if waiting is interrupted or times out
     */
    private static void assertEndedFromOutside(final boolean inPolicy, @NotNull final CancelReason reason,
                                               @NotNull final Consumer<AnalysisHost> interruption) throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final Consumer<FeatureContext> waiting = context -> {
            entered.countDown();
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (System.nanoTime() < deadline) {
                context.cancellation().checkCancelled();
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            throw new AssertionError("cancellation was not observed within 20 seconds");
        };
        try (AnalysisHost host = openWithProblem(builder -> inPolicy
                ? builder.quickFixes((context, diagnostic, suggestion) -> {
                    waiting.accept(context);
                    return null;
                })
                : builder.codeActions((context, request, diagnostics) -> {
                    waiting.accept(context);
                    return List.of();
                }, Set.of()));
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<List<CodeAction>> reader = executor.submit(() -> ask(host, 0, 0));
            assertThat(entered.await(20, TimeUnit.SECONDS)).as("the callback started").isTrue();
            final Future<?> other = executor.submit(() -> interruption.accept(host));

            assertThatThrownBy(() -> reader.get(30, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(reason));
            other.get(30, TimeUnit.SECONDS);
        }
    }

    /**
     * Computes edits whose outcome the data names.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class LazyProvider implements CodeActionProvider {

        /**
         * Creates the provider.
         */
        private LazyProvider() {
        }

        /**
         * Offers nothing; the tests resolve data directly.
         *
         * @param context the request context
         * @param request the request
         * @param diagnostics the diagnostics at the range
         * @return an empty list
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            return List.of();
        }

        /**
         * Produces the outcome that the data names.
         *
         * @param context the request context
         * @param data the name of the outcome
         * @return a good, a missing, an empty or a wrong edit
         */
        @Nullable
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return switch (data) {
                case "good" -> replace(context.file(), 0, 3, context.text().asString() + "!");
                case "none" -> null;
                case "empty" -> WorkspaceEdit.builder().build();
                case "beyond" -> replace(context.file(), 0, 9, "x");
                default -> throw new IllegalStateException(data);
            };
        }
    }
}
