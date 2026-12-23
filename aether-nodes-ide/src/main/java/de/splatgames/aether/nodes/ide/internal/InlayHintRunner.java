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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.SequencedSet;

/**
 * Runs the inlay hint provider under one already-open analysis snapshot.
 *
 * <p>The answer for a part of a file is the answer for the whole file cut to that part, as long as the bound is not
 * reached. For this the part is applied before the bound: counted the other way round, a large file would never show a
 * hint near its end.
 *
 * <p>An editor has no position inside a CR LF line break or a surrogate pair. A hint there moves in front of the pair
 * before the part is applied. Otherwise it would belong to no part that an editor can ask for.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class InlayHintRunner {

    /**
     * Prevents construction of the static request runner.
     */
    private InlayHintRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the hints of a part of the file.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param range the validated part to compute, closed at both ends
     * @return immutable hints sorted by offset, empty without a provider
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @NotNull
    @Unmodifiable
    public static List<InlayHint> hints(@NotNull final Snapshot snapshot,
                                        @NotNull final HostEnvironment environment,
                                        @NotNull final FileId file,
                                        @NotNull final VfsPath path,
                                        @NotNull final SourceText text,
                                        @NotNull final TextRange range) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(range, "range");
        final InlayHintProvider provider = environment.features().inlayHintProvider();
        if (provider == null) {
            return List.of();
        }
        return Objects.requireNonNull(FeatureRunner.<List<InlayHint>, List<InlayHint>>call(
                snapshot, environment, file, path, text, FeatureOperations.INLAY_HINTS,
                context -> provider.hints(context, reaching(text, range)),
                provided -> select(provided, snapshot, text, range, environment.limits().maxInlayHints())),
                "inlay hints");
    }

    /**
     * Computes the tooltip of one hint.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param data the data of the hint
     * @return the tooltip, or {@code null} without a provider or a tooltip
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @Nullable
    public static Markup resolve(@NotNull final Snapshot snapshot,
                                 @NotNull final HostEnvironment environment,
                                 @NotNull final FileId file,
                                 @NotNull final VfsPath path,
                                 @NotNull final SourceText text,
                                 @NotNull final String data) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(data, "data");
        final InlayHintProvider provider = environment.features().inlayHintProvider();
        return provider == null ? null : FeatureRunner.<Markup, Markup>call(
                snapshot, environment, file, path, text, FeatureOperations.INLAY_HINT_RESOLVE,
                context -> provider.resolve(context, data),
                tooltip -> tooltip);
    }

    /**
     * Extends a part that ends directly in front of a pair into this pair, because a hint there moves to its end.
     *
     * @param text the current source text
     * @param range the validated part
     * @return the part that the provider gets
     */
    @NotNull
    private static TextRange reaching(@NotNull final SourceText text, @NotNull final TextRange range) {
        return range.end() < text.length() && TextPlaces.splitsPair(text.asString(), range.end() + 1)
                ? TextRange.of(range.start(), range.end() + 1) : range;
    }

    /**
     * Validates every hint of the provider and keeps the first ones in the part.
     *
     * <p>The check covers the hints outside of the part as well, so that a mistake shows on the first request and not
     * when the user scrolls to it.
     *
     * @param provided the answer, or {@code null} from a provider that breaks its contract
     * @param snapshot the open per-call snapshot, polled for cancellation
     * @param text the current source text
     * @param range the part to keep, closed at both ends
     * @param limit the largest number of hints to keep
     * @return immutable distinct hints sorted by offset, at most {@code limit}
     * @throws NullPointerException if the answer or an element is {@code null}
     * @throws IllegalArgumentException if a hint lies behind the end of the text
     */
    @NotNull
    @Unmodifiable
    private static List<InlayHint> select(@Nullable final List<InlayHint> provided, @NotNull final Snapshot snapshot,
                                          @NotNull final SourceText text, @NotNull final TextRange range,
                                          final int limit) {
        final String characters = text.asString();
        final List<InlayHint> inside = new ArrayList<>();
        int steps = 0;
        for (final InlayHint hint : Objects.requireNonNull(provided, "inlay hint provider result")) {
            if ((steps++ & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            final int offset = Objects.requireNonNull(hint, "inlay hint").offset();
            if (offset > text.length()) {
                throw new IllegalArgumentException(
                        "inlay hint at " + offset + " lies beyond text length " + text.length());
            }
            final int place = TextPlaces.splitsPair(characters, offset) ? offset - 1 : offset;
            if (range.start() <= place && place <= range.end()) {
                inside.add(place == offset ? hint : hint.withOffset(place));
            }
        }
        inside.sort(Comparator.comparingInt(InlayHint::offset));
        final SequencedSet<InlayHint> kept = new LinkedHashSet<>();
        for (final InlayHint hint : inside) {
            if ((steps++ & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            if (kept.add(hint) && kept.size() == limit) {
                break;
            }
        }
        return List.copyOf(kept);
    }
}
