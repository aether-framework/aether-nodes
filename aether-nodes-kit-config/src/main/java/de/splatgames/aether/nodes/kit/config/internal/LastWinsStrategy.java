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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.Operation;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Applies candidates in ascending order, replacing state on set and extending lists on append.
 *
 * <p>Only the base of trailing appends and the appended values are forced. Candidates before the final set and a final
 * set without trailing appends remain opaque when deferred, so an overridden deferred definition never runs. An unknown
 * effective append contribution remains one unknown list element when a known list is already current. An unknown base
 * instead remains the result because there is no list to extend. This intentionally differs from
 * {@link AccumulateStrategy}, whose unknown contribution replaces its entire accumulated result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LastWinsStrategy implements MergeStrategy {

    /**
     * Shared stateless strategy instance.
     */
    @NotNull
    public static final LastWinsStrategy INSTANCE = new LastWinsStrategy();

    /**
     * Prevents additional strategy instances.
     */
    private LastWinsStrategy() {
    }

    /**
     * Folds one leaf's candidates according to last-wins set and append behavior.
     *
     * @param context the active leaf context
     * @return a winner, accumulated value, or poisoned conflict
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    @NotNull
    public MergeOutcome merge(@NotNull final MergeContext context) {
        Objects.requireNonNull(context, "context");
        final List<Definition> candidates = context.candidates();
        int lastSet = -1;
        for (int index = 0; index < candidates.size(); index++) {
            if (candidates.get(index).operation() == Operation.SET) {
                lastSet = index;
            }
        }

        ConfigValue current = null;
        Definition base = null;
        ListBuilder list = null;
        final List<Definition> appends = new ArrayList<>();
        ErrorReported poison = null;
        for (int index = 0; index < lastSet; index++) {
            final Definition candidate = candidates.get(index);
            if (candidate.operation() == Operation.SET) {
                current = peek(context, candidate);
                base = candidate;
                list = null;
                appends.clear();
                poison = null;
                continue;
            }

            final ConfigValue appended = peek(context, candidate);
            appends.add(candidate);
            if (poison != null) {
                continue;
            }
            if (list != null) {
                list.append(candidate, appended);
            } else if (current == null) {
                list = new ListBuilder(context);
                list.append(candidate, appended);
            } else if (current instanceof ListValue) {
                list = new ListBuilder(context);
                list.seedWholeList(Objects.requireNonNull(base), current);
                list.append(candidate, appended);
            } else if (!(current instanceof UnknownValue) && !(current instanceof DeferredValue)) {
                poison = reportCannotAppend(context, candidate, base, current);
            }
        }

        final ConfigValue previous = list == null ? current : list.build();
        final Definition previousDefinition = appends.isEmpty() ? base : appends.getLast();
        final boolean previousPoisoned = poison != null;

        current = null;
        base = null;
        list = null;
        appends.clear();
        poison = null;
        if (lastSet >= 0) {
            base = candidates.get(lastSet);
            if (lastSet == candidates.size() - 1) {
                current = peek(context, base);
            } else {
                current = context.valueOf(base);
            }
        }
        for (int index = lastSet + 1; index < candidates.size(); index++) {
            final Definition candidate = candidates.get(index);
            final ConfigValue appended = context.valueOf(candidate);
            appends.add(candidate);
            if (poison != null) {
                continue;
            }
            if (list != null) {
                list.append(candidate, appended);
            } else if (current == null) {
                list = new ListBuilder(context);
                list.append(candidate, appended);
            } else if (current instanceof ListValue) {
                list = new ListBuilder(context);
                list.seedWholeList(Objects.requireNonNull(base), current);
                list.append(candidate, appended);
            } else if (!(current instanceof UnknownValue)) {
                poison = reportCannotAppend(context, candidate, base, current);
            }
        }

        if (poison != null) {
            final List<Definition> conflicting = new ArrayList<>();
            if (base != null) {
                conflicting.add(base);
            }
            conflicting.addAll(appends);
            return MergeOutcome.conflict(poison, conflicting);
        }
        if (!appends.isEmpty()) {
            final ConfigValue value = list == null ? Objects.requireNonNull(current) : list.build();
            final List<Definition> contributors = new ArrayList<>();
            if (base != null) {
                contributors.add(base);
            }
            contributors.addAll(appends);
            final IdentityHashMap<Definition, Boolean> contributing = new IdentityHashMap<>();
            for (final Definition contributor : contributors) {
                contributing.put(contributor, Boolean.TRUE);
            }
            final List<Definition> overridden = new ArrayList<>();
            for (final Definition candidate : candidates) {
                if (!contributing.containsKey(candidate)) {
                    overridden.add(candidate);
                }
            }
            return MergeOutcome.merged(
                    value,
                    ConfigProvenance.Kind.ACCUMULATED,
                    appends.getLast(),
                    contributors,
                    overridden);
        }

        final Definition winner = Objects.requireNonNull(base);
        final ConfigValue winnerValue = Objects.requireNonNull(current);
        if (previous != null
                && previousDefinition != null
                && !previousPoisoned
                && !(previous instanceof UnknownValue)
                && !(previous instanceof DeferredValue)
                && !(winnerValue instanceof UnknownValue)
                && !(winnerValue instanceof DeferredValue)
                && context.diagnostics().isEnabled(KitConfigCodes.REDUNDANT_DEFINITION, valueAnchor(winner))
                && winnerValue.sameAs(previous)) {
            reportRedundant(context, winner, previousDefinition, previous);
        }
        return MergeOutcome.winner(winner);
    }

    /**
     * Reads a deferred candidate opaquely while retaining nesting substitutions for every other value.
     *
     * @param context the active context
     * @param candidate the candidate to inspect
     * @return the deferred value itself or the candidate's effective non-deferred value
     */
    @NotNull
    private static ConfigValue peek(@NotNull final MergeContext context,
            @NotNull final Definition candidate
    ) {
        return candidate.value() instanceof final DeferredValue deferred ? deferred : context.valueOf(candidate);
    }

    /**
     * Reports append onto a known non-list value with the current setter as supporting context.
     *
     * @param context the active context
     * @param candidate the append definition
     * @param base the definition that established the current value
     * @param current the incompatible current value
     * @return proof of {@code AN1022}
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    private static ErrorReported reportCannotAppend(@NotNull final MergeContext context,
            @NotNull final Definition candidate,
            @Nullable final Definition base,
            @NotNull final ConfigValue current
    ) {
        final Span primary = valueAnchor(candidate);
        final DiagnosticBuilder builder = context.diagnostics().build(
                KitConfigCodes.CANNOT_APPEND,
                primary,
                KitConfigCodes.CANNOT_APPEND.template().bind(
                        Arg.code("path", context.path().toString()),
                        Arg.text("reason", "the current value has type " + current.typeName() + ", not list")));
        if (base != null) {
            final Span supporting = valueAnchor(base);
            if (supporting == null) {
                builder.note("the current value is set here");
            } else if (primary == null) {
                builder.note(supporting, "the current value is set here");
            } else {
                builder.secondary(supporting, "the current value is set here");
            }
        }
        return builder.emitError();
    }

    /**
     * Emits the optional redundant-definition lint after its enablement guard succeeded.
     *
     * @param context the active context
     * @param winner the repeated set definition
     * @param previousDefinition the definition that produced the existing value
     * @param previous the existing value
     */
    @SuppressWarnings("CheckReturnValue")
    private static void reportRedundant(@NotNull final MergeContext context,
            @NotNull final Definition winner,
            @NotNull final Definition previousDefinition,
            @NotNull final ConfigValue previous
    ) {
        final Span primary = valueAnchor(winner);
        final Span supporting = valueAnchor(previousDefinition);
        final DiagnosticBuilder builder = context.diagnostics().build(
                KitConfigCodes.REDUNDANT_DEFINITION,
                primary,
                KitConfigCodes.REDUNDANT_DEFINITION.template().bind(
                        Arg.code("path", context.path().toString())));
        final String text = "already set to " + ValueText.describe(previous) + " here";
        if (supporting == null) {
            builder.note(text);
        } else if (primary == null) {
            builder.note(supporting, text);
        } else {
            builder.secondary(supporting, text);
        }
        builder.emit();
    }

    /**
     * Selects a value-oriented diagnostic anchor.
     *
     * @param definition the definition to inspect
     * @return value, complete, or key site, or {@code null}
     */
    @Nullable
    private static Span valueAnchor(@NotNull final Definition definition) {
        if (definition.valueSite() != null) {
            return definition.valueSite();
        }
        if (definition.site() != null) {
            return definition.site();
        }
        return definition.keySite();
    }

    /**
     * Returns the stable built-in strategy name.
     *
     * @return {@code lastWins}
     */
    @Override
    @NotNull
    public String toString() {
        return "lastWins";
    }
}
