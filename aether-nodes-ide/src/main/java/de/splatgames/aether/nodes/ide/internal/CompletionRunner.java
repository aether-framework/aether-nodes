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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs a completion provider under one already-open analysis snapshot and bounds its result.
 *
 * <p>Every range is checked against the text of the same snapshot before the result escapes, because a client applies
 * it to the document without asking again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CompletionRunner {

    /**
     * Prevents construction of the static request runner.
     */
    private CompletionRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Asks the provider for proposals, validates them and shortens a list above the bound.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param provider the registered provider
     * @param offset the validated current-text offset
     * @param trigger what made the client ask
     * @param leftOut receives one description for each item whose additional edits break their rule, which then is
     *                missing in the list; {@code null} to fail the request instead
     * @return a validated list with at most the configured number of items
     * @throws NullPointerException if an argument other than {@code leftOut} is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails, or if the
     *         list breaks its contract
     */
    @NotNull
    public static CompletionList complete(@NotNull final Snapshot snapshot,
                                          @NotNull final HostEnvironment environment,
                                          @NotNull final FileId file,
                                          @NotNull final VfsPath path,
                                          @NotNull final SourceText text,
                                          @NotNull final CompletionProvider provider,
                                          final int offset,
                                          @NotNull final CompletionTrigger trigger,
                                          @Nullable final List<String> leftOut) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(trigger, "trigger");
        return Objects.requireNonNull(FeatureRunner.call(snapshot, environment, file, path, text,
                FeatureOperations.COMPLETION,
                context -> provider.complete(context, offset, trigger),
                provided -> {
                    final CompletionList list = checked(
                            Objects.requireNonNull(provided, "completion provider result"), text, offset,
                            snapshot.cancellation(), leftOut);
                    return bounded(list, text, offset, environment.limits().maxCompletionItems(),
                            snapshot.cancellation());
                }), "completion result");
    }

    /**
     * Asks the provider for the details of one item.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param provider the registered provider
     * @param data the data of the selected item
     * @return the details, or {@code null} when the provider has none
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails, or if an
     *         additional edit lies outside the text
     */
    @Nullable
    public static CompletionDetails resolve(@NotNull final Snapshot snapshot,
                                            @NotNull final HostEnvironment environment,
                                            @NotNull final FileId file,
                                            @NotNull final VfsPath path,
                                            @NotNull final SourceText text,
                                            @NotNull final CompletionProvider provider,
                                            @NotNull final String data) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(data, "data");
        return FeatureRunner.call(snapshot, environment, file, path, text, FeatureOperations.COMPLETION_RESOLVE,
                context -> provider.resolve(context, data), details -> {
                    if (details != null && details.additionalEdits() != null) {
                        checkBounds("the completion details", details.additionalEdits(), text);
                    }
                    return details;
                });
    }

    /**
     * Requires the list range and every own edit to lie on the caret line and to contain or touch the caret, and the
     * additional edits of every item to lie elsewhere in the text.
     *
     * <p>The bounds of the caret line are looked up once, so that the check takes constant time for an edit.
     *
     * @param list the provider result
     * @param text the current source text
     * @param offset the caret offset
     * @param cancellation request-and-revision cancellation
     * @param leftOut receives a description of each item that is removed for its additional edits, or {@code null} to
     *                fail instead
     * @return the same list, or a copy without the removed items
     * @throws IllegalArgumentException if a range breaks its rule, or if an item promises edits without data
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static CompletionList checked(@NotNull final CompletionList list, @NotNull final SourceText text,
                                          final int offset, @NotNull final Cancellation cancellation,
                                          @Nullable final List<String> leftOut) {
        final LineMap lines = text.lines();
        final int line = lines.lineOf(offset);
        final TextRange content = TextRange.of(lines.lineStart(line), lines.lineContentEnd(line));
        checkRange("completion range", list.range(), content, offset);
        final List<CompletionItem> items = list.items();
        List<CompletionItem> kept = null;
        for (int index = 0; index < items.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final CompletionItem item = items.get(index);
            if (item.edit() != null) {
                checkRange("edit range of completion item " + index, item.edit().range(), content, offset);
            }
            if (item.lazyEdits() && item.data() == null) {
                throw new IllegalArgumentException("completion item " + index + " promises edits but has no data");
            }
            try {
                checkAdditionalEdits(index, item, item.edit() == null ? list.range() : item.edit().range(), text);
                if (kept != null) {
                    kept.add(item);
                }
            } catch (final IllegalArgumentException failure) {
                if (leftOut == null) {
                    throw failure;
                }
                leftOut.add(failure.getMessage());
                if (kept == null) {
                    kept = new ArrayList<>(items.subList(0, index));
                }
            }
        }
        return kept == null ? list : CompletionList.of(list.range(), kept).withIncomplete(list.isIncomplete());
    }

    /**
     * Requires the additional edits of one item to lie within the text and outside the range the item replaces.
     *
     * <p>The rule is the one by which {@link CompletionItem#withAdditionalEdits(List)} compares the edits with each
     * other, with one exception: an insertion may stand directly before a word that is not empty. The protocol gives
     * an insertion and a replacement with the same start a fixed order, but not two insertions.
     *
     * @param index the index of the item, for the message
     * @param item the item with sorted edits
     * @param replaced the range the item replaces
     * @param text the current source text
     * @throws IllegalArgumentException if an edit breaks the rule
     */
    private static void checkAdditionalEdits(final int index, @NotNull final CompletionItem item,
                                             @NotNull final TextRange replaced, @NotNull final SourceText text) {
        checkBounds("completion item " + index, item.additionalEdits(), text);
        for (final TextReplacement edit : item.additionalEdits()) {
            final TextRange range = edit.range();
            if (range.isEmpty() && !replaced.isEmpty() && range.start() == replaced.start()) {
                continue;
            }
            final boolean insertion = range.isEmpty() || replaced.isEmpty();
            if (insertion ? range.start() <= replaced.end() && replaced.start() <= range.end()
                    : range.start() < replaced.end() && replaced.start() < range.end()) {
                throw new IllegalArgumentException("additional edit [" + range.start() + ", " + range.end()
                        + ") of completion item " + index + " collides with the range [" + replaced.start() + ", "
                        + replaced.end() + ") the item replaces");
            }
        }
    }

    /**
     * Requires sorted edits to end within the text and to start and end where an editor has a position.
     *
     * @param owner what the edits belong to, for the message
     * @param edits edits in the order of their places
     * @param text the current source text
     * @throws IllegalArgumentException if the last edit ends behind the text, or if an edit splits a surrogate pair
     *         or a line break
     */
    private static void checkBounds(@NotNull final String owner, @NotNull final List<TextReplacement> edits,
                                    @NotNull final SourceText text) {
        if (!edits.isEmpty() && edits.getLast().range().end() > text.length()) {
            final TextRange range = edits.getLast().range();
            throw new IllegalArgumentException("additional edit [" + range.start() + ", " + range.end() + ") of "
                    + owner + " exceeds text length " + text.length());
        }
        final String characters = text.asString();
        for (final TextReplacement edit : edits) {
            final TextRange range = edit.range();
            if (TextPlaces.splitsPair(characters, range.start()) || TextPlaces.splitsPair(characters, range.end())) {
                throw new IllegalArgumentException("additional edit [" + range.start() + ", " + range.end() + ") of "
                        + owner + " splits a surrogate pair or a line break");
            }
        }
    }

    /**
     * Requires one range to lie on the caret line and to contain or touch the caret.
     *
     * <p>An empty range at the caret is always valid, also when the caret stands between the two characters of a line
     * break, where no other range is.
     *
     * @param name what the range belongs to, for the message
     * @param range the range to check
     * @param content the caret line without its line break
     * @param offset the caret offset
     * @throws IllegalArgumentException if the range breaks the rule
     */
    private static void checkRange(@NotNull final String name, @NotNull final TextRange range,
                                   @NotNull final TextRange content, final int offset) {
        final boolean touches = range.start() <= offset && offset <= range.end();
        final boolean onLine = content.start() <= range.start() && range.end() <= content.end();
        if (!touches || !onLine && !range.isEmpty()) {
            throw new IllegalArgumentException(name + " [" + range.start() + ", " + range.end()
                    + ") must touch the caret " + offset + " and stay on its line [" + content.start() + ", "
                    + content.end() + ")");
        }
    }

    /**
     * Shortens a list above the bound to the items that fit the typed prefix best.
     *
     * <p>Cutting alone would hide the items behind the bound for good: the client asks again after the next character,
     * and a provider that does not filter returns the same first items. Items whose whole filter text was typed come
     * first, because no further character could bring them in. Then follow those that start with the prefix and those
     * that contain its characters in order, each group in the order of the provider. The list is read at most once.
     *
     * @param list the validated provider result
     * @param text the current source text
     * @param offset the caret offset
     * @param maximum the positive number of items to keep
     * @param cancellation request-and-revision cancellation
     * @return the same list when it fits, else a shorter incomplete one
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static CompletionList bounded(@NotNull final CompletionList list, @NotNull final SourceText text,
                                          final int offset, final int maximum,
                                          @NotNull final Cancellation cancellation) {
        final List<CompletionItem> items = list.items();
        if (items.size() <= maximum) {
            return list;
        }
        final ArrayList<CompletionItem> kept = new ArrayList<>();
        final ArrayList<CompletionItem> longer = new ArrayList<>();
        final ArrayList<CompletionItem> scattered = new ArrayList<>();
        for (int index = 0; index < items.size() && kept.size() < maximum; index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final CompletionItem item = items.get(index);
            final int start = item.edit() == null ? list.range().start() : item.edit().range().start();
            if (startsWith(item.filterText(), text, start, offset)) {
                if (item.filterText().length() == offset - start) {
                    kept.add(item);
                } else if (longer.size() < maximum) {
                    longer.add(item);
                }
            } else if (scattered.size() < maximum && containsInOrder(item.filterText(), text, start, offset)) {
                scattered.add(item);
            }
        }
        kept.addAll(longer.subList(0, Math.min(longer.size(), maximum - kept.size())));
        kept.addAll(scattered.subList(0, Math.min(scattered.size(), maximum - kept.size())));
        return CompletionList.of(list.range(), kept).withIncomplete(true);
    }

    /**
     * Reports whether a filter text starts with the typed prefix, ignoring case.
     *
     * @param filterText the filter text of an item
     * @param text the current source text
     * @param start the start of the typed prefix
     * @param end the end of the typed prefix
     * @return whether every character of the prefix matches at the same place
     */
    private static boolean startsWith(@NotNull final String filterText, @NotNull final SourceText text,
                                      final int start, final int end) {
        if (end - start > filterText.length()) {
            return false;
        }
        for (int index = start; index < end; index++) {
            if (!sameIgnoringCase(text.charAt(index), filterText.charAt(index - start))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a filter text contains the characters of the typed prefix in their order, ignoring case.
     *
     * @param filterText the filter text of an item
     * @param text the current source text
     * @param start the start of the typed prefix
     * @param end the end of the typed prefix
     * @return whether every character of the prefix was found
     */
    private static boolean containsInOrder(@NotNull final String filterText, @NotNull final SourceText text,
                                           final int start, final int end) {
        int typed = start;
        for (int index = 0; index < filterText.length() && typed < end; index++) {
            if (sameIgnoringCase(text.charAt(typed), filterText.charAt(index))) {
                typed++;
            }
        }
        return typed == end;
    }

    /**
     * Compares two characters without regard to case and without a locale.
     *
     * @param left the first character
     * @param right the second character
     * @return whether both are equal in lower case
     */
    private static boolean sameIgnoringCase(final char left, final char right) {
        return left == right || Character.toLowerCase(left) == Character.toLowerCase(right);
    }
}
