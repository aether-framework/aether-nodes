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
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.splatgames.aether.nodes.ide.CodeActionFixture.MAIN;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.OTHER;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.apply;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.file;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the check before a rename and the rename: complete edits, refusals, failures, bounds and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisRenameTest {

    /**
     * Third file, which the host knows and which has no text.
     */
    @NotNull
    private static final VfsPath GONE = VfsPath.of("mem:///gone.tiny");

    @Test
    @DisplayName("a caret before, at the ends of and inside a name finds it, one behind a space or in no text does not")
    void caret() {
        try (AnalysisHost host = open(new Words(), " ab  c")) {
            assertThat(prepare(host, 0)).isNull();
            assertThat(prepare(host, 1)).isEqualTo(RenameTarget.of(TextRange.of(1, 3)).withPlaceholder("ab"));
            assertThat(prepare(host, 2)).isEqualTo(RenameTarget.of(TextRange.of(1, 3)).withPlaceholder("ab"));
            assertThat(prepare(host, 3)).isEqualTo(RenameTarget.of(TextRange.of(1, 3)).withPlaceholder("ab"));
            assertThat(prepare(host, 4)).isNull();
            assertThat(prepare(host, 6)).isEqualTo(RenameTarget.of(TextRange.of(5, 6)).withPlaceholder("c"));
            set(host, MAIN, "ab");
            assertThat(prepare(host, 0)).isEqualTo(RenameTarget.of(TextRange.of(0, 2)).withPlaceholder("ab"));
            set(host, MAIN, "");
            assertThat(prepare(host, 0)).isNull();
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("there is nothing to rename here"));
        }
    }

    @Test
    @DisplayName("every step that ends a rename early says why and does not ask the provider for edits")
    void refusesEarly() {
        final Words words = new Words();
        try (AnalysisHost host = open(words, "ab max +")) {
            assertThat(rename(host, 8, "x")).isEqualTo(refusal("there is nothing to rename here"));
            assertThat(prepare(host, 3)).isEqualTo(refusal("`max` is built in"));
            assertThat(rename(host, 3, "")).as("the name does not matter then").isEqualTo(refusal("`max` is built in"));
            assertThat(rename(host, 0, "")).isEqualTo(refusal("the new name is empty"));
            assertThat(rename(host, 0, "x".repeat(1_025)))
                    .isEqualTo(refusal("the new name is longer than 1024 characters"));
            for (final String broken : List.of("a\nb", "\r", "a\tb", "\u0000", "a\u0085", "a\u2028", "a\u2029")) {
                assertThat(rename(host, 0, broken)).isEqualTo(refusal("the new name contains a control character"));
            }
            final RenameResult unchanged = rename(host, 0, "ab");
            assertThat(((RenameResult.Edits) unchanged).edit().isEmpty()).isTrue();
            assertThat(words.renames).hasValue(0);
            assertThat(words.checks).hasValue(13);

            assertThat(applied(host, rename(host, 0, "x".repeat(1_024)), MAIN)).isEqualTo("x".repeat(1_024) + " max +");
            assertThat(rename(host, 0, "max")).isEqualTo(
                    refusal("the name `max` is already used").withPlace(place(host, MAIN, 3, 6)));
            assertThat(words.renames).hasValue(2);
            assertThat(words.checks).hasValue(15);
        }
    }

    @Test
    @DisplayName("without a provider there is no target and nothing to rename")
    void answersWithoutProvider() {
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            set(host, MAIN, "ab");
            assertThat(host.features().supports(LanguageFeatures.Feature.RENAME)).isFalse();
            assertThat(prepare(host, 0)).isNull();
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("there is nothing to rename here"));
            assertThatIllegalArgumentException().isThrownBy(() -> rename(host, 3, "x"));
        }
    }

    @Test
    @DisplayName("a file without text or above the document limit has nothing to rename and no provider call")
    void ignoresUnusableTexts() {
        final Words words = new Words();
        try (AnalysisHost host = AnalysisHost.builder(features(words))
                .limits(IdeLimits.defaults().withMaxDocumentLength(3)).build()) {
            set(host, MAIN, "abcd");
            assertThat(prepare(host, 0)).isNull();
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("there is nothing to rename here"));
            host.apply(WorkspaceChange.builder().removeOverlay(MAIN).build());
            assertThat(prepare(host, 0)).isNull();
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("there is nothing to rename here"));
            assertThat(words.checks).hasValue(0);
            set(host, MAIN, "abc");
            assertThat(prepare(host, 0)).isNotNull();
        }
    }

    @Test
    @DisplayName("the edit names every file in the order of the provider, and the name changes in all of them")
    void files() {
        final VfsPath third = VfsPath.of("mem:///third.tiny");
        try (AnalysisHost host = open(new Words(), "ab c ab")) {
            set(host, OTHER, "x+ab");
            set(host, third, "nothing");
            final RenameResult result = rename(host, 5, "\uD83D\uDE00");

            assertThat(((RenameResult.Edits) result).edit().files())
                    .containsExactly(file(host.snapshot(), MAIN), file(host.snapshot(), OTHER));
            assertThat(applied(host, result, MAIN)).isEqualTo("\uD83D\uDE00 c \uD83D\uDE00");
            assertThat(applied(host, result, OTHER)).isEqualTo("x+\uD83D\uDE00");
            assertThat(applied(host, result, third)).isEqualTo("nothing");
        }
    }

    @Test
    @DisplayName("a conflict in another file refuses the rename as a whole and names the place")
    void refusesConflictInOtherFile() {
        try (AnalysisHost host = open(new Words(), "ab")) {
            set(host, OTHER, "ab taken");
            assertThat(rename(host, 0, "taken")).isEqualTo(
                    refusal("the name `taken` is already used").withPlace(place(host, OTHER, 3, 8)));
        }
    }

    @Test
    @DisplayName("a quoted name is edited without its quotes, may become blank, and stays when it is the same")
    void placeholder() {
        final AtomicReference<String> asked = new AtomicReference<>();
        final RenameProvider quoted = provider(
                (context, offset) -> RenameTarget.of(TextRange.of(0, 5)).withPlaceholder("a b"),
                (context, target, name) -> {
                    asked.set(name);
                    return edit(context.file(), 0, 5, '"' + name + '"');
                });
        try (AnalysisHost host = open(quoted, "\"a\tb\"")) {
            assertThat(prepare(host, 2)).isEqualTo(RenameTarget.of(TextRange.of(0, 5)).withPlaceholder("a b"));
            assertThat(((RenameResult.Edits) rename(host, 2, "a b")).edit().isEmpty()).isTrue();
            assertThat(asked).hasNullValue();
            assertThat(applied(host, rename(host, 2, "  "), MAIN)).isEqualTo("\"  \"");
            assertThat(asked).hasValue("  ");
        }
    }

    @Test
    @DisplayName("the rename gets the target of the check, with the text of its range as the old name")
    void passesTarget() {
        final AtomicReference<RenameTarget> given = new AtomicReference<>();
        final RenameProvider provider = provider(
                (context, offset) -> RenameTarget.of(TextRange.of(2, 5)),
                (context, target, name) -> {
                    given.set(target);
                    return edit(context.file(), target.range().start(), target.range().end(), name);
                });
        try (AnalysisHost host = open(provider, "a max")) {
            assertThat(applied(host, rename(host, 3, "min"), MAIN)).isEqualTo("a min");
            assertThat(given).hasValue(RenameTarget.of(TextRange.of(2, 5)).withPlaceholder("max"));
        }
    }

    @Test
    @DisplayName("the notice of a rename reaches the caller")
    void keepsNotice() {
        final RenameProvider provider = provider(
                (context, offset) -> RenameTarget.of(TextRange.of(0, 3)),
                (context, target, name) -> edit(context.file(), 0, 3, name).withNotice("look at the code"));
        try (AnalysisHost host = open(provider, "max")) {
            assertThat(rename(host, 0, "min")).isInstanceOfSatisfying(RenameResult.Edits.class, edits ->
                    assertThat(edits.notice()).isEqualTo("look at the code"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", ""})
    @DisplayName("a quoted name that is blank or empty already can be renamed")
    void blankPlaceholder(@NotNull final String name) {
        final int end = name.length() + 2;
        final RenameProvider quoted = provider(
                (context, offset) -> RenameTarget.of(TextRange.of(0, end)).withPlaceholder(name),
                (context, target, newName) -> edit(context.file(), 0, end, '"' + newName + '"'));
        try (AnalysisHost host = open(quoted, '"' + name + '"')) {
            assertThat(((RenameTarget) prepare(host, 1)).placeholder()).isEqualTo(name);
            assertThat(applied(host, rename(host, 1, "a"), MAIN)).isEqualTo("\"a\"");
        }
    }

    @Test
    @DisplayName("as many edits as the limit pass, one more is a refusal without any edit")
    void bound() {
        final RenameProvider everyCharacter = provider(
                (context, offset) -> RenameTarget.of(TextRange.of(0, 1)),
                (context, target, name) -> {
                    final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
                    for (final FileId file : context.analysis().openFiles()) {
                        final int length = Objects.requireNonNull(context.syntax(file)).text().length();
                        for (int at = 0; at < length; at++) {
                            edit.replace(file, TextRange.of(at, at + 1), name);
                        }
                    }
                    return RenameResult.of(edit.build());
                });
        try (AnalysisHost host = open(everyCharacter, "a".repeat(9_000))) {
            assertThat(host.snapshot().limits().maxRenameEdits()).isEqualTo(10_000);
            set(host, OTHER, "b".repeat(1_000));
            assertThat(applied(host, rename(host, 0, "x"), OTHER)).isEqualTo("x".repeat(1_000));
            set(host, OTHER, "b".repeat(1_001));
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("this name is used at more than 10000 places"));
        }
        try (AnalysisHost host = AnalysisHost.builder(features(everyCharacter))
                .limits(IdeLimits.defaults().withMaxRenameEdits(1)).build()) {
            set(host, MAIN, "a");
            assertThat(applied(host, rename(host, 0, "x"), MAIN)).isEqualTo("x");
            set(host, MAIN, "aa");
            assertThat(rename(host, 0, "x")).isEqualTo(refusal("this name is used at more than 1 place"));
        }
    }

    @Test
    @DisplayName("a target or a place that does not fit is a failure of the provider in both requests")
    void contractOfCheck() {
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(0, 0)),
                "the range of a rename target is not empty, but it is at 0");
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(0, 9)),
                "rename target [0, 9) ends beyond text length 7 of mem:///main.tiny");
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(2, 4)),
                "rename target [2, 4) covers more than one line");
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(5, 7)),
                "rename target [5, 7) does not touch the caret at 2");
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(0, 1)),
                "rename target [0, 1) does not touch the caret at 2");
        assertCheckFails((context, offset) -> RenameTarget.of(TextRange.of(0, 2)).withPlaceholder("a\nb"),
                "the placeholder of a rename target is one line without control characters, found one at 1");
        assertCheckFails((context, offset) -> refusal("no").withPlace(place(context, MAIN, 6, 8)),
                "rename conflict [6, 8) ends beyond text length 7 of mem:///main.tiny");
        assertCheckFails((context, offset) -> refusal("no").withPlace(place(context, GONE, 0, 1)),
                "rename conflict file mem:///gone.tiny has no text");
        assertCheckFails((context, offset) -> {
            throw new IllegalStateException("boom");
        }, "boom");
        assertCheckFails((context, offset) -> {
            throw CancelledException.shared();
        }, "operation cancelled");
    }

    @Test
    @DisplayName("an edit that is missing, empty or does not fit its file is a failure of the provider")
    void contractOfRename() {
        assertRenameFails((context, target, name) -> null, "rename provider result");
        assertRenameFails((context, target, name) -> RenameResult.of(WorkspaceEdit.builder().build()),
                "the rename provider returned an edit without changes");
        assertRenameFails((context, target, name) -> edit(context.file(), 6, 8, name),
                "rename edit [6, 8) ends beyond text length 7 of mem:///main.tiny");
        assertRenameFails((context, target, name) -> edit(new FileId(4_711), 0, 1, name),
                "rename edit names unknown file FileId[index=4711]");
        assertRenameFails((context, target, name) -> edit(file(context.analysis(), GONE), 0, 1, name),
                "rename edit file mem:///gone.tiny has no text");
        assertRenameFails((context, target, name) -> RenameResult.of(WorkspaceEdit.builder()
                        .replace(context.file(), TextRange.of(0, 2), name)
                        .replace(context.file(), TextRange.of(1, 2), name).build()),
                "the edit of [1, 2) in file 0 conflicts with another one of that file");
        assertRenameFails((context, target, name) -> refusal("no").withPlace(place(context, MAIN, 6, 8)),
                "rename conflict [6, 8) ends beyond text length 7 of mem:///main.tiny");
        assertRenameFails((context, target, name) -> {
            throw new IllegalStateException("boom");
        }, "boom");
    }

    @Test
    @DisplayName("applying the edit gives the text that was generated with the new name, in 1,000 workspaces")
    void replacesExactlyTheOccurrences() {
        final Random random = new Random(20_261_222L);
        final List<String> gaps = List.of(" ", "+", "\r\n", "\n", " key2 ", " keys ", "\uD83D\uDE00", " Key+", "!");
        try (AnalysisHost host = AnalysisHost.builder(features(new Words())).build()) {
            for (int round = 0; round < 1_000; round++) {
                final int count = 1 + random.nextInt(5);
                final List<List<String>> workspace = new ArrayList<>();
                final WorkspaceChange.Builder change = WorkspaceChange.builder();
                for (int index = 0; index < 5; index++) {
                    final int names = index == 0 ? 1 + random.nextInt(8) : random.nextInt(8);
                    final List<String> pieces = new ArrayList<>();
                    for (int piece = 0; piece <= names; piece++) {
                        pieces.add(gaps.get(random.nextInt(gaps.size())));
                    }
                    workspace.add(pieces);
                    if (index < count) {
                        change.setOverlay(path(index), String.join("key", pieces), List.of());
                    } else {
                        change.removeOverlay(path(index));
                    }
                }
                host.apply(change.build());
                final Analysis analysis = host.snapshot();
                final int caret = workspace.getFirst().getFirst().length() + random.nextInt(4);

                final WorkspaceEdit edit = ((RenameResult.Edits) analysis.rename(
                        new FilePosition(file(analysis, path(0)), caret), "name" + round, Cancellation.NONE)).edit();

                for (int index = 0; index < count; index++) {
                    final String text = String.join("key", workspace.get(index));
                    assertThat(apply(text, edit.edits(file(analysis, path(index)))))
                            .as("round %d, file %d", round, index)
                            .isEqualTo(String.join("name" + round, workspace.get(index)));
                }
            }
        }
    }

    @Test
    @DisplayName("null arguments, unknown files and a caret beyond the text are rejected before anything runs")
    void rejectsInvalidRequests() {
        final Words words = new Words();
        try (AnalysisHost host = open(words, "ab")) {
            final Analysis analysis = host.snapshot();
            final FilePosition position = new FilePosition(file(analysis, MAIN), 0);
            final FilePosition beyond = new FilePosition(file(analysis, MAIN), 3);
            final FilePosition unknown = new FilePosition(new FileId(99), 0);

            assertThatNullPointerException().isThrownBy(() -> analysis.prepareRename(null, Cancellation.NONE))
                    .withMessage("position");
            assertThatNullPointerException().isThrownBy(() -> analysis.prepareRename(position, null))
                    .withMessage("cancellation");
            assertThatNullPointerException().isThrownBy(() -> analysis.rename(null, "a", Cancellation.NONE))
                    .withMessage("position");
            assertThatNullPointerException().isThrownBy(() -> analysis.rename(position, null, Cancellation.NONE))
                    .withMessage("newName");
            assertThatNullPointerException().isThrownBy(() -> analysis.rename(position, "a", null))
                    .withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.prepareRename(beyond, Cancellation.NONE))
                    .withMessage("rename offset 3 is outside text length 2");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.rename(beyond, "a", Cancellation.NONE))
                    .withMessage("rename offset 3 is outside text length 2");
            assertThatIllegalArgumentException().isThrownBy(
                    () -> analysis.prepareRename(unknown, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.rename(unknown, "a", Cancellation.NONE));
            assertThat(words.checks).hasValue(0);
        }
    }

    @Test
    @DisplayName("both calls of a rename share one context, which is dead afterwards, and may not start a computation")
    void confinesContext() {
        final List<FeatureContext> contexts = new ArrayList<>();
        final RenameProvider nested = provider((context, offset) -> {
            contexts.add(context);
            assertThatIllegalStateException().isThrownBy(() -> context.analysis().prepareRename(
                    new FilePosition(context.file(), 0), Cancellation.NONE));
            return RenameTarget.of(TextRange.of(0, 2));
        }, (context, target, name) -> {
            contexts.add(context);
            assertThatIllegalStateException().isThrownBy(() -> context.analysis().rename(
                    new FilePosition(context.file(), 0), "a", Cancellation.NONE));
            return edit(context.file(), 0, 2, name);
        });
        try (AnalysisHost host = open(nested, "ab")) {
            assertThat(applied(host, rename(host, 0, "x"), MAIN)).isEqualTo("x");

            assertThat(contexts).hasSize(2);
            assertThat(contexts.getFirst()).isSameAs(contexts.getLast());
            assertThatIllegalStateException().isThrownBy(() -> contexts.getFirst().text());
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a cancelled request, a change and the end of the host end the check and the rename with their reason")
    void cancellation() throws Exception {
        for (final boolean inCheck : new boolean[] {true, false}) {
            try (CancellationSource source = CancellationSource.create()) {
                assertEnded(inCheck, CancelReason.REQUESTED, source, host -> source.cancel());
            }
            assertEnded(inCheck, CancelReason.NEW_REVISION, null, host -> set(host, MAIN, "b"));
            assertEnded(inCheck, CancelReason.CLOSED, null, AnalysisHost::close);
        }
    }

    @Test
    @DisplayName("two renames run at the same time on one analysis")
    void runsInParallel() throws Exception {
        final CountDownLatch bothInside = new CountDownLatch(2);
        final RenameProvider meeting = provider((context, offset) -> {
            bothInside.countDown();
            try {
                assertThat(bothInside.await(30, TimeUnit.SECONDS)).as("both providers run").isTrue();
            } catch (final InterruptedException exception) {
                throw new AssertionError(exception);
            }
            return RenameTarget.of(TextRange.of(0, 2));
        }, (context, target, name) -> edit(context.file(), 0, 2, name));
        try (AnalysisHost host = open(meeting, "ab");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<RenameResult> first = executor.submit(() -> rename(host, 0, "first"));
            final Future<RenameResult> second = executor.submit(() -> rename(host, 0, "second"));

            assertThat(applied(host, first.get(50, TimeUnit.SECONDS), MAIN)).isEqualTo("first");
            assertThat(applied(host, second.get(50, TimeUnit.SECONDS), MAIN)).isEqualTo("second");
        }
    }

    /**
     * Requires the check to fail in both requests, with the caret at 2 in {@code "ab\ncdef"}.
     *
     * @param check the check of the provider
     * @param message the message of the cause
     */
    private static void assertCheckFails(@NotNull final Check check, @NotNull final String message) {
        final RenameProvider provider = provider(check, (context, target, name) -> {
            throw new AssertionError("not reached");
        });
        try (AnalysisHost host = openWithGoneFile(provider)) {
            assertFails(() -> prepare(host, 2), "ide.prepareRename of mem:///main.tiny", message);
            assertFails(() -> rename(host, 2, "x"), "ide.rename of mem:///main.tiny", message);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires the rename to fail and the next one with a good name to work.
     *
     * @param change the rename of the provider for the name {@code bad}
     * @param message the message of the cause
     */
    private static void assertRenameFails(@NotNull final Change change, @NotNull final String message) {
        final RenameProvider provider = provider((context, offset) -> RenameTarget.of(TextRange.of(0, 2)),
                (context, target, name) -> name.equals("bad")
                        ? change.rename(context, target, name) : edit(context.file(), 0, 2, name));
        try (AnalysisHost host = openWithGoneFile(provider)) {
            assertFails(() -> rename(host, 2, "bad"), "ide.rename of mem:///main.tiny", message);
            assertThat(applied(host, rename(host, 2, "good"), MAIN)).isEqualTo("good\ncdef");
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires a request to fail with one frame and cause.
     *
     * @param request the failing request
     * @param frame the description of the failed frame
     * @param message the message of the cause
     */
    private static void assertFails(@NotNull final Runnable request, @NotNull final String frame,
                                    @NotNull final String message) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(QueryFailedException.class, failure -> {
            assertThat(failure.failedFrame().description()).isEqualTo(frame);
            assertThat(failure.getCause()).hasMessage(message);
        });
    }

    /**
     * Requires a provider that polls its context to end when another thread interferes.
     *
     * @param inCheck whether the check waits, otherwise the rename does
     * @param reason the expected cancellation reason
     * @param source the cancellation of the request, or {@code null} for none
     * @param interruption the call of the other thread; it has to return once the provider has ended
     * @throws Exception if waiting is interrupted or times out
     */
    private static void assertEnded(final boolean inCheck, @NotNull final CancelReason reason,
                                    @Nullable final CancellationSource source,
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
        final RenameProvider provider = provider((context, offset) -> {
            if (inCheck) {
                waiting.accept(context);
            }
            return RenameTarget.of(TextRange.of(0, 2));
        }, (context, target, name) -> {
            waiting.accept(context);
            return edit(context.file(), 0, 2, name);
        });
        try (AnalysisHost host = open(provider, "ab");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Analysis analysis = host.snapshot();
            final FilePosition position = new FilePosition(file(analysis, MAIN), 0);
            final Future<RenameResult> reader = executor.submit(() -> analysis.rename(
                    position, "x", source == null ? Cancellation.NONE : source.token()));
            assertThat(entered.await(20, TimeUnit.SECONDS)).as("the provider started").isTrue();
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
     * Creates features with one rename provider.
     *
     * @param provider the provider
     * @return the features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final RenameProvider provider) {
        return LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX).rename(provider).build();
    }

    /**
     * Opens a host whose main file has a text.
     *
     * @param provider the rename provider
     * @param text the text of the main file
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost open(@NotNull final RenameProvider provider, @NotNull final String text) {
        final AnalysisHost host = AnalysisHost.builder(features(provider)).build();
        set(host, MAIN, text);
        return host;
    }

    /**
     * Opens a host with the text {@code "ab\ncdef"} and a file that lost its text.
     *
     * @param provider the rename provider
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost openWithGoneFile(@NotNull final RenameProvider provider) {
        final AnalysisHost host = open(provider, "ab\ncdef");
        set(host, GONE, "gone");
        host.apply(WorkspaceChange.builder().removeOverlay(GONE).build());
        return host;
    }

    /**
     * Checks the name at an offset of the main file.
     *
     * @param host the host to ask
     * @param offset the caret
     * @return the answer
     */
    @Nullable
    private static RenamePreparation prepare(@NotNull final AnalysisHost host, final int offset) {
        final Analysis analysis = host.snapshot();
        return analysis.prepareRename(new FilePosition(file(analysis, MAIN), offset), Cancellation.NONE);
    }

    /**
     * Renames at an offset of the main file.
     *
     * @param host the host to ask
     * @param target the name to replace
     * @param newName the new name
     * @return the answer
     */
    @NotNull
    private static RenameResult rename(@NotNull final AnalysisHost host, final int offset,
                                       @NotNull final String newName) {
        final Analysis analysis = host.snapshot();
        return analysis.rename(new FilePosition(file(analysis, MAIN), offset), newName, Cancellation.NONE);
    }

    /**
     * Applies the edits of an answer to one file.
     *
     * @param host the host whose current texts the answer belongs to
     * @param result the answer, which has to be an edit
     * @param path the file
     * @return the changed text of the file
     */
    @NotNull
    private static String applied(@NotNull final AnalysisHost host, @NotNull final RenameResult result,
                                  @NotNull final VfsPath path) {
        final Analysis analysis = host.snapshot();
        final FileId file = file(analysis, path);
        return apply(Objects.requireNonNull(analysis.text(file)).asString(),
                ((RenameResult.Edits) result).edit().edits(file));
    }

    /**
     * Creates an answer with one replacement.
     *
     * @param file the file to change
     * @param start the start of the range
     * @param end the end of the range
     * @param text the new text
     * @return the answer
     */
    @NotNull
    private static RenameResult.Edits edit(@NotNull final FileId file, final int start, final int end,
                                     @NotNull final String text) {
        return RenameResult.of(WorkspaceEdit.of(file, List.of(
                new TextReplacement(TextRange.of(start, end), text))));
    }

    /**
     * Creates a refusal without places.
     *
     * @param reason the reason
     * @return the refusal
     */
    @NotNull
    private static RenameRefusal refusal(@NotNull final String reason) {
        return RenameRefusal.of(reason);
    }

    /**
     * Creates a place in a file of the host.
     *
     * @param host the host that knows the file
     * @param path the file
     * @param start the start of the range
     * @param end the end of the range
     * @return the place
     */
    @NotNull
    private static FileRange place(@NotNull final AnalysisHost host, @NotNull final VfsPath path, final int start,
                                   final int end) {
        return new FileRange(file(host.snapshot(), path), TextRange.of(start, end));
    }

    /**
     * Creates a place in a file from inside a provider.
     *
     * @param context the active context
     * @param path the file
     * @param start the start of the range
     * @param end the end of the range
     * @return the place
     */
    @NotNull
    private static FileRange place(@NotNull final FeatureContext context, @NotNull final VfsPath path,
                                   final int start, final int end) {
        return new FileRange(file(context.analysis(), path), TextRange.of(start, end));
    }

    /**
     * Names one file of a generated workspace.
     *
     * @param index the number of the file
     * @return its path
     */
    @NotNull
    private static VfsPath path(final int index) {
        return VfsPath.of("mem:///generated" + index + ".tiny");
    }

    /**
     * Joins two functions to a provider.
     *
     * @param check the check
     * @param change the rename
     * @return the provider
     */
    @NotNull
    private static RenameProvider provider(@NotNull final Check check, @NotNull final Change change) {
        return new RenameProvider() {
            @Nullable
            @Override
            public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
                return check.prepare(context, offset);
            }

            @Nullable
            @Override
            public RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                                       @NotNull final String newName) {
                return change.rename(context, target, newName);
            }
        };
    }

    /**
     * Checks a place.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Check {

        /**
         * Answers the check.
         *
         * @param context the active context
         * @param offset the caret
         * @return the answer
         */
        @Nullable
        RenamePreparation prepare(@NotNull final FeatureContext context, final int offset);
    }

    /**
     * Computes a rename.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Change {

        /**
         * Answers the rename.
         *
         * @param context the active context
         * @param target the name to replace
         * @param newName the new name
         * @return the answer
         */
        @Nullable
        RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                            @NotNull final String newName);
    }

    /**
     * Renames a word in all open files, refuses {@code max} and a name that is a word already, and counts its calls.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Words implements RenameProvider {

        /**
         * Finds the words of a text.
         */
        @NotNull
        private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z0-9]*");

        /**
         * Number of checks.
         */
        @NotNull
        private final AtomicInteger checks = new AtomicInteger();

        /**
         * Number of renames.
         */
        @NotNull
        private final AtomicInteger renames = new AtomicInteger();

        /**
         * Creates the provider.
         */
        private Words() {
        }

        /**
         * Finds the word at the caret.
         *
         * @param context the active context
         * @param offset the caret
         * @return the word, a refusal for {@code max}, or {@code null} without a word
         */
        @Nullable
        @Override
        public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
            this.checks.incrementAndGet();
            final Matcher word = wordAt(context, offset);
            if (word == null) {
                return null;
            }
            return word.group().equals("max") ? RenameRefusal.of("`max` is built in")
                    : RenameTarget.of(TextRange.of(word.start(), word.end()));
        }

        /**
         * Replaces the word at the caret in every open file.
         *
         * @param context the active context
         * @param target the name to replace
         * @param newName the new name
         * @return the edits, or a refusal when the new name is a word of a file
         */
        @NotNull
        @Override
        public RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                                   @NotNull final String newName) {
            this.renames.incrementAndGet();
            final String oldName = target.placeholder();
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
            for (final FileId file : context.analysis().openFiles()) {
                final Matcher word = WORD.matcher(Objects.requireNonNull(context.syntax(file)).text().asString());
                while (word.find()) {
                    final TextRange range = TextRange.of(word.start(), word.end());
                    if (word.group().equals(newName)) {
                        return RenameRefusal.of("the name `" + newName + "` is already used")
                                .withPlace(new FileRange(file, range));
                    }
                    if (word.group().equals(oldName)) {
                        edit.replace(file, range, newName);
                    }
                }
            }
            return RenameResult.of(edit.build());
        }

        /**
         * Finds the word that contains or touches an offset.
         *
         * @param context the active context
         * @param offset the caret
         * @return a matcher at the word, or {@code null}
         */
        @Nullable
        private static Matcher wordAt(@NotNull final FeatureContext context, final int offset) {
            final Matcher word = WORD.matcher(context.text().asString());
            while (word.find()) {
                if (word.start() <= offset && offset <= word.end()) {
                    return word;
                }
            }
            return null;
        }
    }
}
