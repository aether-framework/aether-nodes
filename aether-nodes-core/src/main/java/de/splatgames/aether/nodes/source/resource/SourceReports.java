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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Converts source-layer failure values into stable framework diagnostics.
 *
 * <h2>Usage</h2>
 * A host reports both failed loading and successful decoding that replaced malformed input through the same collector:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=reportLoadFailure :
 * final Diagnostics diagnostics = Diagnostics.create();
 * final SourceMap sources = SourceMap.create();
 * final LoadResult result = SourceLoader.strict().load(file);
 * switch (result) {
 *     case LoadResult.Loaded loaded -> {
 *         SourceReports.loaded(diagnostics, loaded, null);
 *         sources.addRoot(loaded.text(), ResourceId.file(file));
 *     }
 *     case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
 * }
 * return diagnostics.finish().all().stream()
 *         .map(diagnostic -> diagnostic.message().toPlainString())
 *         .toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Every non-null site is used verbatim as the diagnostic anchor. The conversion does not validate that a span belongs
 * to the source map later used by a renderer; callers must keep the collector and anchor in the same source-map
 * lineage. A foreign span is accepted but cannot be resolved correctly by that renderer.
 *
 * <p>Caller-provided text is normalized for a one-line headline or note. Each CRLF, CR or LF sequence becomes one
 * space, then leading and trailing whitespace is stripped. A blank source or environment name becomes
 * {@code <unnamed>}, a blank request, resource identity or candidate becomes {@code <unknown>}, a blank loading detail
 * becomes {@code no detail}, and a blank reason becomes {@code no reason given}. Text is never truncated. Success
 * variants passed to a failure-only conversion are API misuse and produce {@link IllegalArgumentException} without
 * emitting a diagnostic.
 *
 * <p>Each emitted diagnostic delegates to the supplied {@link Diagnostics}. Its severity policy, deduplication,
 * limits, speculation buffering and lint policy therefore apply unchanged. A finished or joined collector rejects an
 * emission attempt with {@link IllegalStateException}; a successful load without replacement performs no emission.
 *
 * <h2>Thread safety</h2>
 * The conversion entry points hold no state. Thread confinement follows the supplied single-threaded collector.
 *
 * <h2>Performance</h2>
 * Each conversion except {@link #limitExceeded(Diagnostics, SourceLimitException)} is linear in the UTF-16 length of
 * the caller-provided text it normalizes. {@link #lookupFailed(Diagnostics, ResourceLookup, String, Span)} includes
 * every candidate and is therefore linear in the combined candidate length; {@code limitExceeded} is constant-time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceCodes
 */
public final class SourceReports {

    /**
     * Prevents instantiation of the conversion entry points.
     */
    private SourceReports() {
    }

    /**
     * Reports one unsuccessful source load.
     *
     * <p>The problem name and detail are normalized as specified by the type contract. A malformed or unmappable input
     * offset is a byte offset, not a UTF-16 source offset. Framework loaders provide a non-negative decoding offset;
     * custom resolvers that cannot do so may pass {@code -1}, which is rendered unchanged. An unexpected byte-order
     * mark adds help describing the two supported remedies.
     *
     * @param diagnostics the open collector receiving the error
     * @param problem the loading failure to convert
     * @param site the optional diagnostic anchor, used verbatim
     * @return the non-null proof minted for the error
     * @throws NullPointerException if {@code diagnostics} or {@code problem} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported loadFailed(@NotNull final Diagnostics diagnostics,
                                           @NotNull final LoadProblem problem,
                                           @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(problem, "problem");
        final String name = normalize(problem.name(), "<unnamed>");
        final String detail = normalize(problem.detail(), "no detail");
        return switch (problem.kind()) {
            case IO -> diagnostics.error(SourceCodes.CANNOT_READ, site,
                    Arg.path("name", name), Arg.text("reason", detail));
            case TOO_LARGE -> diagnostics.error(SourceCodes.SOURCE_TOO_LARGE, site,
                    Arg.path("name", name), Arg.text("reason", detail));
            case MALFORMED_INPUT -> diagnostics.error(SourceCodes.MALFORMED_INPUT, site,
                    Arg.path("name", name), Arg.number("offset", problem.byteOffset()),
                    Arg.text("reason", detail));
            case UNMAPPABLE_CHARACTER -> diagnostics.error(SourceCodes.UNMAPPABLE_CHARACTER, site,
                    Arg.path("name", name), Arg.number("offset", problem.byteOffset()),
                    Arg.text("reason", detail));
            case UNEXPECTED_BYTE_ORDER_MARK -> {
                final Message message = SourceCodes.UNEXPECTED_BYTE_ORDER_MARK.template().bind(
                        Arg.path("name", name), Arg.text("reason", detail));
                yield diagnostics.build(SourceCodes.UNEXPECTED_BYTE_ORDER_MARK, site, message)
                        .help("save the file in the configured charset, or configure the charset named by the mark")
                        .emitError();
            }
        };
    }

    /**
     * Reports replacement of malformed input in a successfully loaded source.
     *
     * <p>No diagnostic is emitted when replacement did not occur. When it did occur, {@code AN0005} uses the source
     * name and {@link java.nio.charset.Charset#name()} of the charset actually selected by the loader. The return is
     * {@code null} either when no replacement occurred or when reporting policy keeps the warning below error
     * severity. A non-null value proves an effective error; it is not a replacement flag.
     *
     * @param diagnostics the open collector receiving the warning
     * @param loaded the successful loading result to inspect
     * @param site the optional diagnostic anchor, used verbatim
     * @return a proof when policy promotes the warning to an error, otherwise {@code null}
     * @throws NullPointerException if {@code diagnostics} or {@code loaded} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined and replacement occurred
     */
    @Nullable
    public static ErrorReported loaded(@NotNull final Diagnostics diagnostics,
                                       @NotNull final LoadResult.Loaded loaded,
                                       @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(loaded, "loaded");
        if (!loaded.replacedMalformedInput()) {
            return null;
        }
        return diagnostics.report(SourceCodes.MALFORMED_INPUT_REPLACED, site,
                Arg.path("name", normalize(loaded.text().name(), "<unnamed>")),
                Arg.type("charset", loaded.charset().name()));
    }

    /**
     * Reports one stackless source-limit abort at its recorded site.
     *
     * <p>The six frozen source-limit dimensions map to {@code AN0010}-{@code AN0015}. Unit-length and total-length
     * failures report both the rejected character count and configured limit. Unit-id exhaustion adds help to start a
     * fresh source-map lineage. The exception's optional site is used verbatim and a null site produces an unanchored
     * diagnostic without labels.
     *
     * @param diagnostics the open collector receiving the error
     * @param failure the source-limit abort to convert
     * @return the non-null proof minted for the error
     * @throws NullPointerException if {@code diagnostics} or {@code failure} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported limitExceeded(@NotNull final Diagnostics diagnostics,
                                              @NotNull final SourceLimitException failure) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(failure, "failure");
        return switch (failure.limit()) {
            case UNITS -> diagnostics.error(SourceCodes.TOO_MANY_SOURCE_UNITS, failure.site(),
                    Arg.number("limit", failure.maximum()));
            case ALLOCATED_IDS -> {
                final Message message = SourceCodes.SOURCE_IDS_EXHAUSTED.template().bind(
                        Arg.number("limit", failure.maximum()));
                yield diagnostics.build(SourceCodes.SOURCE_IDS_EXHAUSTED, failure.site(), message)
                        .help("start a new source map lineage")
                        .emitError();
            }
            case UNIT_LENGTH -> diagnostics.error(SourceCodes.SOURCE_UNIT_TOO_LONG, failure.site(),
                    Arg.number("actual", failure.actual()), Arg.number("limit", failure.maximum()));
            case TOTAL_LENGTH -> diagnostics.error(SourceCodes.TOTAL_SOURCE_TOO_LONG, failure.site(),
                    Arg.number("actual", failure.actual()), Arg.number("limit", failure.maximum()));
            case INCLUDE_DEPTH -> diagnostics.error(SourceCodes.INCLUDE_DEPTH_EXCEEDED, failure.site(),
                    Arg.number("limit", failure.maximum()));
            case EXPANSION_DEPTH -> diagnostics.error(SourceCodes.EXPANSION_DEPTH_EXCEEDED, failure.site(),
                    Arg.number("limit", failure.maximum()));
        };
    }

    /**
     * Reports an unsuccessful resource lookup.
     *
     * <p>For example:
     * <!-- @formatter:off -->
     * {@snippet lang=java id=reportLookupFailure :
     * final Diagnostics diagnostics = Diagnostics.create();
     * final ResourceLookup lookup = resolver.resolve(request, null);
     * if (!(lookup instanceof ResourceLookup.Found)) {
     *     SourceReports.lookupFailed(diagnostics, lookup, request, null);
     * }
     * return diagnostics.finish().all().stream()
     *         .map(diagnostic -> diagnostic.message().toPlainString())
     *         .toList();
     * }
     * <!-- @formatter:on -->
     *
     * <p>A not-found result preserves candidate order in one locationless note and omits that note for an empty list.
     * Candidate text is normalized under the type contract. Work is linear in the combined candidate length. Its
     * formatting intentionally duplicates
     * {@code de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting#lookupFailed}; changes apply to both.
     *
     * @param diagnostics the open collector receiving the error
     * @param lookup the not-found, denied or invalid outcome
     * @param request the caller's resource request
     * @param site the optional diagnostic anchor, used verbatim
     * @return the non-null proof minted for the error
     * @throws NullPointerException if {@code diagnostics}, {@code lookup} or {@code request} is {@code null}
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
                    yield diagnostics.error(SourceCodes.RESOURCE_NOT_FOUND, site, requestArgument);
                }
                final String candidates = notFound.tried().stream()
                        .map(candidate -> normalize(candidate, "<unknown>"))
                        .collect(Collectors.joining(", "));
                final Message message = SourceCodes.RESOURCE_NOT_FOUND.template().bind(requestArgument);
                yield diagnostics.build(SourceCodes.RESOURCE_NOT_FOUND, site, message)
                        .note("tried: " + candidates)
                        .emitError();
            }
            case ResourceLookup.Denied denied -> diagnostics.error(SourceCodes.RESOURCE_DENIED, site,
                    requestArgument, Arg.text("reason", normalize(denied.reason(), "no reason given")));
            case ResourceLookup.Invalid invalid -> diagnostics.error(SourceCodes.INVALID_RESOURCE_REQUEST, site,
                    requestArgument, Arg.text("reason", normalize(invalid.reason(), "no reason given")));
        };
    }

    /**
     * Reports an unsuccessful directory listing using the directory's canonical identity.
     *
     * <p>The full canonical identity is retained because a display name alone cannot identify nested directories.
     * The operation is constant-time apart from normalizing the two strings already held by the arguments.
     *
     * @param diagnostics the open collector receiving the error
     * @param listing the denied or failed listing outcome
     * @param directory the directory whose listing was requested
     * @param site the optional diagnostic anchor, used verbatim
     * @return the non-null proof minted for the error
     * @throws NullPointerException if {@code diagnostics}, {@code listing} or {@code directory} is {@code null}
     * @throws IllegalArgumentException if {@code listing} is a successful {@link ListingResult.Listed}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported listingFailed(@NotNull final Diagnostics diagnostics,
                                              @NotNull final ListingResult listing,
                                              @NotNull final ResourceId directory,
                                              @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(directory, "directory");
        final Arg resource = Arg.path("resource", normalize(directory.canonical(), "<unknown>"));
        return switch (listing) {
            case ListingResult.Listed listed -> throw new IllegalArgumentException(
                    "listingFailed requires a failed listing, got Listed with " + listed.entries().size()
                            + " entries");
            case ListingResult.Failed failed -> diagnostics.error(SourceCodes.LISTING_FAILED, site,
                    resource, Arg.text("reason", normalize(failed.reason(), "no reason given")));
            case ListingResult.Denied denied -> diagnostics.error(SourceCodes.LISTING_DENIED, site,
                    resource, Arg.text("reason", normalize(denied.reason(), "no reason given")));
        };
    }

    /**
     * Reports policy refusal of an environment-variable lookup.
     *
     * <p>The variable name is rendered as a code token and the denial reason as ordinary text. Both are normalized
     * under the type contract and the optional site is used verbatim.
     *
     * @param diagnostics the open collector receiving the error
     * @param denied the policy-refusal outcome
     * @param name the requested environment-variable name
     * @param site the optional diagnostic anchor, used verbatim
     * @return the non-null proof minted for the error
     * @throws NullPointerException if {@code diagnostics}, {@code denied} or {@code name} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    public static ErrorReported environmentDenied(@NotNull final Diagnostics diagnostics,
                                                  @NotNull final EnvironmentValue.Denied denied,
                                                  @NotNull final String name,
                                                  @Nullable final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(denied, "denied");
        Objects.requireNonNull(name, "name");
        return diagnostics.error(SourceCodes.ENVIRONMENT_DENIED, site,
                Arg.code("name", normalize(name, "<unnamed>")),
                Arg.text("reason", normalize(denied.reason(), "no reason given")));
    }

    /**
     * Replaces line terminators and supplies a stable placeholder for blank text.
     *
     * <p>CRLF is processed before individual CR and LF so each logical terminator becomes exactly one space. Stripping
     * leading and trailing whitespace then prevents a terminal terminator from leaking whitespace into output. The
     * result is deliberately not truncated because user-facing paths and reasons must remain identifiable.
     *
     * <p>The same rule is intentionally duplicated by
     * {@code de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting}; fixes must be applied to both copies.
     *
     * @param value the caller-provided text
     * @param blankReplacement the deterministic value used when normalized text is blank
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
}
