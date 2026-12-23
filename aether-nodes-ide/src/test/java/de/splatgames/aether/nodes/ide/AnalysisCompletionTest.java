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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies completion requests: ranges, the bound, failures, cancellation and details on selection.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisCompletionTest {

    /**
     * File used by every test.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///caret.tiny");

    @Test
    @DisplayName("a provider sees text, offset and trigger, and its list comes back unchanged")
    void answersRequest() {
        final AtomicReference<CompletionTrigger> seen = new AtomicReference<>();
        final CompletionList expected = CompletionList.of(TextRange.of(2, 4), List.of(
                CompletionItem.of("port", CompletionKind.PROPERTY).withDetail("int"),
                CompletionItem.of("host", CompletionKind.PROPERTY)));
        final CompletionProvider provider = (context, offset, trigger) -> {
            seen.set(trigger);
            assertThat(context.text().asString()).isEqualTo("a po");
            assertThat(offset).isEqualTo(4);
            return expected;
        };
        try (AnalysisHost host = open(provider, "a po")) {
            assertThat(host.snapshot().completion(
                    position(host, 4), CompletionTrigger.character('.'), Cancellation.NONE)).isEqualTo(expected);
            assertThat(seen).hasValue(CompletionTrigger.character('.'));
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("without a provider the list is empty, the details are null and the file is not parsed")
    void answersWithoutProvider() {
        final AtomicInteger parses = new AtomicInteger();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            parses.incrementAndGet();
            return HostTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        try (AnalysisHost host = AnalysisHost.builder(
                LanguageFeatures.builder("none").syntax(syntax).build()).build()) {
            change(host, "abc");

            assertThat(complete(host, 2)).isEqualTo(CompletionList.empty(2));
            assertThat(host.snapshot().resolveCompletion(file(host), "data", Cancellation.NONE)).isNull();
            assertThat(parses).hasValue(0);
        }
    }

    @Test
    @DisplayName("the caret may stand at every place of a text, also around line breaks and an emoji")
    void acceptsEveryCaret() {
        for (final String text : List.of("", "ab", "ab\n", "ab\r\ncd", "a\uD83D\uDE00b")) {
            try (AnalysisHost host = open(words(), text)) {
                for (int offset = 0; offset <= text.length(); offset++) {
                    final CompletionList list = complete(host, offset);

                    assertThat(list.range().start()).as("%s at %d", text, offset).isLessThanOrEqualTo(offset);
                    assertThat(list.range().end()).as("%s at %d", text, offset).isGreaterThanOrEqualTo(offset);
                    assertThat(list.items()).hasSize(1);
                }
                assertThatIllegalArgumentException().isThrownBy(() -> complete(host, text.length() + 1))
                        .withMessage("completion offset " + (text.length() + 1)
                                + " is outside text length " + text.length());
            }
        }
    }

    @Test
    @DisplayName("a list range beyond the text, over a line break or away from the caret fails the request")
    void validatesListRange() {
        assertListFailure("ab\r\ncd", 5, CompletionList.of(TextRange.of(4, 7), List.of()),
                "completion range [4, 7) must touch the caret 5 and stay on its line [4, 6)");
        assertListFailure("ab\r\ncd", 5, CompletionList.of(TextRange.of(2, 5), List.of()),
                "completion range [2, 5) must touch the caret 5 and stay on its line [4, 6)");
        assertListFailure("ab\r\ncd", 1, CompletionList.of(TextRange.of(0, 3), List.of()),
                "completion range [0, 3) must touch the caret 1 and stay on its line [0, 2)");
        assertListFailure("ab cd", 5, CompletionList.of(TextRange.of(0, 4), List.of()),
                "completion range [0, 4) must touch the caret 5 and stay on its line [0, 5)");
        assertListFailure("ab cd", 1, CompletionList.of(TextRange.of(2, 2), List.of()),
                "completion range [2, 2) must touch the caret 1 and stay on its line [0, 5)");
    }

    @Test
    @DisplayName("an own edit of an item follows the rule of the list range, and touching the caret is enough")
    void validatesItemRange() {
        final CompletionItem item = CompletionItem.of("x", CompletionKind.TEXT);
        final CompletionList valid = CompletionList.of(TextRange.of(3, 5), List.of(
                item.withEdit(new TextReplacement(TextRange.of(0, 3), "before")),
                item.withEdit(new TextReplacement(TextRange.of(3, 5), "after")),
                item.withEdit(new TextReplacement(TextRange.of(0, 5), "around"))));
        try (AnalysisHost host = open((context, offset, trigger) -> valid, "ab cd\nx")) {
            assertThat(complete(host, 3)).isEqualTo(valid);
        }

        assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(item,
                        item.withEdit(new TextReplacement(TextRange.of(3, 6), "y")))),
                "edit range of completion item 1 [3, 6) must touch the caret 3 and stay on its line [0, 5)");
        assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(
                        item.withEdit(new TextReplacement(TextRange.of(0, 2), "y")))),
                "edit range of completion item 0 [0, 2) must touch the caret 3 and stay on its line [0, 5)");
    }

    @Test
    @DisplayName("a null list, a null item and an exception are query failures labelled ide.completion")
    void labelsProviderFailures() {
        assertFailure((context, offset, trigger) -> null, NullPointerException.class, "completion provider result");
        assertFailure((context, offset, trigger) -> CompletionList.of(TextRange.of(0, 0),
                Arrays.asList(CompletionItem.of("a", CompletionKind.TEXT), null)), NullPointerException.class, null);
        assertFailure((context, offset, trigger) -> {
            throw new IllegalStateException("boom");
        }, IllegalStateException.class, "boom");
        assertFailure((context, offset, trigger) -> {
            throw CancelledException.shared();
        }, CancelledException.class, null);
    }

    @Test
    @DisplayName("500 items come back untouched, one more is narrowed, cut and incomplete")
    void boundary() {
        final List<CompletionItem> fits = numbered(500);
        final List<CompletionItem> tooMany = numbered(501);
        final AtomicReference<List<CompletionItem>> items = new AtomicReference<>(fits);
        try (AnalysisHost host = open((context, offset, trigger) ->
                CompletionList.of(TextRange.of(0, offset), items.get()), "zzz")) {
            final CompletionList untouched = complete(host, 3);
            assertThat(untouched.items()).as("no item matches zzz, yet none is dropped").isEqualTo(fits);
            assertThat(untouched.isIncomplete()).isFalse();

            items.set(tooMany);
            final CompletionList cut = complete(host, 0);
            assertThat(cut.items()).isEqualTo(tooMany.subList(0, 500));
            assertThat(cut.isIncomplete()).isTrue();

            final CompletionList narrowed = complete(host, 3);
            assertThat(narrowed.items()).isEmpty();
            assertThat(narrowed.isIncomplete()).as("something was left out").isTrue();
        }
    }

    @Test
    @DisplayName("the bound is configurable, and a provider's own incomplete mark is kept")
    void respectsConfiguredBound() {
        final CompletionProvider provider = (context, offset, trigger) ->
                CompletionList.of(TextRange.empty(offset), numbered(2)).withIncomplete(true);
        try (AnalysisHost host = AnalysisHost.builder(features(provider))
                .limits(IdeLimits.defaults().withMaxCompletionItems(1)).build()) {
            change(host, "a");
            assertThat(complete(host, 1).items()).isEqualTo(numbered(1));
        }
        try (AnalysisHost host = open(provider, "a")) {
            assertThat(complete(host, 1).items()).isEqualTo(numbered(2));
            assertThat(complete(host, 1).isIncomplete()).isTrue();
        }
    }

    @Test
    @DisplayName("the last of 2000 items is found while its name is typed")
    void findsItemBeyondBound() {
        final String wanted = "option1999";
        final CompletionProvider provider = (context, offset, trigger) ->
                CompletionList.of(TextRange.of(0, offset), numbered(2_000));
        try (AnalysisHost host = open(provider, wanted)) {
            final List<Integer> shownAt = new ArrayList<>();
            for (int typed = 0; typed <= wanted.length(); typed++) {
                final CompletionList list = complete(host, typed);
                assertThat(list.items()).hasSizeLessThanOrEqualTo(500);
                assertThat(list.isIncomplete()).isTrue();
                if (list.items().stream().anyMatch(item -> item.label().equals(wanted))) {
                    shownAt.add(typed);
                }
            }

            assertThat(shownAt).containsExactly(8, 9, 10);
            assertThat(complete(host, wanted.length()).items().getFirst().label()).isEqualTo(wanted);
        }
    }

    @Test
    @DisplayName("a short name behind more longer ones than the bound is first once it is typed, in any case")
    void findsShortNameBehindLongerOnes() {
        final List<CompletionItem> items = new ArrayList<>(IntStream.range(0, 600)
                .mapToObj(index -> item(String.format(Locale.ROOT, "port%03d", index))).toList());
        items.add(item("port"));
        items.add(item("PORT"));

        final List<String> typed = narrowed("port", items, 500);
        assertThat(typed).hasSize(500).startsWith("port", "PORT", "port000", "port001").endsWith("port497");
        assertThat(narrowed("Port", items, 1)).containsExactly("port");
        assertThat(narrowed("por", items, 500)).startsWith("port000").doesNotContain("port");
    }

    @Test
    @DisplayName("items that start with the typed text come first, then scattered matches, each in provider order")
    void narrowsInOrder() {
        final List<CompletionItem> items = new ArrayList<>(List.of(
                item("xaybz"), item("ABsolute"), item("nothing"), item("cab"), item("about"), item("ba")));
        items.addAll(Collections.nCopies(4, item("other")));

        assertThat(narrowed("ab", items, 9)).containsExactly("ABsolute", "about", "xaybz", "cab");
        assertThat(narrowed("ab", items, 3)).containsExactly("ABsolute", "about", "xaybz");
        assertThat(narrowed("ab", items, 1)).containsExactly("ABsolute");
    }

    @Test
    @DisplayName("narrowing compares without the default locale, so a dotless i of Turkish changes nothing")
    void ignoresDefaultLocale() {
        final Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertThat(narrowed("ti", List.of(item("x"), item("TITLE"), item("title")), 2))
                    .containsExactly("TITLE", "title");
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    @DisplayName("narrowing uses the filter text and, for an own edit, the text before the caret in its range")
    void narrowsByFilterTextAndOwnEdit() {
        final CompletionItem quoted = item("port").withFilterText("'port'")
                .withEdit(new TextReplacement(TextRange.of(0, 3), "'port'"));
        final CompletionProvider provider = (context, offset, trigger) -> CompletionList.of(TextRange.of(1, 3),
                List.of(item("other"), item("po-list"), quoted, item("port").withFilterText("x")));
        try (AnalysisHost host = AnalysisHost.builder(features(provider))
                .limits(IdeLimits.defaults().withMaxCompletionItems(3)).build()) {
            change(host, "'po");

            assertThat(complete(host, 3).items()).containsExactly(item("po-list"), quoted);
        }
    }

    @Test
    @DisplayName("text at the limit completes, one unit more gives an empty list without the provider")
    void respectsDocumentLimit() {
        final AtomicInteger calls = new AtomicInteger();
        final CompletionProvider provider = (context, offset, trigger) -> {
            calls.incrementAndGet();
            return CompletionList.of(TextRange.empty(offset), numbered(1));
        };
        try (AnalysisHost host = AnalysisHost.builder(features(provider))
                .limits(IdeLimits.defaults().withMaxDocumentLength(3)).build()) {
            change(host, "abc");
            assertThat(complete(host, 3).items()).hasSize(1);
            assertThat(calls).hasValue(1);

            change(host, "abcd");
            assertThat(complete(host, 4)).isEqualTo(CompletionList.empty(4));
            assertThat(calls).hasValue(1);

            final FilePosition position = position(host, 0);
            host.apply(WorkspaceChange.builder().removeOverlay(PATH).build());
            assertThat(host.snapshot().completion(position, CompletionTrigger.invoked(), Cancellation.NONE))
                    .isEqualTo(CompletionList.empty(0));
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    @DisplayName("null arguments and unknown files are rejected")
    void rejectsInvalidArguments() {
        try (AnalysisHost host = open(words(), "a")) {
            final Analysis analysis = host.snapshot();
            final FilePosition position = position(host, 0);
            final CompletionTrigger trigger = CompletionTrigger.invoked();

            assertThatNullPointerException().isThrownBy(
                    () -> analysis.completion(null, trigger, Cancellation.NONE)).withMessage("position");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.completion(position, null, Cancellation.NONE)).withMessage("trigger");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.completion(position, trigger, null)).withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.completion(
                    new FilePosition(new FileId(999), 0), trigger, Cancellation.NONE))
                    .withMessage("unknown file FileId[index=999]");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.resolveCompletion(null, "a", Cancellation.NONE)).withMessage("file");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.resolveCompletion(position.file(), null, Cancellation.NONE)).withMessage("data");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.resolveCompletion(position.file(), "a", null)).withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(
                    () -> analysis.resolveCompletion(new FileId(999), "a", Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("a caller can have items with broken additional edits left out and described")
    void leavesOutItemsWithBrokenEdits() {
        final CompletionItem item = CompletionItem.of("x", CompletionKind.TEXT);
        final CompletionItem kept = item.withAdditionalEdits(List.of(edit(0, 0)));
        final CompletionList list = CompletionList.of(TextRange.of(3, 5), List.of(
                item, item.withAdditionalEdits(List.of(edit(4, 4))), kept,
                item.withAdditionalEdits(List.of(edit(7, 8))), item)).withIncomplete(true);
        final List<String> leftOut = new ArrayList<>();
        try (AnalysisHost host = open((context, offset, trigger) -> list, "ab cd\nx")) {
            assertThat(host.snapshot().completion(
                    position(host, 3), CompletionTrigger.invoked(), Cancellation.NONE, leftOut::add))
                    .isEqualTo(CompletionList.of(TextRange.of(3, 5), List.of(item, kept, item)).withIncomplete(true));
        }
        assertThat(leftOut).containsExactly(
                "additional edit [4, 4) of completion item 1 collides with the range [3, 5) the item replaces",
                "additional edit [7, 8) of completion item 3 exceeds text length 7");
    }

    @Test
    @DisplayName("additional edits lie in the text and apart from the range the item replaces")
    void validatesAdditionalEdits() {
        final CompletionItem item = CompletionItem.of("x", CompletionKind.TEXT);
        final CompletionList valid = CompletionList.of(TextRange.of(3, 5), List.of(
                item.withAdditionalEdits(List.of(edit(0, 0), edit(1, 3), edit(5, 6), edit(7, 7))),
                item.withAdditionalEdits(List.of(edit(3, 3))),
                item.withEdit(edit(2, 3)).withAdditionalEdits(List.of(edit(3, 5)))));
        try (AnalysisHost host = open((context, offset, trigger) -> valid, "ab cd\nx")) {
            assertThat(complete(host, 3)).isEqualTo(valid);
        }

        assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(item,
                        item.withAdditionalEdits(List.of(edit(0, 1), edit(7, 8))))),
                "additional edit [7, 8) of completion item 1 exceeds text length 7");
        for (final TextReplacement edit : List.of(edit(2, 4), edit(4, 6), edit(4, 4), edit(5, 5))) {
            assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(
                            item.withAdditionalEdits(List.of(edit)))),
                    "additional edit [" + edit.range().start() + ", " + edit.range().end()
                            + ") of completion item 0 collides with the range [3, 5) the item replaces");
        }
        assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(
                        item.withEdit(edit(3, 3)).withAdditionalEdits(List.of(edit(3, 5))))),
                "additional edit [3, 5) of completion item 0 collides with the range [3, 3) the item replaces");
        assertListFailure("ab cd\nx", 3, CompletionList.of(TextRange.of(3, 5), List.of(
                        item.withEdit(edit(3, 3)).withAdditionalEdits(List.of(edit(3, 3))))),
                "additional edit [3, 3) of completion item 0 collides with the range [3, 3) the item replaces");
    }

    @Test
    @DisplayName("an additional edit never splits a line break or a surrogate pair, with the list or on resolve")
    void refusesSplittingEdits() {
        final String text = "h\r\n\uD83D\uDE00x";
        final CompletionItem item = CompletionItem.of("x", CompletionKind.TEXT);
        final CompletionList valid = CompletionList.of(TextRange.empty(0), List.of(
                item.withAdditionalEdits(List.of(edit(1, 1), edit(3, 5), edit(6, 6)))));
        try (AnalysisHost host = open((context, offset, trigger) -> valid, text)) {
            assertThat(complete(host, 0)).isEqualTo(valid);
        }

        for (final TextReplacement edit : List.of(
                edit(2, 2), edit(4, 4), edit(1, 2), edit(2, 3), edit(3, 4), edit(4, 5))) {
            final String place = "additional edit [" + edit.range().start() + ", " + edit.range().end() + ") of ";
            assertListFailure(text, 0, CompletionList.of(TextRange.empty(0), List.of(
                            item.withAdditionalEdits(List.of(edit)))),
                    place + "completion item 0 splits a surrogate pair or a line break");
            final CompletionDetails details = CompletionDetails.of().withAdditionalEdits(List.of(edit));
            try (AnalysisHost host = open(resolving((context, data) -> details), text)) {
                assertQueryFailure(() -> host.snapshot().resolveCompletion(file(host), "x", Cancellation.NONE),
                        FeatureOperations.COMPLETION_RESOLVE, "ide.completionResolve of mem:///caret.tiny",
                        cause -> assertThat(cause).isInstanceOf(IllegalArgumentException.class).hasMessage(
                                place + "the completion details splits a surrogate pair or a line break"));
            }
        }
    }

    @Test
    @DisplayName("an item that promises edits needs data, because only data makes it resolvable")
    void requiresDataForLazyEdits() {
        final CompletionItem item = CompletionItem.of("x", CompletionKind.TEXT).withLazyEdits(true);

        assertListFailure("a", 1, CompletionList.of(TextRange.of(0, 1), List.of(item.withData("k"), item)),
                "completion item 1 promises edits but has no data");
    }

    @Test
    @DisplayName("resolved edits may end at the end of the current text, and not behind it")
    void validatesResolvedEdits() {
        final CompletionDetails details = CompletionDetails.of().withAdditionalEdits(List.of(edit(0, 0), edit(1, 2)));
        try (AnalysisHost host = open(resolving((context, data) -> details), "ab")) {
            assertThat(host.snapshot().resolveCompletion(file(host), "x", Cancellation.NONE)).isEqualTo(details);

            change(host, "a");
            assertQueryFailure(() -> host.snapshot().resolveCompletion(file(host), "x", Cancellation.NONE),
                    FeatureOperations.COMPLETION_RESOLVE, "ide.completionResolve of mem:///caret.tiny",
                    cause -> assertThat(cause).isInstanceOf(IllegalArgumentException.class).hasMessage(
                            "additional edit [1, 2) of the completion details exceeds text length 1"));
        }
    }

    @Test
    @DisplayName("details are loaded by data from the current text, and an unknown symbol gives null")
    void resolvesDetails() {
        final CompletionProvider provider = resolving((context, data) ->
                context.text().asString().contains(data) ? CompletionDetails.of().withDetail("found " + data) : null);
        try (AnalysisHost host = open(provider, "a")) {
            final FileId file = file(host);
            assertThat(host.snapshot().resolveCompletion(file, "bcd", Cancellation.NONE)).isNull();

            change(host, "a bcd");
            assertThat(host.snapshot().resolveCompletion(file, "bcd", Cancellation.NONE))
                    .isEqualTo(CompletionDetails.of().withDetail("found bcd"));
        }
        try (AnalysisHost host = open(words(), "a")) {
            assertThat(host.snapshot().resolveCompletion(file(host), "x", Cancellation.NONE))
                    .as("the default loads nothing").isNull();
        }
    }

    @Test
    @DisplayName("a failure while loading details is labelled ide.completionResolve")
    void labelsResolveFailure() {
        final IllegalStateException failure = new IllegalStateException("boom");
        try (AnalysisHost host = open(resolving((context, data) -> {
            throw failure;
        }), "a")) {
            assertQueryFailure(() -> host.snapshot().resolveCompletion(file(host), "x", Cancellation.NONE),
                    FeatureOperations.COMPLETION_RESOLVE, "ide.completionResolve of mem:///caret.tiny",
                    cause -> assertThat(cause).isSameAs(failure));
        }
    }

    @Test
    @DisplayName("a kept context is dead after completing and after resolving, also when they threw")
    void closesContext() {
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        final AtomicReference<RuntimeException> failure = new AtomicReference<>();
        final CompletionProvider provider = new CompletionProvider() {
            /**
             * Offers nothing.
             *
             * @param context active context
             * @param offset caret offset
             * @param trigger trigger of the request
             * @return an empty list
             */
            @NotNull
            @Override
            public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                           @NotNull final CompletionTrigger trigger) {
                this.keep(context);
                return CompletionList.empty(offset);
            }

            /**
             * Keeps the context and loads nothing.
             *
             * @param context active context
             * @param data item data
             * @return {@code null}
             */
            @Nullable
            @Override
            public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                this.keep(context);
                return null;
            }

            /**
             * Keeps the context beyond the call and throws the prepared failure, if there is one.
             *
             * @param context active context
             */
            private void keep(@NotNull final FeatureContext context) {
                kept.set(context);
                final RuntimeException exception = failure.get();
                if (exception != null) {
                    throw exception;
                }
            }
        };
        try (AnalysisHost host = open(provider, "a")) {
            final FileId file = file(host);
            complete(host, 0);
            assertDead(kept);
            host.snapshot().resolveCompletion(file, "x", Cancellation.NONE);
            assertDead(kept);

            failure.set(new IllegalArgumentException("boom"));
            assertThatThrownBy(() -> complete(host, 0)).isInstanceOf(QueryFailedException.class);
            assertDead(kept);
            assertThatThrownBy(() -> host.snapshot().resolveCompletion(file, "x", Cancellation.NONE))
                    .isInstanceOf(QueryFailedException.class);
            assertDead(kept);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a completion inside a provider is rejected instead of blocking a waiting change")
    void rejectsNesting() {
        final CompletionProvider provider = (context, offset, trigger) -> {
            assertThatIllegalStateException().isThrownBy(() -> context.analysis().completion(
                    new FilePosition(context.file(), offset), trigger, Cancellation.NONE));
            assertThatIllegalStateException().isThrownBy(() -> context.analysis().resolveCompletion(
                    context.file(), "x", Cancellation.NONE));
            return CompletionList.empty(offset);
        };
        try (AnalysisHost host = open(provider, "a")) {
            assertThat(complete(host, 1)).isEqualTo(CompletionList.empty(1));
        }
    }

    @Test
    @DisplayName("a cancelled request ends with reason REQUESTED, and the next one is answered")
    void mapsRequestedCancellation() {
        final AtomicReference<CancellationSource> source = new AtomicReference<>();
        final CompletionProvider provider = (context, offset, trigger) -> {
            final CancellationSource current = source.getAndSet(null);
            if (current != null) {
                current.cancel();
                context.cancellation().checkCancelled();
            }
            return CompletionList.of(TextRange.empty(offset), numbered(1));
        };
        try (AnalysisHost host = open(provider, "a"); CancellationSource requested = CancellationSource.create()) {
            source.set(requested);
            assertCancelled(CancelReason.REQUESTED, () -> host.snapshot().completion(
                    position(host, 0), CompletionTrigger.invoked(), requested.token()));
            assertThat(complete(host, 0).items()).hasSize(1);
        }
    }

    @Test
    @DisplayName("a provider that swallows the cancellation does not get a long list through")
    void pollsAfterProvider() {
        try (CancellationSource requested = CancellationSource.create();
             AnalysisHost host = open((context, offset, trigger) -> {
                 requested.cancel();
                 return CompletionList.of(TextRange.empty(offset), numbered(501));
             }, "a")) {
            assertCancelled(CancelReason.REQUESTED, () -> host.snapshot().completion(
                    position(host, 0), CompletionTrigger.invoked(), requested.token()));
        }
    }

    @Test
    @DisplayName("a change ends a running completion with reason NEW_REVISION, and closing with CLOSED")
    void mapsInterruption() throws Exception {
        assertEndedFromOutside(CancelReason.NEW_REVISION, host -> {
            change(host, "b");
            assertThat(complete(host, 0).items()).as("a second completion").hasSize(1);
        });
        assertEndedFromOutside(CancelReason.CLOSED, AnalysisHost::close);
    }

    @Test
    @DisplayName("two completions run at the same time on one analysis")
    void runsInParallel() throws Exception {
        final CountDownLatch bothInside = new CountDownLatch(2);
        final CompletionProvider provider = (context, offset, trigger) -> {
            bothInside.countDown();
            await(bothInside);
            return CompletionList.empty(offset);
        };
        try (AnalysisHost host = open(provider, "ab");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(host);
            final Future<CompletionList> first = executor.submit(() -> analysis.completion(
                    new FilePosition(file, 0), CompletionTrigger.invoked(), Cancellation.NONE));
            final Future<CompletionList> second = executor.submit(() -> analysis.completion(
                    new FilePosition(file, 2), CompletionTrigger.invoked(), Cancellation.NONE));

            assertThat(first.get(60, TimeUnit.SECONDS)).isEqualTo(CompletionList.empty(0));
            assertThat(second.get(60, TimeUnit.SECONDS)).isEqualTo(CompletionList.empty(2));
        }
    }

    /**
     * Loads the details of an item in a test provider.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Resolver {

        /**
         * Loads details.
         *
         * @param context active context
         * @param data item data
         * @return the details, or {@code null}
         */
        @Nullable
        CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data);
    }

    /**
     * Creates a provider without proposals that loads details with the given code.
     *
     * @param resolver the code that loads details
     * @return a new provider
     */
    @NotNull
    private static CompletionProvider resolving(@NotNull final Resolver resolver) {
        return new CompletionProvider() {
            /**
             * Offers nothing.
             *
             * @param context active context
             * @param offset caret offset
             * @param trigger trigger of the request
             * @return an empty list
             */
            @NotNull
            @Override
            public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                           @NotNull final CompletionTrigger trigger) {
                return CompletionList.empty(offset);
            }

            /**
             * Loads details with the given code.
             *
             * @param context active context
             * @param data item data
             * @return the details, or {@code null}
             */
            @Nullable
            @Override
            public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                return resolver.resolve(context, data);
            }
        };
    }

    /**
     * Creates a provider that offers one name for the word around the caret.
     *
     * @return a new provider
     */
    @NotNull
    private static CompletionProvider words() {
        return (context, offset, trigger) -> CompletionList.of(
                CompletionList.wordRange(context.text(), offset, Character::isJavaIdentifierPart), numbered(1));
    }

    /**
     * Creates items named {@code option0000}, {@code option0001} and so on.
     *
     * @param count number of items
     * @return the items in ascending order
     */
    @NotNull
    private static List<CompletionItem> numbered(final int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> item(String.format(Locale.ROOT, "option%04d", index)))
                .toList();
    }

    /**
     * Creates a plain item.
     *
     * @param label the label
     * @return a new item
     */
    @NotNull
    private static CompletionItem item(@NotNull final String label) {
        return CompletionItem.of(label, CompletionKind.TEXT);
    }

    /**
     * Narrows items to a typed text by a request with a small bound.
     *
     * @param typed the whole text, with the caret at its end
     * @param items the items of the provider
     * @param maximum the bound, smaller than the number of items
     * @return the labels that are left
     */
    @NotNull
    private static List<String> narrowed(@NotNull final String typed, @NotNull final List<CompletionItem> items,
                                         final int maximum) {
        assertThat(items).hasSizeGreaterThan(maximum);
        final CompletionProvider provider = (context, offset, trigger) ->
                CompletionList.of(TextRange.of(0, offset), items);
        try (AnalysisHost host = AnalysisHost.builder(features(provider))
                .limits(IdeLimits.defaults().withMaxCompletionItems(maximum)).build()) {
            change(host, typed);
            final CompletionList list = complete(host, typed.length());
            assertThat(list.isIncomplete()).isTrue();
            return list.items().stream().map(CompletionItem::label).toList();
        }
    }

    /**
     * Registers one completion provider for the tiny language.
     *
     * @param provider the provider
     * @return new features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final CompletionProvider provider) {
        return LanguageFeatures.builder("completion").syntax(HostTestLanguage.SYNTAX).completion(provider).build();
    }

    /**
     * Opens a host with default limits and one overlay.
     *
     * @param provider the provider
     * @param text the overlay text
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost open(@NotNull final CompletionProvider provider, @NotNull final String text) {
        final AnalysisHost host = AnalysisHost.builder(features(provider)).build();
        change(host, text);
        return host;
    }

    /**
     * Replaces the overlay text.
     *
     * @param host the open host
     * @param text the new text
     */
    private static void change(@NotNull final AnalysisHost host, @NotNull final String text) {
        host.apply(WorkspaceChange.builder().setOverlay(PATH, text, List.of()).build());
    }

    /**
     * Returns the id of the test file.
     *
     * @param host the open host
     * @return the file id
     */
    @NotNull
    private static FileId file(@NotNull final AnalysisHost host) {
        return Objects.requireNonNull(host.snapshot().fileId(PATH));
    }

    /**
     * Creates a caret position in the test file.
     *
     * @param host the open host
     * @param offset the caret offset
     * @return the position
     */
    @NotNull
    private static FilePosition position(@NotNull final AnalysisHost host, final int offset) {
        return new FilePosition(file(host), offset);
    }

    /**
     * Requests completion in the current revision.
     *
     * @param host the open host
     * @param offset the caret offset
     * @return the list
     */
    @NotNull
    private static CompletionList complete(@NotNull final AnalysisHost host, final int offset) {
        return host.snapshot().completion(position(host, offset), CompletionTrigger.invoked(), Cancellation.NONE);
    }

    /**
     * Requires a kept context to be closed and forgets it.
     *
     * @param kept the kept context
     */
    private static void assertDead(@NotNull final AtomicReference<FeatureContext> kept) {
        final FeatureContext context = Objects.requireNonNull(kept.getAndSet(null));
        assertThatIllegalStateException().isThrownBy(context::text)
                .withMessage("the feature context is no longer active");
    }

    /**
     * Creates an edit with a fixed text.
     *
     * @param start start of the replaced range
     * @param end end of the replaced range
     * @return the edit
     */
    @NotNull
    private static TextReplacement edit(final int start, final int end) {
        return new TextReplacement(TextRange.of(start, end), "e");
    }

    /**
     * Requires a returned list to fail the request.
     *
     * @param text the overlay text
     * @param caret the caret offset
     * @param list the list the provider returns
     * @param message the expected message
     */
    private static void assertListFailure(@NotNull final String text, final int caret,
                                          @NotNull final CompletionList list, @NotNull final String message) {
        try (AnalysisHost host = open((context, offset, trigger) -> list, text)) {
            assertQueryFailure(() -> complete(host, caret), FeatureOperations.COMPLETION,
                    "ide.completion of mem:///caret.tiny",
                    cause -> assertThat(cause).isInstanceOf(IllegalArgumentException.class).hasMessage(message));
        }
    }

    /**
     * Requires a provider to fail the request.
     *
     * @param provider the provider
     * @param type the expected cause type
     * @param message the expected cause message, or {@code null} for any
     */
    private static void assertFailure(@NotNull final CompletionProvider provider,
                                      @NotNull final Class<? extends Throwable> type,
                                      @Nullable final String message) {
        try (AnalysisHost host = open(provider, "a")) {
            assertQueryFailure(() -> complete(host, 0), FeatureOperations.COMPLETION,
                    "ide.completion of mem:///caret.tiny", cause -> {
                        assertThat(cause).isInstanceOf(type);
                        if (message != null) {
                            assertThat(cause).hasMessage(message);
                        }
                    });
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires a request to end as a query failure with one frame.
     *
     * @param request the request
     * @param operation the expected operation
     * @param description the expected frame text
     * @param cause checks the cause
     */
    private static void assertQueryFailure(@NotNull final Runnable request, @NotNull final QueryDef<?, ?> operation,
                                           @NotNull final String description,
                                           @NotNull final Consumer<Throwable> cause) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(QueryFailedException.class, exception -> {
            assertThat(exception.failedFrame().query()).isSameAs(operation);
            assertThat(exception.failedFrame().description()).isEqualTo(description);
            cause.accept(exception.getCause());
        });
    }

    /**
     * Requires a request to end as cancelled.
     *
     * @param reason the expected reason
     * @param request the request
     */
    private static void assertCancelled(@NotNull final CancelReason reason, @NotNull final Runnable request) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(QueryCancelledException.class,
                exception -> assertThat(exception.reason()).isSameAs(reason));
    }

    /**
     * Requires a provider that polls its context to end when another thread changes or closes the host.
     *
     * @param reason the expected cancellation reason
     * @param interruption the call of the other thread; it has to return once the provider has ended
     * @throws Exception if waiting is interrupted or times out
     */
    private static void assertEndedFromOutside(@NotNull final CancelReason reason,
                                               @NotNull final Consumer<AnalysisHost> interruption) throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CompletionProvider provider = (context, offset, trigger) -> {
            if (context.text().asString().equals("a")) {
                entered.countDown();
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                while (System.nanoTime() < deadline) {
                    context.cancellation().checkCancelled();
                    LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                }
                throw new AssertionError("cancellation was not observed within 30 seconds");
            }
            return CompletionList.of(TextRange.empty(offset), numbered(1));
        };
        try (AnalysisHost host = open(provider, "a");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<CompletionList> reader = executor.submit(() -> complete(host, 0));
            await(entered);
            final Future<?> other = executor.submit(() -> interruption.accept(host));

            assertThatThrownBy(() -> reader.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(reason));
            other.get(60, TimeUnit.SECONDS);
        }
    }

    /**
     * Waits for a latch with a bound.
     *
     * @param latch the latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).as("the other side arrived within 30 seconds").isTrue();
        } catch (final InterruptedException exception) {
            throw new AssertionError(exception);
        }
    }
}
