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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Collects the fixes of diagnostics and the actions of a language under one already-open analysis snapshot.
 *
 * <p>Diagnostics, texts and edits all come from that snapshot, so an offered edit fits the texts of its revision. An
 * edit that does not is left out when a diagnostic carries it, and is a failure when the provider returns it: a
 * diagnostic can rightly point into a macro body, a provider writes its edits for the text it was given.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CodeActionRunner {

    /**
     * Names an edit of the provider in a failure message.
     */
    @NotNull
    private static final String SUBJECT = "code action edit";

    /**
     * Prevents construction of the static request runner.
     */
    private CodeActionRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the answer to one request.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param request the place and wanted kinds, with registered files and a range inside {@code text}
     * @param path the canonical path of the requested file
     * @param text its current text
     * @param read receives the files that the provider read, when it offers an action without an edit; {@code null}
     *             when nobody asks
     * @return the fixes in the order of their diagnostics, then the actions of the provider, then fix-all
     * @throws NullPointerException if an argument other than {@code read} is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws QueryException if parsing, the policy or the provider fails; a failed check only yields no fixes
     */
    @NotNull
    @Unmodifiable
    public static List<CodeAction> codeActions(@NotNull final Snapshot snapshot,
                                               @NotNull final HostEnvironment environment,
                                               @NotNull final CodeActionRequest request,
                                               @NotNull final VfsPath path,
                                               @NotNull final SourceText text,
                                               @Nullable final Consumer<? super FileId> read) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final FileId file = request.file();
        final CodeActionProvider provider = environment.features().codeActionProvider();
        final QuickFixPolicy policy = environment.features().quickFixPolicy();
        final boolean fixes = QuickFixCollector.wantsSingle(request) || QuickFixCollector.wantsAll(request, policy);
        if (provider == null && !fixes) {
            return List.of();
        }
        return FeatureRunner.runProvider(snapshot, file, path, FeatureOperations.CODE_ACTIONS, () -> {
            final TargetCheck targets = new TargetCheck(snapshot, environment, SUBJECT, file, text);
            final List<FileDiagnostic> reported = diagnostics(snapshot, environment, request);
            final ArrayList<CodeAction> result = new ArrayList<>();
            CodeAction fixAll = null;
            if (fixes && !reported.isEmpty()) {
                final FeatureContextImpl context = policy == null ? null : FeatureRunner.context(
                        snapshot, environment, file, path, text, snapshot.get(IdeQueries.PARSE, file));
                try {
                    final QuickFixCollector collector = new QuickFixCollector(environment, request,
                            new SuggestionMapper(environment, targets),
                            context == null ? null : new QuickFixCollector.Presenter(policy, context));
                    for (final FileDiagnostic diagnostic : reported) {
                        snapshot.cancellation().checkCancelled();
                        if (!collector.collect(diagnostic, touches(diagnostic.range(), request.range()))) {
                            break;
                        }
                    }
                    result.addAll(collector.actions());
                    fixAll = collector.fixAll();
                } finally {
                    if (context != null) {
                        context.close();
                    }
                }
            }
            if (provider != null) {
                final List<FileDiagnostic> touching = distinct(environment, reported.stream()
                        .filter(diagnostic -> touches(diagnostic.range(), request.range()))
                        .toList());
                final ReadLog log = new ReadLog();
                log.add(file);
                final FeatureContextImpl context = FeatureRunner.context(
                        new FeatureReads.Logged(new FeatureReads.OfSnapshot(snapshot), log),
                        environment, file, path, text, snapshot.get(IdeQueries.PARSE, file));
                try {
                    addProvided(result, snapshot, targets, request, Objects.requireNonNull(
                            environment.callUserCode(() -> provider.actions(context, request, touching)),
                            "code action provider result"), environment.limits().maxCodeActions());
                } finally {
                    context.close();
                }
                if (read != null && result.stream().anyMatch(action -> action.data() != null)) {
                    log.report(snapshot, environment, read);
                }
            }
            if (fixAll != null) {
                result.add(fixAll);
            }
            return List.copyOf(result);
        });
    }

    /**
     * Computes the edit of a lazy action.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the file the action was offered in
     * @param path its canonical path
     * @param text its current text
     * @param data the data of the action
     * @param read receives the files that the provider read, also when it has nothing to change or fails;
     *             {@code null} when nobody asks
     * @return a validated non-empty edit, or {@code null} when the provider has nothing to change
     * @throws NullPointerException if an argument other than {@code read} is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws QueryException if parsing or the provider fails, or if the edit does not fit
     */
    @Nullable
    public static WorkspaceEdit resolve(@NotNull final Snapshot snapshot, @NotNull final HostEnvironment environment,
                                        @NotNull final FileId file, @NotNull final VfsPath path,
                                        @NotNull final SourceText text, @NotNull final String data,
                                        @Nullable final Consumer<? super FileId> read) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(data, "data");
        final CodeActionProvider provider = environment.features().codeActionProvider();
        if (provider == null) {
            return null;
        }
        final ReadLog log = new ReadLog();
        log.add(file);
        final WorkspaceEdit result;
        try {
            result = FeatureRunner.call(
                    snapshot, new FeatureReads.Logged(new FeatureReads.OfSnapshot(snapshot), log),
                    environment, file, path, text,
                    FeatureOperations.CODE_ACTION_RESOLVE, context -> provider.resolve(context, data), edit -> {
                        if (edit == null || edit.isEmpty()) {
                            return null;
                        }
                        new TargetCheck(snapshot, environment, SUBJECT, file, text).edit(edit);
                        return edit;
                    });
        } catch (final QueryException failure) {
            if (read != null) {
                log.report(snapshot, environment, read);
            }
            throw failure;
        }
        if (read != null) {
            log.report(snapshot, environment, read);
        }
        return result;
    }

    /**
     * Reads the memoized checks and keeps what they report in the requested file.
     *
     * <p>A failed check is left out: the published diagnostics of its file already say so, and the actions of the
     * language stay useful without it.
     *
     * @param snapshot the open request snapshot
     * @param environment the owning host generation
     * @param request the request naming the files to check
     * @return the diagnostics of the requested file by start, end and order of the check
     * @throws CancelledException if the request or revision is cancelled
     */
    @NotNull
    private static List<FileDiagnostic> diagnostics(@NotNull final Snapshot snapshot,
                                                    @NotNull final HostEnvironment environment,
                                                    @NotNull final CodeActionRequest request) {
        final ArrayList<FileId> checkedFiles = new ArrayList<>(request.checkedFiles());
        checkedFiles.sort(Comparator.comparing(
                (final FileId checked) -> Objects.requireNonNull(environment.registry().path(checked)).value()));
        final ArrayList<FileDiagnostic> result = new ArrayList<>();
        for (final FileId checked : checkedFiles) {
            try {
                final List<Diagnostic> accumulated = snapshot.accumulated(
                        IdeQueries.CHECK_FILE, checked, Accumulator.DIAGNOSTICS);
                for (final FileDiagnostic diagnostic : DiagnosticLocator.map(
                        accumulated, checked, environment, snapshot.cancellation())) {
                    if (diagnostic.file().equals(request.file())) {
                        result.add(diagnostic);
                    }
                }
            } catch (final QueryException ignored) {
                // The diagnostics of a file whose check failed have no fixes; the other files still have theirs.
            } catch (final CancelledException exception) {
                if (snapshot.cancelReason() != null) {
                    throw exception;
                }
            }
        }
        if (checkedFiles.size() > 1) {
            result.sort(Comparator
                    .comparingInt((final FileDiagnostic diagnostic) -> diagnostic.range().start())
                    .thenComparingInt(diagnostic -> diagnostic.range().end()));
        }
        return result;
    }

    /**
     * Keeps the first of the diagnostics that say the same at the same place.
     *
     * <p>Every file that includes the asked one can report its problems again. The fixes are merged where they are
     * collected, together with the diagnostics they solve; a provider would offer its action once for each repetition.
     * Problems whose suggestions differ are kept apart, because each of them can lead to another action.
     *
     * @param environment the owning host generation
     * @param diagnostics diagnostics of the asked file
     * @return the diagnostics in the same order, one for each range, severity, code, message and list of suggestions
     */
    @NotNull
    @Unmodifiable
    private static List<FileDiagnostic> distinct(@NotNull final HostEnvironment environment,
                                                 @NotNull final List<FileDiagnostic> diagnostics) {
        final Map<Problem, FileDiagnostic> result = new LinkedHashMap<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            final Diagnostic reported = diagnostic.diagnostic();
            result.putIfAbsent(new Problem(diagnostic.range(), reported.severity(), reported.code(),
                    reported.message().toPlainString(), reported.suggestions().stream()
                            .map(suggestion -> Proposal.of(suggestion, environment)).toList()), diagnostic);
        }
        return List.copyOf(result.values());
    }

    /**
     * Reports whether a diagnostic belongs to the asked range.
     *
     * <p>Both ranges count with their ends, unlike in {@link TextRange#intersects}: a caret behind the last character
     * of a word is on the word, and a diagnostic at a missing token is empty.
     *
     * @param diagnostic the range of the diagnostic
     * @param asked the caret or selection
     * @return whether the ranges share a character or a boundary
     */
    private static boolean touches(@NotNull final TextRange diagnostic, @NotNull final TextRange asked) {
        return diagnostic.start() <= asked.end() && asked.start() <= diagnostic.end();
    }

    /**
     * Validates the actions of the provider and appends the wanted ones up to the bound.
     *
     * @param result the answer to append to
     * @param snapshot the open request snapshot, polled for cancellation
     * @param targets the texts of the request
     * @param request the request with the filter
     * @param provided the actions in provider order
     * @param limit the largest number of actions to append
     * @throws NullPointerException if an action is {@code null}
     * @throws IllegalArgumentException if an edit does not fit the texts, whether its action is wanted or not
     */
    private static void addProvided(@NotNull final List<CodeAction> result, @NotNull final Snapshot snapshot,
                                    @NotNull final TargetCheck targets, @NotNull final CodeActionRequest request,
                                    @NotNull final List<CodeAction> provided, final int limit) {
        int added = 0;
        for (final CodeAction action : provided) {
            snapshot.cancellation().checkCancelled();
            Objects.requireNonNull(action, "code action provider result element");
            if (action.edit() != null) {
                targets.edit(action.edit());
            }
            if (added < limit && request.wants(action.kind())) {
                result.add(action);
                added++;
            }
        }
    }

    /**
     * Identifies a problem by what the user sees of it.
     *
     * @param range the place in the asked file
     * @param severity the severity
     * @param code the code, or {@code null} when it has none
     * @param message the plain message
     * @param proposals the suggestions in their order
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Problem(@NotNull TextRange range, @NotNull Severity severity, @Nullable DiagnosticCode code,
                           @NotNull String message, @NotNull List<Proposal> proposals) {
    }

    /**
     * Identifies a suggestion by its places in files.
     *
     * <p>Every including file has a source unit of its own for the included text. The spans of equal suggestions
     * therefore differ, and so can the order of the edits, which follows the units.
     *
     * @param message the plain message
     * @param applicability how safe the suggestion is
     * @param changes the edits
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Proposal(@NotNull String message, @NotNull Applicability applicability,
                            @NotNull Set<Change> changes) {

        /**
         * Describes a suggestion.
         *
         * @param suggestion the suggestion of a diagnostic
         * @param environment the owning host generation
         * @return its description
         */
        @NotNull
        private static Proposal of(@NotNull final Suggestion suggestion, @NotNull final HostEnvironment environment) {
            return new Proposal(suggestion.message().toPlainString(), suggestion.applicability(),
                    suggestion.edits().stream()
                            .map(edit -> new Change(SpanLocator.locate(edit.span(), environment), edit.replacement()))
                            .collect(Collectors.toUnmodifiableSet()));
        }
    }

    /**
     * Identifies one edit of a suggestion.
     *
     * @param place the replaced range, or {@code null} when it lies in no file
     * @param replacement the new text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Change(@Nullable FileRange place, @NotNull String replacement) {
    }
}
