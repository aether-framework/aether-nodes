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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionValue;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Applies command-line lint levels in global option occurrence order.
 *
 * <p>Code ids, lint names and groups are related when checking a requested level. Forbidding a code or lint name locks
 * only that member; forbidding a group locks every member. A later lower level that conflicts with that lock reports
 * {@code AN0894} instead of changing the policy. Unknown selectors report {@code AN0893}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LintLevels {

    /**
     * Prevents construction of the stateless command-line adapter.
     */
    private LintLevels() {
    }

    /**
     * Applies recognized lint occurrences to a policy builder.
     *
     * @param options parsed options containing global occurrence order
     * @param registry registry used for code, lint and group lookup
     * @param policy mutable policy builder
     * @return immutable diagnostics in option occurrence order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static @Unmodifiable List<Diagnostic> apply(@NotNull final ParsedOptions options,
            @NotNull final CodeRegistry registry,
            @NotNull final DiagnosticPolicy.Builder policy) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(policy, "policy");
        final List<Diagnostic> diagnostics = new ArrayList<>();
        final Set<String> forbidden = new LinkedHashSet<>();
        for (final OptionValue<?> occurrence : options.occurrences()) {
            final LintLevel level = level(occurrence.key());
            if (level == null || !options.optionSet().contains(occurrence.key())) {
                continue;
            }
            final String selector = (String) occurrence.value();
            final DiagnosticCode code = registry.find(selector);
            final List<DiagnosticCode> members = registry.lints(selector);
            if (code == null && members.isEmpty()) {
                diagnostics.add(FacadeDiagnostics.unknownLint(selector));
                continue;
            }
            final String normalized = code == null ? selector : code.id();
            final Set<String> related = related(normalized, code, members);
            if (level != LintLevel.FORBID && intersects(related, forbidden)) {
                diagnostics.add(FacadeDiagnostics.forbiddenLintLevel(
                        selector, level.name().toLowerCase(Locale.ROOT)));
                continue;
            }
            policy.level(normalized, level);
            if (level == LintLevel.FORBID) {
                forbidden.addAll(forbiddenSelectors(normalized, code, members));
            }
        }
        return List.copyOf(diagnostics);
    }

    /**
     * Maps one exact standard option identity to its lint level.
     *
     * @param key option identity
     * @return corresponding level, or {@code null} for a non-lint option
     */
    @Nullable
    private static LintLevel level(@NotNull final OptionKey<?> key) {
        if (key == StandardOptions.WARN) {
            return LintLevel.WARN;
        }
        if (key == StandardOptions.ALLOW) {
            return LintLevel.ALLOW;
        }
        if (key == StandardOptions.DENY) {
            return LintLevel.DENY;
        }
        if (key == StandardOptions.FORBID) {
            return LintLevel.FORBID;
        }
        return null;
    }

    /**
     * Expands one selector to every equivalent policy selector known by the registry.
     *
     * @param normalized canonical code id or original lint/group selector
     * @param direct directly selected code, or {@code null}
     * @param members selected lint or group members
     * @return ordered selector relation
     */
    @NotNull
    private static Set<String> related(@NotNull final String normalized,
            @Nullable final DiagnosticCode direct,
            @NotNull final List<DiagnosticCode> members) {
        final Set<String> result = new LinkedHashSet<>();
        result.add(normalized);
        if (direct != null) {
            addCode(result, direct);
        }
        for (final DiagnosticCode member : members) {
            addCode(result, member);
        }
        return result;
    }

    /**
     * Selects the aliases that a forbid operation must lock.
     *
     * <p>A code or lint-name selector locks that member but deliberately excludes its group, so siblings remain
     * configurable. A group selector includes the group itself and all member aliases, locking each sibling.
     *
     * @param normalized canonical code id or original lint/group selector
     * @param direct directly selected code, or {@code null}
     * @param members selected lint or group members
     * @return ordered selectors locked by a forbid operation
     */
    @NotNull
    private static Set<String> forbiddenSelectors(@NotNull final String normalized,
            @Nullable final DiagnosticCode direct,
            @NotNull final List<DiagnosticCode> members) {
        final Set<String> result = new LinkedHashSet<>();
        result.add(normalized);
        if (direct != null) {
            addMember(result, direct);
            return result;
        }
        for (final DiagnosticCode member : members) {
            addMember(result, member);
        }
        return result;
    }

    /**
     * Adds the aliases of a single lint member without turning its group into a lock.
     *
     * @param selectors relation being assembled
     * @param code code whose member aliases are added
     */
    private static void addMember(@NotNull final Set<String> selectors, @NotNull final DiagnosticCode code) {
        selectors.add(code.id());
        final LintInfo lint = code.lint();
        if (lint != null) {
            selectors.add(lint.name());
        }
    }

    /**
     * Adds a code id and optional lint name and group to a selector relation.
     *
     * @param selectors relation being assembled
     * @param code code whose aliases are added
     */
    private static void addCode(@NotNull final Set<String> selectors, @NotNull final DiagnosticCode code) {
        selectors.add(code.id());
        final LintInfo lint = code.lint();
        if (lint != null) {
            selectors.add(lint.name());
            if (lint.group() != null) {
                selectors.add(lint.group());
            }
        }
    }

    /**
     * Tests whether a current selector is related to anything forbidden earlier.
     *
     * @param related current relation
     * @param forbidden accumulated forbidden relation
     * @return whether the sets intersect
     */
    private static boolean intersects(@NotNull final Set<String> related,
            @NotNull final Set<String> forbidden) {
        for (final String selector : related) {
            if (forbidden.contains(selector)) {
                return true;
            }
        }
        return false;
    }
}
