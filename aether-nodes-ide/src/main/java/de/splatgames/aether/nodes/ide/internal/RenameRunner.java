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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Runs the rename provider under one already-open analysis snapshot.
 *
 * <p>The answer is every change or a refusal. An edit above the bound is refused as a whole, and an edit that does not
 * fit the texts of the snapshot is a failure of the provider.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class RenameRunner {

    /**
     * Largest length of a new name in UTF-16 units; a longer one is refused before the provider is asked.
     */
    private static final int MAX_NAME_LENGTH = 1_024;

    /**
     * Answer for a place without a name.
     */
    @NotNull
    public static final RenameRefusal NOTHING = RenameRefusal.of("there is nothing to rename here");

    /**
     * Answer for a new name that equals the old one; only this very instance may have an empty edit.
     */
    @NotNull
    private static final RenameResult UNCHANGED = RenameResult.of(WorkspaceEdit.builder().build());

    /**
     * Prevents construction of the static request runner.
     */
    private RenameRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks the name at one offset.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @return a target with its placeholder, a refusal, or {@code null} without a provider or a name
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @Nullable
    public static RenamePreparation prepare(@NotNull final Snapshot snapshot,
                                            @NotNull final HostEnvironment environment,
                                            @NotNull final FileId file,
                                            @NotNull final VfsPath path,
                                            @NotNull final SourceText text,
                                            final int offset) {
        Objects.requireNonNull(environment, "environment");
        final RenameProvider provider = environment.features().renameProvider();
        if (provider == null) {
            return null;
        }
        return FeatureRunner.<RenamePreparation, RenamePreparation>call(
                snapshot, environment, file, path, text, FeatureOperations.PREPARE_RENAME,
                context -> provider.prepare(context, offset),
                prepared -> switch (prepared) {
                    case null -> null;
                    case RenameTarget target -> complete(target, path, text, offset);
                    case RenameRefusal refusal -> {
                        checkPlaces(refusal, snapshot, environment, file, text);
                        yield refusal;
                    }
                });
    }

    /**
     * Computes a rename at one offset.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @param newName the name that the user typed
     * @return every change, or a refusal
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @NotNull
    public static RenameResult rename(@NotNull final Snapshot snapshot,
                                      @NotNull final HostEnvironment environment,
                                      @NotNull final FileId file,
                                      @NotNull final VfsPath path,
                                      @NotNull final SourceText text,
                                      final int offset,
                                      @NotNull final String newName) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(newName, "newName");
        final RenameProvider provider = environment.features().renameProvider();
        if (provider == null) {
            return NOTHING;
        }
        return Objects.requireNonNull(FeatureRunner.<RenameResult, RenameResult>call(
                snapshot, environment, file, path, text, FeatureOperations.RENAME,
                context -> ask(provider, context, offset, newName),
                answer -> checked(answer, snapshot, environment, file, text)), "rename result");
    }

    /**
     * Runs the check of the provider, the rules for the new name and, when both pass, the rename of the provider.
     *
     * @param provider the provider of the language
     * @param context the active context, shared by both calls
     * @param offset the caret
     * @param newName the name that the user typed
     * @return the answer of the provider, or a refusal or {@link #UNCHANGED} without its rename; {@code null} only when
     *         the provider returned it
     */
    @Nullable
    private static RenameResult ask(@NotNull final RenameProvider provider, @NotNull final FeatureContext context,
                                    final int offset, @NotNull final String newName) {
        return switch (provider.prepare(context, offset)) {
            case null -> NOTHING;
            case RenameRefusal refusal -> refusal;
            case RenameTarget target -> {
                final RenameTarget completed = complete(target, context.path(), context.text(), offset);
                final RenameRefusal unusable = checkName(newName);
                if (unusable != null) {
                    yield unusable;
                }
                yield newName.equals(completed.placeholder())
                        ? UNCHANGED : provider.rename(context, completed, newName);
            }
        };
    }

    /**
     * Applies the rules that hold for a name in every language.
     *
     * @param newName the name that the user typed
     * @return a refusal, or {@code null} when the provider may decide
     */
    @Nullable
    private static RenameRefusal checkName(@NotNull final String newName) {
        if (newName.isEmpty()) {
            return RenameRefusal.of("the new name is empty");
        }
        if (newName.length() > MAX_NAME_LENGTH) {
            return RenameRefusal.of(
                    "the new name is longer than " + MAX_NAME_LENGTH + " characters");
        }
        return OneLine.indexOfBreak(newName) >= 0
                ? RenameRefusal.of("the new name contains a control character") : null;
    }

    /**
     * Validates a target against the text and fills in its placeholder.
     *
     * @param target the target of the provider
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the caret
     * @return the target with a placeholder
     * @throws IllegalArgumentException if the range ends beyond the text, does not touch the caret or covers a line
     *         break, or if its text cannot serve as the placeholder that is missing
     */
    @NotNull
    private static RenameTarget complete(@NotNull final RenameTarget target, @NotNull final VfsPath path,
                                         @NotNull final SourceText text, final int offset) {
        final TextRange range = target.range();
        final String place = "rename target [" + range.start() + ", " + range.end() + ")";
        if (range.end() > text.length()) {
            throw new IllegalArgumentException(place + " ends beyond text length " + text.length() + " of "
                    + FeatureOperations.bounded(path.value()));
        }
        if (offset < range.start() || offset > range.end()) {
            throw new IllegalArgumentException(place + " does not touch the caret at " + offset);
        }
        final String written = text.slice(range);
        if (written.indexOf('\n') >= 0 || written.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(place + " covers more than one line");
        }
        return target.placeholder() == null ? target.withPlaceholder(written) : target;
    }

    /**
     * Validates the answer of a rename and applies the bound.
     *
     * @param answer the answer, or {@code null} from a provider that breaks its contract
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param text the current source text
     * @return the answer itself, or a refusal when it has too many replacements
     * @throws NullPointerException if the answer is {@code null}
     * @throws IllegalArgumentException if an edit or a place does not fit, or the edit is empty
     */
    @NotNull
    private static RenameResult checked(@Nullable final RenameResult answer, @NotNull final Snapshot snapshot,
                                        @NotNull final HostEnvironment environment, @NotNull final FileId file,
                                        @NotNull final SourceText text) {
        if (answer == UNCHANGED) {
            return answer;
        }
        switch (Objects.requireNonNull(answer, "rename provider result")) {
            case RenameRefusal refusal -> checkPlaces(refusal, snapshot, environment, file, text);
            case RenameResult.Edits edits -> {
                final WorkspaceEdit edit = edits.edit();
                final int limit = environment.limits().maxRenameEdits();
                long count = 0;
                for (final FileId changed : edit.files()) {
                    count += edit.edits(changed).size();
                }
                if (count > limit) {
                    return RenameRefusal.of(
                            "this name is used at more than " + limit + (limit == 1 ? " place" : " places"));
                }
                if (edit.isEmpty()) {
                    throw new IllegalArgumentException("the rename provider returned an edit without changes");
                }
                new TargetCheck(snapshot, environment, "rename edit", file, text).edit(edit);
            }
        }
        return answer;
    }

    /**
     * Requires every place of a refusal to fit the text of its file.
     *
     * @param refusal the refusal of the provider
     * @param snapshot the open per-call snapshot, polled for cancellation
     * @param environment the owning host generation
     * @param file the requested file
     * @param text the current source text
     * @throws IllegalArgumentException if a file is unknown, has no text or is shorter than a place
     */
    private static void checkPlaces(@NotNull final RenameRefusal refusal, @NotNull final Snapshot snapshot,
                                    @NotNull final HostEnvironment environment, @NotNull final FileId file,
                                    @NotNull final SourceText text) {
        final TargetCheck check = new TargetCheck(snapshot, environment, "rename conflict", file, text);
        final List<FileRange> places = refusal.places();
        for (int index = 0; index < places.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            check.range(places.get(index).file(), places.get(index).range());
        }
    }
}
