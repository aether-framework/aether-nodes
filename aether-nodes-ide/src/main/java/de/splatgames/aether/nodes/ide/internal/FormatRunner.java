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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs formatting providers and derives minimal current-text replacements under one analysis snapshot.
 *
 * <p>The text-diff source id is an internal placeholder because only each edit's local range is retained. Range
 * requests preserve complete line-aligned hunks that touch the selected old-text lines, including insertions at their
 * boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FormatRunner {

    /**
     * Placeholder unit required by the diff API; generated edit spans never escape this runner.
     */
    @NotNull
    private static final SourceId DIFF_UNIT = SourceId.of(0);

    /**
     * Prevents construction of the static request runner.
     */
    private FormatRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs the configured formatter and computes minimal line-aligned replacements.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param range the validated range request, or {@code null} for the complete file
     * @param options client formatting preferences
     * @return immutable replacements sorted by current-text start offset
     * @throws NullPointerException if a required argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @NotNull
    @Unmodifiable
    public static List<TextReplacement> format(@NotNull final Snapshot snapshot,
                                               @NotNull final HostEnvironment environment,
                                               @NotNull final FileId file,
                                               @NotNull final VfsPath path,
                                               @NotNull final SourceText text,
                                               @Nullable final TextRange range,
                                               @NotNull final FormattingOptions options) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(options, "options");
        final FormattingProvider provider = environment.features().formattingProvider();
        if (provider == null) {
            return List.of();
        }
        return FeatureRunner.runProvider(snapshot, file, path, FeatureOperations.FORMAT, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = FeatureRunner.context(snapshot, environment, file, path, text, parsed);
            final String provided;
            try {
                provided = environment.callUserCode(() -> range == null
                        ? provider.format(context, options)
                        : provider.formatRange(context, range, options));
            } finally {
                context.close();
            }
            if (provided == null) {
                return List.of();
            }
            if (provided.length() > environment.limits().maxDocumentLength()) {
                throw new IllegalArgumentException(
                        "formatted text exceeds the document limit: " + provided.length()
                                + " > " + environment.limits().maxDocumentLength());
            }
            final String current = text.asString();
            if (provided.equals(current)) {
                return List.of();
            }
            final List<TextEdit> edits = TextDiff.minimalEdits(
                    DIFF_UNIT, current, provided, snapshot.cancellation());
            final ArrayList<TextReplacement> replacements = new ArrayList<>(edits.size());
            for (int index = 0; index < edits.size(); index++) {
                if ((index & FeatureRunner.POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final TextEdit edit = edits.get(index);
                replacements.add(new TextReplacement(edit.span().range(), edit.replacement()));
            }
            final List<TextReplacement> result = List.copyOf(replacements);
            return range == null ? result : touching(result, text, range, snapshot.cancellation());
        });
    }

    /**
     * Keeps replacements that touch lines selected by a range in the old text.
     *
     * <p>Non-empty replacement ranges use half-open overlap with the selected lines. Insertions use closed containment
     * so insertions at either selected-line boundary remain visible. Input order is preserved.
     *
     * @param replacements sorted replacements in old-text coordinates
     * @param text the old immutable source text
     * @param range the validated selected range
     * @param cancellation request-and-revision cancellation
     * @return an immutable filtered copy in input order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<TextReplacement> touching(@NotNull final List<TextReplacement> replacements,
                                          @NotNull final SourceText text,
                                          @NotNull final TextRange range,
                                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(replacements, "replacements");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(cancellation, "cancellation");
        final LineMap lines = text.lines();
        final int firstLine = lines.lineOf(range.start());
        final int lastLine = range.isEmpty() ? firstLine : lines.lineOf(range.end() - 1);
        final int selectedStart = lines.lineStart(firstLine);
        final int selectedEnd = lines.lineEnd(lastLine);
        final ArrayList<TextReplacement> result = new ArrayList<>();
        for (int index = 0; index < replacements.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final TextReplacement replacement = replacements.get(index);
            final int start = replacement.range().start();
            final int end = replacement.range().end();
            final boolean touches = start < end
                    ? start < selectedEnd && end > selectedStart
                    : selectedStart <= start && start <= selectedEnd;
            if (touches) {
                result.add(replacement);
            }
        }
        return List.copyOf(result);
    }
}
