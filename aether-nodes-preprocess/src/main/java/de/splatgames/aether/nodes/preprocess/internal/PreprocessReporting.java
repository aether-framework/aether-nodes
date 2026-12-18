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

package de.splatgames.aether.nodes.preprocess.internal;

import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Converts preprocessing lookup, graph, and budget failures into stable diagnostics.
 *
 * <p>Every emission delegates to the supplied collector, so severity policy, deduplication, limits, and speculation
 * apply unchanged. The helpers retain no state and follow the collector's single-thread confinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PreprocessReporting {

    /**
     * The number of outermost and innermost links retained in an elided depth chain.
     */
    private static final int RETAINED_CHAIN_END = 3;

    /**
     * Prevents construction of the diagnostic conversion helpers.
     */
    private PreprocessReporting() {
    }

    /**
     * Reports one unsuccessful include-resource lookup.
     *
     * <p>Not-found candidates retain resolver order in one locationless {@code tried:} note, omitted when no candidates
     * exist. Request, candidate, and reason text is normalized to one line without truncation. Its formatting
     * intentionally duplicates {@code de.splatgames.aether.nodes.source.resource.SourceReports#lookupFailed}; changes
     * apply to both.
     *
     * @param diagnostics the open collector receiving the error
     * @param lookup the not-found, denied, or invalid lookup outcome
     * @param request the caller's resource request
     * @param site the optional diagnostic anchor
     * @return the proof minted for {@code AN0400}, {@code AN0401}, or {@code AN0404}
     * @throws NullPointerException if {@code diagnostics}, {@code lookup}, or {@code request} is {@code null}
     * @throws IllegalArgumentException if {@code lookup} is a successful {@link ResourceLookup.Found}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported lookupFailed(@NotNull final Diagnostics diagnostics,
            @NotNull final ResourceLookup lookup,
            @NotNull final String request,
            @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(request, "request");
        final Arg requestArgument = Arg.path("request", normalize(request, "<unknown>"));
        return switch (lookup) {
            case ResourceLookup.Found found -> throw new IllegalArgumentException(
                    "lookupFailed requires a failed lookup, got Found: " + found.resource().canonical());
            case ResourceLookup.NotFound notFound -> {
                if (notFound.tried().isEmpty()) {
                    yield diagnostics.error(PreprocessCodes.INCLUDE_NOT_FOUND, site, requestArgument);
                }
                final String candidates = notFound.tried().stream()
                        .map(candidate -> normalize(candidate, "<unknown>"))
                        .collect(Collectors.joining(", "));
                final Message message = PreprocessCodes.INCLUDE_NOT_FOUND.template().bind(requestArgument);
                yield diagnostics.build(PreprocessCodes.INCLUDE_NOT_FOUND, site, message)
                        .note("tried: " + candidates)
                        .emitError();
            }
            case ResourceLookup.Denied denied -> diagnostics.error(PreprocessCodes.INCLUDE_DENIED, site,
                    requestArgument, Arg.text("reason", normalize(denied.reason(), "no reason given")));
            case ResourceLookup.Invalid invalid -> diagnostics.error(PreprocessCodes.INVALID_INCLUDE_REQUEST, site,
                    requestArgument, Arg.text("reason", normalize(invalid.reason(), "no reason given")));
        };
    }

    /**
     * Reports a canonical resource already present on the active include stack.
     *
     * <p>One anchored note is emitted for every supplied chain link, outermost first, without elision.
     *
     * @param diagnostics the open collector receiving the error
     * @param site the repeated include request's diagnostic anchor
     * @param resource the canonical resource already on the active stack
     * @param chain the active chain links from the first occurrence through the current frame
     * @return the proof minted for {@code AN0402}
     * @throws NullPointerException if an argument or chain element is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported cycle(@NotNull final Diagnostics diagnostics,
            @NotNull final Span site,
            @NotNull final ResourceId resource,
            @NotNull final List<IncludeLink> chain) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(resource, "resource");
        final List<IncludeLink> links = List.copyOf(Objects.requireNonNull(chain, "chain"));
        final Message message = PreprocessCodes.INCLUDE_CYCLE.template().bind(
                Arg.path("resource", resource.canonical()));
        final DiagnosticBuilder builder = diagnostics.build(PreprocessCodes.INCLUDE_CYCLE, site, message);
        addNotes(builder, links);
        return builder.emitError();
    }

    /**
     * Reports an include that would exceed the structural graph depth limit.
     *
     * <p>Chains through six links are emitted in full. Longer chains retain the first and last three links with one
     * locationless count note between them.
     *
     * @param diagnostics the open collector receiving the error
     * @param site the refused include request's diagnostic anchor
     * @param limit the configured maximum structural depth
     * @param chain the entered links from the root to the current frame
     * @return the proof minted for {@code AN0403}
     * @throws NullPointerException if an argument or chain element is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported depthExceeded(@NotNull final Diagnostics diagnostics,
            @NotNull final Span site,
            final int limit,
            @NotNull final List<IncludeLink> chain) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(site, "site");
        final List<IncludeLink> links = List.copyOf(Objects.requireNonNull(chain, "chain"));
        final Message message = PreprocessCodes.INCLUDE_DEPTH_EXCEEDED.template().bind(Arg.number("limit", limit));
        final DiagnosticBuilder builder = diagnostics.build(PreprocessCodes.INCLUDE_DEPTH_EXCEEDED, site, message);
        if (links.size() <= RETAINED_CHAIN_END * 2) {
            addNotes(builder, links);
        } else {
            addNotes(builder, links.subList(0, RETAINED_CHAIN_END));
            requireSameBuilder(
                    builder,
                    builder.note((links.size() - RETAINED_CHAIN_END * 2)
                            + " intermediate includes are not shown"));
            addNotes(builder, links.subList(links.size() - RETAINED_CHAIN_END, links.size()));
        }
        return builder.emitError();
    }

    /**
     * Converts one external-budget exhaustion into its control diagnostic at an optional include site.
     *
     * @param diagnostics the open collector receiving the error
     * @param failure the sticky budget exhaustion
     * @param site the optional include request anchor
     * @return the proof minted for the exhausted budget dimension
     * @throws NullPointerException if {@code diagnostics} or {@code failure} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported budgetExhausted(@NotNull final Diagnostics diagnostics,
            @NotNull final BudgetExceededException failure,
            @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(failure, "failure");
        return diagnostics.error(
                ControlCodes.of(failure.dimension()),
                site,
                ControlCodes.arguments(failure).toArray(new Arg[0]));
    }

    /**
     * Adds include-chain notes in their supplied order.
     *
     * @param builder the pending error diagnostic
     * @param links the chain slice to append
     */
    private static void addNotes(@NotNull final DiagnosticBuilder builder,
            @NotNull final List<IncludeLink> links) {
        for (final IncludeLink link : links) {
            requireSameBuilder(
                    builder,
                    builder.note(link.directive(), link.resource().canonical() + " is included from here"));
        }
    }

    /**
     * Verifies the fluent diagnostic builder preserves its documented identity.
     *
     * @param expected the builder before a fluent mutation
     * @param actual the returned builder
     * @throws IllegalStateException if a fluent mutation returns another builder
     */
    private static void requireSameBuilder(@NotNull final DiagnosticBuilder expected,
            @NotNull final DiagnosticBuilder actual) {
        if (actual != expected) {
            throw new IllegalStateException("diagnostic builder mutation returned another builder");
        }
    }

    /**
     * Replaces line terminators and supplies a stable placeholder for blank text.
     *
     * <p>The rule intentionally mirrors the private normalization in
     * {@code de.splatgames.aether.nodes.source.resource.SourceReports}: CRLF is replaced before individual CR and LF,
     * each terminator becomes one space, surrounding whitespace is stripped, blank text uses the caller's placeholder,
     * and content is never truncated. Fixes to either copy must be applied to both.
     *
     * @param value the caller-provided text
     * @param blankReplacement the deterministic replacement for blank normalized text
     * @return one-line non-blank text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String normalize(@NotNull final String value, @NotNull final String blankReplacement) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(blankReplacement, "blankReplacement");
        final String oneLine = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').strip();
        return oneLine.isBlank() ? blankReplacement : oneLine;
    }

    /**
     * Describes one entered edge of an active include chain.
     *
     * @param directive the directive in the parent resource
     * @param resource the canonical resource entered by that directive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record IncludeLink(@NotNull Span directive, @NotNull ResourceId resource) {

        /**
         * Validates both chain-link components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IncludeLink {
            Objects.requireNonNull(directive, "directive");
            Objects.requireNonNull(resource, "resource");
        }
    }
}
