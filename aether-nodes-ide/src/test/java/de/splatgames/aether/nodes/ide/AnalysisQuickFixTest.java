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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.diagnostic.FixApplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import static de.splatgames.aether.nodes.ide.CodeActionFixture.MAIN;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.MARK_ALL;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.OTHER;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.applied;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.apply;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.ask;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.file;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.fix;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.open;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.problem;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.set;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the way from the suggestion of a diagnostic to an edit: which fixes are offered, where, and that none
 * reaches a text it was not made for.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisQuickFixTest {

    /**
     * Number of generated cases of each property.
     */
    private static final int CASES = 1_000;

    /**
     * Characters of the generated texts.
     */
    @NotNull
    private static final List<String> CHARACTERS = List.of("a", "b", "c", " ", "\n", "\r\n", "\r", "\uD83D\uDE00");

    @Test
    @DisplayName("without a policy fixes are titled by their new text, none is preferred, and there is no fix-all")
    void offersDefaults() {
        try (AnalysisHost host = open("prot = 1", context -> List.of(problem(context.unit().span(0, 4), "unknown",
                fix("did you mean `port`?", TextEdit.replace(context.unit().span(0, 4), "port")),
                Suggestion.replace(context.unit().span(0, 4), "root", "or `root`?"))), UnaryOperator.identity())) {
            final List<CodeAction> actions = ask(host, 2, 2);

            assertThat(actions).extracting(CodeAction::title).containsExactly("Change to `port`", "Change to `root`");
            assertThat(actions).extracting(CodeAction::kind).containsOnly(CodeActionKind.QUICK_FIX);
            assertThat(actions).extracting(CodeAction::isPreferred).containsOnly(false);
            assertThat(actions).extracting(CodeAction::data).containsOnlyNulls();
            assertThat(actions.getFirst().solved()).singleElement().satisfies(solved ->
                    assertThat(solved.diagnostic().message().toPlainString()).isEqualTo("unknown"));
            assertThat(applied(host, actions.getFirst())).isEqualTo("port = 1");
            assertThat(ask(host, 0, 8, CodeActionKind.SOURCE_FIX_ALL)).isEmpty();
            assertThat(ask(host, 0, 8, CodeActionKind.SOURCE)).isEmpty();
        }
    }

    @Test
    @DisplayName("a fix with placeholders is never offered")
    void hidesPlaceholders() {
        try (AnalysisHost host = open("a", context -> List.of(problem(context.unit().span(), "p",
                fix("fill in", TextEdit.replace(context.unit().span(), "<name>"))
                        .withApplicability(Applicability.HAS_PLACEHOLDERS))),
                builder -> builder.quickFixes(MARK_ALL))) {
            assertThat(ask(host, 0, 1)).isEmpty();
            assertThat(ask(host, 0, 1, CodeActionKind.SOURCE_FIX_ALL)).isEmpty();
        }
    }

    @ParameterizedTest(name = "[{0},{1}) on the problem at [2,4): {2}")
    @CsvSource({"0, 1, false", "1, 1, false", "2, 2, true", "0, 2, true", "3, 3, true", "4, 4, true", "4, 6, true",
            "5, 5, false", "0, 6, true"})
    @DisplayName("a caret or selection gets the fixes of the diagnostics it touches, ends included")
    void touchesRange(final int start, final int end, final boolean offered) {
        try (AnalysisHost host = open("abcdef", context -> List.of(problem(context.unit().span(2, 4), "p",
                fix("f", TextEdit.replace(context.unit().span(2, 4), "x")))), UnaryOperator.identity())) {
            assertThat(ask(host, start, end)).hasSize(offered ? 1 : 0);
        }
    }

    @Test
    @DisplayName("an empty diagnostic is reached at the end of a text and in an empty file")
    void touchesEmptyDiagnostic() {
        final Function<FeatureContext, List<Diagnostic>> missing = context -> {
            final int end = context.text().length();
            return List.of(problem(context.unit().span(end, end), "missing",
                    fix("insert", TextEdit.insert(context.unit().id(), end, ";"))));
        };
        try (AnalysisHost host = open("ab", missing, UnaryOperator.identity())) {
            assertThat(ask(host, 2, 2)).hasSize(1);
            assertThat(ask(host, 1, 1)).isEmpty();
            assertThat(applied(host, ask(host, 0, 2).getFirst())).isEqualTo("ab;");

            set(host, MAIN, "");
            assertThat(applied(host, ask(host, 0, 0).getFirst())).isEqualTo(";");
        }
    }

    @Test
    @DisplayName("an edit in the argument of a macro goes to the argument, one in its body goes nowhere")
    void mapsMacros() {
        // Offsets: the definition body "B" is at 0, the call "F(v)" at 2, its argument "v" at 4.
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceUnit expanded = root.map().beginExpansion(root.span(2, 6), "F", ExpansionKind.FUNCTION_MACRO)
                    .appendCopied(root.span(0, 1), SegmentRole.DEFINITION)
                    .appendCopied(root.span(4, 5), SegmentRole.ARGUMENT)
                    .finish();
            final SourceUnit synthetic = root.map().addSynthetic(SourceText.of("made", "s"), "made up", null);
            return List.of(problem(root.span(2, 6), "p",
                    fix("body", TextEdit.replace(expanded.span(0, 1), "x")),
                    fix("argument", TextEdit.replace(expanded.span(1, 2), "y")),
                    fix("body and argument", TextEdit.replace(expanded.span(0, 1), "x"),
                            TextEdit.replace(expanded.span(1, 2), "x")),
                    fix("across both", TextEdit.replace(expanded.span(0, 2), "x")),
                    fix("synthetic", TextEdit.replace(synthetic.span(), "x")),
                    fix("root and synthetic", TextEdit.replace(root.span(0, 1), "x"),
                            TextEdit.replace(synthetic.span(), "x"))));
        };
        try (AnalysisHost host = open("B F(v)", reported, UnaryOperator.identity())) {
            final List<CodeAction> actions = ask(host, 2, 2);

            assertThat(actions).extracting(CodeAction::title).containsExactly("Change to `y`");
            assertThat(applied(host, actions.getFirst())).isEqualTo("B F(y)");
        }
    }

    @Test
    @DisplayName("a file included twice gets an equal edit once, and no fix when its two copies disagree")
    void joinsRepeatedInclude() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceText text = SourceText.of(OTHER.value(), "abc");
            final SourceUnit first = root.map().addIncluded(root.span(0, 1), text, OTHER.resource());
            final SourceUnit second = root.map().addIncluded(root.span(2, 3), text, OTHER.resource());
            return List.of(problem(root.span(0, 3), "p",
                    fix("equal", TextEdit.replace(first.span(1, 2), "x"), TextEdit.replace(second.span(1, 2), "x")),
                    fix("different text", TextEdit.replace(first.span(1, 2), "x"),
                            TextEdit.replace(second.span(1, 2), "y")),
                    fix("overlap", TextEdit.replace(first.span(0, 2), "x"),
                            TextEdit.replace(second.span(1, 3), "y")),
                    fix("two insertions", TextEdit.insert(first.id(), 1, "x"),
                            TextEdit.insert(second.id(), 1, "y")),
                    fix("apart", TextEdit.replace(first.span(0, 1), "x"),
                            TextEdit.replace(second.span(2, 3), "y"))));
        };
        try (AnalysisHost host = open("i i", reported, UnaryOperator.identity())) {
            set(host, OTHER, "abc");
            final FileId other = file(host.snapshot(), OTHER);
            final List<CodeAction> actions = ask(host, 0, 0);

            assertThat(actions).extracting(CodeAction::title).containsExactly("equal", "apart");
            assertThat(actions).extracting(action -> apply("abc", action.edit().edits(other)))
                    .containsExactly("axc", "xby");
        }
    }

    @Test
    @DisplayName("a fix over two files changes both in one edit, and fix-all leaves it out")
    void editsTwoFiles() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceUnit included = root.map().addIncluded(
                    root.span(0, 1), SourceText.of(OTHER.value(), "abc"), OTHER.resource());
            return List.of(problem(root.span(0, 1), "p", fix("both",
                    TextEdit.replace(root.span(0, 1), "I"), TextEdit.replace(included.span(2, 3), "C"))));
        };
        try (AnalysisHost host = open("i", reported, builder -> builder.quickFixes(MARK_ALL))) {
            set(host, OTHER, "abc");
            final Analysis analysis = host.snapshot();
            final WorkspaceEdit edit = ask(host, 0, 0).getFirst().edit();

            assertThat(edit.files()).containsExactly(file(analysis, MAIN), file(analysis, OTHER));
            assertThat(apply("i", edit.edits(file(analysis, MAIN)))).isEqualTo("I");
            assertThat(apply("abc", edit.edits(file(analysis, OTHER)))).isEqualTo("abC");
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL)).isEmpty();
        }
    }

    @Test
    @DisplayName("a fix for an older text, a vanished file, no file or a place beyond the text is left out")
    void rejectsForeignTexts() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceMap map = root.map();
            final Span directive = root.span(0, 1);
            final SourceUnit current = map.addIncluded(
                    directive, SourceText.of("another name", "abc", 3), OTHER.resource());
            final SourceUnit older = map.addIncluded(
                    directive, SourceText.of(OTHER.value(), "abd"), OTHER.resource());
            final SourceUnit gone = map.addIncluded(directive, SourceText.of("mem:///gone.tiny", "abc"),
                    VfsPath.of("mem:///gone.tiny").resource());
            final SourceUnit unnamed = map.addRoot(SourceText.of("no path", "i"));
            return List.of(problem(directive, "p",
                    fix("same characters", TextEdit.replace(current.span(0, 1), "y")),
                    fix("older", TextEdit.replace(older.span(0, 1), "x")),
                    fix("older and current", TextEdit.replace(older.span(0, 1), "x"),
                            TextEdit.replace(root.span(0, 1), "x")),
                    fix("gone", TextEdit.replace(gone.span(0, 1), "x")),
                    fix("unnamed", TextEdit.replace(unnamed.span(0, 1), "x")),
                    fix("beyond", TextEdit.replace(Span.of(root.id(), 0, 2), "x"))));
        };
        try (AnalysisHost host = open("i", reported, builder -> builder.quickFixes(MARK_ALL))) {
            set(host, OTHER, "abc");

            assertThat(ask(host, 0, 0)).extracting(CodeAction::title).containsExactly("Change to `y`");
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL)).isEmpty();
        }
    }

    @Test
    @DisplayName("the check of an including file gives the fixes of the included one, and an equal fix appears once")
    void readsCheckedFiles() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceUnit included = root.map().addIncluded(
                    root.span(0, 1), SourceText.of(OTHER.value(), "abc"), OTHER.resource());
            return List.of(
                    problem(included.span(2, 3), "late", fix("late", TextEdit.replace(included.span(2, 3), "z"))),
                    problem(included.span(0, 1), "one", fix("same", TextEdit.replace(included.span(0, 1), "x"))),
                    problem(included.span(0, 1), "two", fix("same", TextEdit.replace(included.span(0, 1), "x"))),
                    problem(root.span(0, 1), "own", fix("own", TextEdit.replace(root.span(0, 1), "o"))));
        };
        try (AnalysisHost host = open("i", reported, UnaryOperator.identity())) {
            set(host, OTHER, "abc");
            final Analysis analysis = host.snapshot();
            final FileId other = file(analysis, OTHER);
            final CodeActionRequest alone = CodeActionRequest.of(other, TextRange.of(0, 3));

            assertThat(analysis.codeActions(alone, Cancellation.NONE)).isEmpty();
            final List<CodeAction> actions = analysis.codeActions(
                    alone.withCheckedFiles(List.of(other, file(analysis, MAIN))), Cancellation.NONE);
            assertThat(actions).extracting(CodeAction::title).containsExactly("Change to `x`", "Change to `z`");
            assertThat(actions.getFirst().solved()).extracting(solved -> solved.diagnostic().message().toPlainString())
                    .containsExactly("one", "two");
        }
    }

    @Test
    @DisplayName("a policy sets title, kind and preference, hides fixes, and the filter uses the kind it chose")
    void asksPolicy() {
        final CodeActionKind allow = CodeActionKind.of("quickfix.scripts.allow");
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
            assertThat(context.text().asString()).isEqualTo("abc");
            assertThat(diagnostic.range()).isEqualTo(TextRange.of(0, 1));
            return switch (suggestion.message().toPlainString()) {
                case "allow" -> QuickFix.of(suggestion).withTitle("Allow the script")
                        .withKind(allow).withPreferred(true);
                case "hide" -> null;
                default -> QuickFix.of(suggestion);
            };
        };
        try (AnalysisHost host = open("abc", context -> List.of(problem(context.unit().span(0, 1), "p",
                fix("allow", TextEdit.replace(context.unit().span(0, 1), "x")),
                fix("hide", TextEdit.replace(context.unit().span(0, 1), "y")),
                fix("plain", TextEdit.replace(context.unit().span(0, 1), "z")))),
                builder -> builder.quickFixes(policy))) {
            final List<CodeAction> actions = ask(host, 0, 0);

            assertThat(actions).extracting(CodeAction::title).containsExactly("Allow the script", "Change to `z`");
            assertThat(actions).extracting(CodeAction::kind).containsExactly(allow, CodeActionKind.QUICK_FIX);
            assertThat(actions).extracting(CodeAction::isPreferred).containsExactly(true, false);
            assertThat(ask(host, 0, 0, allow)).extracting(CodeAction::title).containsExactly("Allow the script");
            assertThat(ask(host, 0, 0, CodeActionKind.of("quickfix.scripts"))).hasSize(1);
            assertThat(ask(host, 0, 0, CodeActionKind.QUICK_FIX)).hasSize(2);
            assertThat(ask(host, 0, 0, CodeActionKind.REFACTOR)).isEmpty();
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL)).as("none is marked for fix-all").isEmpty();
        }
    }

    @Test
    @DisplayName("the policy sees the edits at their final place")
    void policySeesMappedSuggestion() {
        final AtomicReference<Span> seen = new AtomicReference<>();
        final AtomicReference<Span> expected = new AtomicReference<>();
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit root = context.unit();
            final SourceUnit expanded = root.map().beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                    .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT).finish();
            expected.set(root.span(2, 3));
            return List.of(problem(root.span(), "p", fix("f", TextEdit.replace(expanded.span(), "x"))));
        };
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
            seen.set(suggestion.edits().getFirst().span());
            return QuickFix.of(suggestion);
        };
        try (AnalysisHost host = open("F(v)", reported, builder -> builder.quickFixes(policy))) {
            assertThat(ask(host, 0, 0)).hasSize(1);
            assertThat(seen.get()).isEqualTo(expected.get());
        }
    }

    @Test
    @DisplayName("a request for a caret does not ask the policy about other places, a request for fix-all does")
    void asksPolicyOnlyWhereNeeded() {
        final AtomicInteger calls = new AtomicInteger();
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final List<Diagnostic> result = new ArrayList<>();
            for (int index = 0; index < 10; index += 2) {
                result.add(problem(context.unit().span(index, index + 1), "p",
                        fix("f", TextEdit.replace(context.unit().span(index, index + 1), "x"))));
            }
            return result;
        };
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
            calls.incrementAndGet();
            return QuickFix.of(suggestion).withFixAll(true);
        };
        try (AnalysisHost host = open("abcdefghij", reported, builder -> builder.quickFixes(policy))) {
            assertThat(ask(host, 4, 4)).hasSize(1);
            assertThat(calls).hasValue(1);

            calls.set(0);
            assertThat(ask(host, 4, 4, CodeActionKind.REFACTOR)).isEmpty();
            assertThat(calls).hasValue(0);

            assertThat(ask(host, 4, 4, CodeActionKind.SOURCE_FIX_ALL)).hasSize(1);
            assertThat(calls).hasValue(5);
        }
    }

    @Test
    @DisplayName("fix-all is offered only to a request that names it, covers the whole file and is not preferred")
    void offersFixAll() {
        try (AnalysisHost host = open("abcd", context -> List.of(
                problem(context.unit().span(0, 1), "first", fix("a", TextEdit.replace(context.unit().span(0, 1), "A"))),
                problem(context.unit().span(3, 4), "last", fix("d", TextEdit.replace(context.unit().span(3, 4), "D")))),
                builder -> builder.quickFixes(MARK_ALL))) {
            final List<CodeAction> all = ask(host, 1, 1, CodeActionKind.SOURCE_FIX_ALL);

            assertThat(ask(host, 0, 4)).extracting(CodeAction::title).containsExactly("Change to `A`", "Change to `D`");
            assertThat(ask(host, 0, 4, CodeActionKind.QUICK_FIX)).hasSize(2);
            assertThat(all).singleElement().satisfies(action -> {
                assertThat(action.title()).isEqualTo("Apply all safe fixes");
                assertThat(action.kind()).isEqualTo(CodeActionKind.SOURCE_FIX_ALL);
                assertThat(action.isPreferred()).isFalse();
                assertThat(action.solved()).extracting(solved -> solved.diagnostic().message().toPlainString())
                        .containsExactly("first", "last");
                assertThat(applied(host, action)).isEqualTo("AbcD");
            });
            assertThat(ask(host, 1, 1, CodeActionKind.SOURCE)).isEqualTo(all);
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL, CodeActionKind.QUICK_FIX))
                    .extracting(CodeAction::title).containsExactly("Change to `A`", "Apply all safe fixes");
        }
    }

    @Test
    @DisplayName("fix-all takes one marked fix of each diagnostic, equal edits once, and leaves conflicting fixes out")
    void resolvesConflicts() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit unit = context.unit();
            return List.of(
                    problem(unit.span(0, 1), "1", fix("unmarked", TextEdit.replace(unit.span(0, 1), "?")),
                            fix("mark import", TextEdit.insert(unit.id(), 0, "+"),
                                    TextEdit.replace(unit.span(0, 1), "A")),
                            fix("mark second", TextEdit.replace(unit.span(5, 6), "?"))),
                    problem(unit.span(1, 2), "2", fix("mark import too", TextEdit.insert(unit.id(), 0, "+"),
                            TextEdit.replace(unit.span(1, 2), "B"))),
                    problem(unit.span(2, 3), "3", fix("mark overlap", TextEdit.replace(unit.span(1, 3), "?"))),
                    problem(unit.span(3, 4), "4", fix("mark half", TextEdit.replace(unit.span(3, 4), "?"),
                            TextEdit.insert(unit.id(), 0, "-"))),
                    problem(unit.span(4, 5), "5", fix("mark last", TextEdit.replace(unit.span(4, 5), "E"))));
        };
        try (AnalysisHost host = open("abcdef", reported, builder -> builder.quickFixes(new MarkByMessage()))) {
            final CodeAction all = ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL).getFirst();

            assertThat(applied(host, all)).isEqualTo("+ABcdEf");
            assertThat(all.title()).isEqualTo("Fix them");
            assertThat(all.solved()).extracting(solved -> solved.diagnostic().message().toPlainString())
                    .containsExactly("1", "2", "5");
        }
    }

    @Test
    @DisplayName("a fix that splits a line break or an emoji is left out as a whole, and fix-all keeps the others")
    void leavesOutSplittingFixes() {
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final SourceUnit unit = context.unit();
            // Offsets: "a" 0, "+" 1, "b" 2, CR 3, LF 4, "c" 5, "+" 6, the emoji 7 and 8, CR 9, "d" 10.
            return List.of(problem(unit.span(1, 2), "1", fix("plus", TextEdit.delete(unit.span(1, 2)))),
                    problem(unit.span(3, 4), "2", fix("CR", TextEdit.delete(unit.span(3, 4)))),
                    problem(unit.span(4, 5), "3", fix("LF", TextEdit.delete(unit.span(4, 5)))),
                    problem(unit.span(4, 4), "4", fix("between", TextEdit.insert(unit.id(), 4, "x"))),
                    problem(unit.span(5, 6), "5", fix("half", TextEdit.replace(unit.span(5, 6), "C"),
                            TextEdit.delete(unit.span(7, 8)))),
                    problem(unit.span(6, 7), "6", fix("second plus", TextEdit.delete(unit.span(6, 7)))),
                    problem(unit.span(7, 9), "7", fix("emoji", TextEdit.replace(unit.span(7, 9), ":)"))),
                    problem(unit.span(9, 10), "8", fix("lone CR", TextEdit.replace(unit.span(9, 10), "\n"))),
                    problem(unit.span(3, 5), "9", fix("CRLF", TextEdit.replace(unit.span(3, 5), "\n"))));
        };
        final String text = "a+b\r\nc+\uD83D\uDE00\rd";
        try (AnalysisHost host = open(text, reported, builder -> builder.quickFixes(MARK_ALL))) {
            assertThat(ask(host, 0, text.length())).extracting(CodeAction::title)
                    .containsExactly("plus", "CRLF", "second plus", "Change to `:)`", "lone CR");
            assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL)).singleElement()
                    .satisfies(all -> assertThat(applied(host, all)).isEqualTo("ab\nc:)\nd"));
        }
    }

    @Test
    @DisplayName("of 257 fixes the first 256 are offered, and the action of the language still follows")
    void boundsFixes() {
        final WorkspaceEdit own = WorkspaceEdit.of(new FileId(0),
                List.of(new TextReplacement(TextRange.of(0, 0), "own")));
        final Function<FeatureContext, List<Diagnostic>> reported = context -> {
            final List<Diagnostic> result = new ArrayList<>();
            for (int index = 0; index < 257; index++) {
                result.add(problem(context.unit().span(0, 1), "p" + index,
                        fix("fix", TextEdit.replace(context.unit().span(0, 1), "x" + index))));
            }
            return result;
        };
        try (AnalysisHost host = open("a", reported, builder -> builder.codeActions(
                (context, request, diagnostics) -> {
                    assertThat(diagnostics).hasSize(257);
                    return List.of(CodeAction.of("own", CodeActionKind.REFACTOR, own));
                }, Set.of()))) {
            final List<CodeAction> actions = ask(host, 0, 0);

            assertThat(actions).hasSize(257);
            assertThat(actions.get(255).title()).isEqualTo("Change to `x255`");
            assertThat(actions.get(256).title()).isEqualTo("own");
        }
    }

    @Test
    @DisplayName("property: a fix has the effect that the testkit computes for it, or splits a character and is absent")
    void agreesWithReference() {
        final Random random = new Random(20_260_101);
        final AtomicReference<Diagnostic> reported = new AtomicReference<>();
        final AtomicReference<SourceUnit> unit = new AtomicReference<>();
        int offered = 0;
        try (AnalysisHost host = open("", context -> {
            unit.set(context.unit());
            reported.set(problem(context.unit().span(), "p", randomFix(random, context.unit(), 0)));
            return List.of(reported.get());
        }, UnaryOperator.identity())) {
            for (int index = 0; index < CASES; index++) {
                set(host, MAIN, randomText(random) + index);
                final List<CodeAction> actions = ask(host, 0, 0);
                final String expected = reference(List.of(reported.get()), unit.get());

                assertThat(actions).as("case %d", index).hasSize(expected == null ? 0 : 1);
                if (expected != null) {
                    assertThat(applied(host, actions.getFirst())).as("case %d", index).isEqualTo(expected);
                    offered++;
                }
            }
        }
        assertThat(offered).as("both outcomes occur often").isBetween(CASES / 5, CASES - CASES / 20);
    }

    @Test
    @DisplayName("property: fix-all takes the fixes that the reference applier takes, and the same on every run")
    void fixAllAgreesWithReference() {
        final Random random = new Random(20_260_102);
        final AtomicReference<List<Diagnostic>> reported = new AtomicReference<>();
        final AtomicReference<SourceUnit> unit = new AtomicReference<>();
        try (AnalysisHost host = open("0", context -> {
            final List<Diagnostic> result = new ArrayList<>();
            final int count = 1 + random.nextInt(8);
            for (int index = 0; index < count; index++) {
                final int start = random.nextInt(context.text().length());
                result.add(problem(context.unit().span(start, start), "p" + index,
                        randomFix(random, context.unit(), index)));
            }
            unit.set(context.unit());
            reported.set(result);
            return result;
        }, builder -> builder.quickFixes(MARK_ALL))) {
            for (int index = 0; index < CASES; index++) {
                set(host, MAIN, randomText(random) + index);
                final List<CodeAction> actions = ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL);
                final List<Diagnostic> ordered = new ArrayList<>(reported.get());
                ordered.sort(Comparator.comparingInt(item -> Objects.requireNonNull(item.anchorSpan()).start()));
                final String expected = reference(ordered, unit.get());

                assertThat(actions).as("case %d", index).hasSize(expected == null ? 0 : 1);
                if (expected != null) {
                    assertThat(applied(host, actions.getFirst())).as("case %d", index).isEqualTo(expected);
                }
                assertThat(ask(host, 0, 0, CodeActionKind.SOURCE_FIX_ALL)).as("case %d", index).isEqualTo(actions);
            }
        }
    }

    /**
     * Applies the fixes with the testkit.
     *
     * @param diagnostics the diagnostics in the order of the answer
     * @param unit the unit of the main file, the only one that the generated fixes can reach
     * @return the changed text, or {@code null} when no fix can be applied
     */
    @Nullable
    private static String reference(@NotNull final List<Diagnostic> diagnostics, @NotNull final SourceUnit unit) {
        final String text = unit.text().asString();
        return FixApplier.apply(DiagnosticList.of(diagnostics), unit.map(), suggestion -> {
            final Suggestion mapped = Provenance.mapToEditable(suggestion, unit.map());
            return mapped != null && mapped.edits().stream().noneMatch(edit ->
                    splits(text, edit.span().start()) || splits(text, edit.span().end()));
        }).texts().values().stream().findFirst().orElse(null);
    }

    /**
     * Reports whether an offset lies inside a line break or a surrogate pair.
     *
     * @param text the text
     * @param offset an offset in it
     * @return whether an editor has no position for the offset
     */
    private static boolean splits(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length() && (text.startsWith("\r\n", offset - 1)
                || Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset)));
    }

    /**
     * Creates a text of letters, emojis and line breaks of all kinds.
     *
     * @param random the seeded source
     * @return a text of 1 to 24 characters
     */
    @NotNull
    private static String randomText(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        final int length = 1 + random.nextInt(24);
        for (int index = 0; index < length; index++) {
            text.append(CHARACTERS.get(random.nextInt(CHARACTERS.size())));
        }
        return text.toString();
    }

    /**
     * Creates a fix with one to three edits in the file or in an expansion of random parts of it.
     *
     * @param random the seeded source
     * @param root the unit of the file
     * @param number a number that keeps the new texts of different fixes apart
     * @return a valid suggestion; not every one can be mapped to the file
     */
    @NotNull
    private static Suggestion randomFix(@NotNull final Random random, @NotNull final SourceUnit root,
                                        final int number) {
        final SourceUnit expanded = root.map().beginExpansion(root.span(), "M", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(randomSpan(random, root), SegmentRole.ARGUMENT)
                .appendSynthesized("s")
                .appendCopied(randomSpan(random, root), SegmentRole.ARGUMENT)
                .finish();
        while (true) {
            final List<TextEdit> edits = new ArrayList<>();
            final int count = 1 + random.nextInt(3);
            for (int index = 0; index < count; index++) {
                final Span span = randomSpan(random, random.nextInt(4) == 0 ? expanded : root);
                edits.add(TextEdit.replace(span, "<" + number + "." + index + ">"));
            }
            try {
                return fix("fix " + number, edits.toArray(TextEdit[]::new));
            } catch (final IllegalArgumentException conflict) {
                // The generated edits overlap; draw again.
            }
        }
    }

    /**
     * Draws a range of up to six units, sometimes empty.
     *
     * @param random the seeded source
     * @param unit the unit to draw from
     * @return a span inside the unit
     */
    @NotNull
    private static Span randomSpan(@NotNull final Random random, @NotNull final SourceUnit unit) {
        final int start = random.nextInt(unit.length() + 1);
        return unit.span(start, Math.min(unit.length(), start + random.nextInt(7)));
    }

    /**
     * Marks the fixes whose message says so for fix-all and gives fix-all a title of its own.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class MarkByMessage implements QuickFixPolicy {

        /**
         * Creates the policy.
         */
        private MarkByMessage() {
        }

        /**
         * Marks a fix whose message starts with {@code mark}.
         *
         * @param context the request context
         * @param diagnostic the diagnostic that carries the fix
         * @param suggestion the fix
         * @return its presentation
         */
        @NotNull
        @Override
        public QuickFix quickFix(@NotNull final FeatureContext context, @NotNull final FileDiagnostic diagnostic,
                                 @NotNull final Suggestion suggestion) {
            return QuickFix.of(suggestion).withFixAll(suggestion.message().toPlainString().startsWith("mark"));
        }

        /**
         * Returns a title other than the default.
         *
         * @return the title of fix-all
         */
        @NotNull
        @Override
        public String fixAllTitle() {
            return "Fix them";
        }
    }
}
