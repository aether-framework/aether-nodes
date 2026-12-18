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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Parses {@code include <request>} lines for structural graph tests and counts calls by canonical resource.
 *
 * <p>LF, CRLF, and CR terminate lines. The parsed value is the ordered list of request texts, and every request anchor
 * spans only the text following {@code include }.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineIncludeLoader implements IncludeLoader<List<String>> {

    /**
     * Stores deterministic callback counts by canonical resource text.
     */
    @NotNull
    private final Map<String, Integer> calls = new TreeMap<>();

    /**
     * Stores the canonical resource whose callback throws, when configured.
     */
    @Nullable
    private String throwingResource;

    /**
     * Stores the exact exception thrown at the configured resource.
     */
    @Nullable
    private RuntimeException thrownFailure;

    /**
     * Stores the canonical resource whose callback requests cancellation, when configured.
     */
    @Nullable
    private String cancellingResource;

    /**
     * Stores the source cancelled at the configured resource.
     */
    @Nullable
    private CancellationSource cancellationSource;

    /**
     * Stores the resource whose parser cancels after constructing its result without polling.
     */
    @Nullable
    private String cancelBeforeReturningResource;

    /**
     * Stores the source cancelled before a configured parser returns its result.
     */
    @Nullable
    private CancellationSource cancelBeforeReturningSource;

    /**
     * Configures one resource callback to throw the supplied exception.
     *
     * @param canonical the canonical resource text
     * @param failure the exact exception to throw
     * @return this loader
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    LineIncludeLoader throwOn(@NotNull final String canonical, @NotNull final RuntimeException failure) {
        this.throwingResource = Objects.requireNonNull(canonical, "canonical");
        this.thrownFailure = Objects.requireNonNull(failure, "failure");
        return this;
    }

    /**
     * Configures one resource callback to cancel and immediately poll the supplied source.
     *
     * @param canonical the canonical resource text
     * @param source the cancellation source to trigger
     * @return this loader
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    LineIncludeLoader cancelOn(@NotNull final String canonical, @NotNull final CancellationSource source) {
        this.cancellingResource = Objects.requireNonNull(canonical, "canonical");
        this.cancellationSource = Objects.requireNonNull(source, "source");
        return this;
    }

    /**
     * Configures one resource callback to cancel after constructing its result without polling before it returns.
     *
     * @param canonical the canonical resource text
     * @param source the cancellation source to trigger
     * @return this loader
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    LineIncludeLoader cancelBeforeReturningWithoutPolling(@NotNull final String canonical,
            @NotNull final CancellationSource source) {
        this.cancelBeforeReturningResource = Objects.requireNonNull(canonical, "canonical");
        this.cancelBeforeReturningSource = Objects.requireNonNull(source, "source");
        return this;
    }

    /**
     * Parses one unit and records its callback count.
     *
     * @param unit the source unit to scan
     * @param diagnostics the unused open collector
     * @param cancellation the signal checked once per line
     * @return request texts and matching include requests in line order
     */
    @NotNull
    @Override
    public IncludeParse<List<String>> parse(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        final ResourceId resource = unit.resource() == null ? ResourceId.virtual(unit.name()) : unit.resource();
        final String canonical = resource.canonical();
        this.calls.merge(canonical, 1, Integer::sum);
        if (canonical.equals(this.throwingResource)) {
            final RuntimeException failure = this.thrownFailure;
            if (failure == null) {
                throw new IllegalStateException("throwing resource has no configured failure");
            }
            throw failure;
        }
        if (canonical.equals(this.cancellingResource)) {
            final CancellationSource source = this.cancellationSource;
            if (source == null) {
                throw new IllegalStateException("cancelling resource has no configured source");
            }
            source.cancel();
            cancellation.checkCancelled();
        }
        final String text = unit.text().asString();
        final List<String> values = new ArrayList<>();
        final List<IncludeRequest> requests = new ArrayList<>();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            cancellation.checkCancelled();
            int lineEnd = lineStart;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\r' && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            if (text.startsWith("include ", lineStart) && lineStart + 8 <= lineEnd) {
                final int requestStart = lineStart + 8;
                final String request = text.substring(requestStart, lineEnd);
                values.add(request);
                requests.add(new IncludeRequest(unit.span(requestStart, lineEnd), request));
            }
            if (lineEnd == text.length()) {
                break;
            }
            lineStart = lineEnd + 1;
            if (text.charAt(lineEnd) == '\r' && lineStart < text.length() && text.charAt(lineStart) == '\n') {
                lineStart++;
            }
        }
        final IncludeParse<List<String>> parsed = new IncludeParse<>(List.copyOf(values), requests);
        if (canonical.equals(this.cancelBeforeReturningResource)) {
            final CancellationSource source = this.cancelBeforeReturningSource;
            if (source == null) {
                throw new IllegalStateException("post-parse cancellation has no configured source");
            }
            source.cancel();
        }
        return parsed;
    }

    /**
     * Returns the number of callbacks for one canonical resource.
     *
     * @param canonical the canonical resource text
     * @return the call count, or zero when the resource was not parsed
     */
    int calls(@NotNull final String canonical) {
        return this.calls.getOrDefault(canonical, 0);
    }
}
