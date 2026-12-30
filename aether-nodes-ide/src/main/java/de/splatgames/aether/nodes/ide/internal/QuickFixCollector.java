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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Collects the fixes of diagnostics for one request: the single ones at the asked range, and their union for fix-all.
 *
 * <p>Diagnostics outside the range are looked at only for fix-all, so that a request for a caret never pays for the
 * other problems of the file. Instances are confined to one request and thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class QuickFixCollector {

    /**
     * Host generation, used to mark calls of the policy as user code.
     */
    @NotNull
    private final HostEnvironment environment;

    /**
     * Place and wanted kinds.
     */
    @NotNull
    private final CodeActionRequest request;

    /**
     * Maps suggestions to edits of current texts.
     */
    @NotNull
    private final SuggestionMapper mapper;

    /**
     * Policy of the language and the context it is asked with; {@code null} without a policy.
     */
    @Nullable
    private final Presenter presenter;

    /**
     * Whether single fixes at the range are wanted.
     */
    private final boolean single;

    /**
     * Whether the union of all marked fixes is wanted.
     */
    private final boolean all;

    /**
     * Offered fixes in order, by what the user would see and get.
     */
    @NotNull
    private final Map<FixKey, Offer> offers = new LinkedHashMap<>();

    /**
     * Edits of the asked file taken into fix-all.
     */
    @NotNull
    private final EditTable union = new EditTable();

    /**
     * Diagnostics repaired by fix-all.
     */
    @NotNull
    private final Set<FileDiagnostic> unionSolved = new LinkedHashSet<>();

    /**
     * Creates a collector.
     *
     * @param environment the owning host generation
     * @param request the place and wanted kinds
     * @param mapper the suggestion mapper of the request
     * @param presenter the policy with its context, or {@code null} for the default presentation
     * @throws NullPointerException if {@code environment}, {@code request} or {@code mapper} is {@code null}
     */
    QuickFixCollector(@NotNull final HostEnvironment environment, @NotNull final CodeActionRequest request,
                      @NotNull final SuggestionMapper mapper, @Nullable final Presenter presenter) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.request = Objects.requireNonNull(request, "request");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.presenter = presenter;
        this.single = wantsSingle(request);
        this.all = wantsAll(request, presenter == null ? null : presenter.policy());
    }

    /**
     * Reports whether a single fix can be in the answer. The exact kind is known only after the policy was asked.
     *
     * @param request the request
     * @return whether the filter admits a kind inside {@link CodeActionKind#QUICK_FIX}
     */
    static boolean wantsSingle(@NotNull final CodeActionRequest request) {
        return request.wants(CodeActionKind.QUICK_FIX)
                || request.only().stream().anyMatch(CodeActionKind.QUICK_FIX::contains);
    }

    /**
     * Reports whether fix-all can be in the answer. Without a policy no fix is marked for it.
     *
     * @param request the request
     * @param policy the policy of the language, or {@code null}
     * @return whether the filter names fix-all and a policy exists
     */
    static boolean wantsAll(@NotNull final CodeActionRequest request, @Nullable final QuickFixPolicy policy) {
        return policy != null && request.asksFor(CodeActionKind.SOURCE_FIX_ALL);
    }

    /**
     * Looks at the fixes of one diagnostic of the asked file.
     *
     * @param diagnostic the diagnostic; calls follow the order of the answer
     * @param touching whether it touches the asked range
     * @return {@code false} when further diagnostics cannot change the answer
     */
    boolean collect(@NotNull final FileDiagnostic diagnostic, final boolean touching) {
        final boolean offered = this.single && touching;
        if (!offered && !this.all) {
            return true;
        }
        boolean undecided = this.all;
        for (final Suggestion suggestion : diagnostic.diagnostic().suggestions()) {
            final SuggestionMapper.MappedFix fix = this.mapper.map(suggestion);
            final QuickFix shown = fix == null ? null : this.present(diagnostic, fix.suggestion());
            if (shown == null) {
                continue;
            }
            if (offered && this.request.wants(shown.kind()) && !this.offer(diagnostic, shown, fix.edit())
                    && !this.all) {
                return false;
            }
            if (undecided && shown.isFixAll() && fix.edit().files().equals(List.of(this.request.file()))) {
                undecided = false;
                this.unite(diagnostic, fix.edit());
            }
        }
        return true;
    }

    /**
     * Returns the single fixes.
     *
     * @return a new list in the order of the diagnostics, at most {@link IdeLimits#maxCodeActions()} long
     */
    @NotNull
    List<CodeAction> actions() {
        final ArrayList<CodeAction> result = new ArrayList<>(this.offers.size());
        this.offers.forEach((key, offer) -> result.add(CodeAction.of(key.title(), key.kind(), key.edit())
                .withPreferred(offer.preferred)
                .withSolved(List.copyOf(offer.solved))));
        return result;
    }

    /**
     * Returns the union of the marked fixes.
     *
     * @return one action, or {@code null} when no fix was taken
     */
    @Nullable
    CodeAction fixAll() {
        if (this.presenter == null || this.unionSolved.isEmpty()) {
            return null;
        }
        final String title = Objects.requireNonNull(
                this.environment.callUserCode(this.presenter.policy()::fixAllTitle), "fix-all title");
        return CodeAction.of(title, CodeActionKind.SOURCE_FIX_ALL,
                        WorkspaceEdit.of(this.request.file(), this.union.edits()))
                .withSolved(List.copyOf(this.unionSolved));
    }

    /**
     * Asks the policy, or takes the default.
     *
     * @param diagnostic the diagnostic that carries the fix
     * @param suggestion the fix in current texts
     * @return the presentation, or {@code null} when the policy hides the fix
     */
    @Nullable
    private QuickFix present(@NotNull final FileDiagnostic diagnostic, @NotNull final Suggestion suggestion) {
        final Presenter asked = this.presenter;
        return asked == null
                ? QuickFix.of(suggestion)
                : this.environment.callUserCode(
                        () -> asked.policy().quickFix(asked.context(), diagnostic, suggestion));
    }

    /**
     * Adds a single fix, or its diagnostic to an equal one: the check of two including files can report the same
     * problem.
     *
     * @param diagnostic the diagnostic that carries the fix
     * @param shown its presentation
     * @param edit its edit
     * @return {@code false} when the fix is new but the answer is full
     */
    private boolean offer(@NotNull final FileDiagnostic diagnostic, @NotNull final QuickFix shown,
                          @NotNull final WorkspaceEdit edit) {
        final FixKey key = new FixKey(shown.title(), shown.kind(), edit);
        Offer offer = this.offers.get(key);
        if (offer == null) {
            if (this.offers.size() == this.environment.limits().maxCodeActions()) {
                return false;
            }
            offer = new Offer();
            this.offers.put(key, offer);
        }
        offer.preferred |= shown.isPreferred();
        offer.solved.add(diagnostic);
        return true;
    }

    /**
     * Takes a fix into fix-all unless it conflicts with one taken before.
     *
     * @param diagnostic the diagnostic that carries the fix
     * @param edit an edit of the asked file alone
     */
    private void unite(@NotNull final FileDiagnostic diagnostic, @NotNull final WorkspaceEdit edit) {
        final FileId file = this.request.file();
        if (this.union.addAll(edit.edits(file))) {
            this.unionSolved.add(diagnostic);
        }
    }

    /**
     * Pairs the policy of the language with the context it is asked with.
     *
     * @param policy the registered policy
     * @param context the active context, closed by whoever created the presenter
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Presenter(@NotNull QuickFixPolicy policy, @NotNull FeatureContext context) {
    }

    /**
     * Identifies a fix by what the user sees and gets.
     *
     * @param title the shown text
     * @param kind the kind
     * @param edit the change
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record FixKey(@NotNull String title, @NotNull CodeActionKind kind, @NotNull WorkspaceEdit edit) {
    }

    /**
     * Gathers what several diagnostics say about one fix.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Offer {

        /**
         * Diagnostics that carry the fix.
         */
        @NotNull
        private final Set<FileDiagnostic> solved = new LinkedHashSet<>();

        /**
         * Whether the language prefers the fix for one of them.
         */
        private boolean preferred;

        /**
         * Creates an offer without diagnostics.
         */
        private Offer() {
        }
    }
}
