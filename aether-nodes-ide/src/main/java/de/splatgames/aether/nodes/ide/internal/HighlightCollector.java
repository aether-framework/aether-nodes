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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightSink;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Validates semantic provider emissions and records them as layer-one paint operations.
 *
 * <p>The collector is confined to one provider call. Closing it invalidates further emissions while retaining an
 * immutable snapshot of already accepted non-empty tokens for normalization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HighlightCollector implements HighlightSink {

    /**
     * Cancellation polling mask for every 1,024 accepted emissions.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Length of the current file text.
     */
    private final int textLength;

    /**
     * Language legend used to validate kinds.
     */
    @NotNull
    private final HighlightLegend legend;

    /**
     * Snapshot cancellation polled during emission.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Accepted non-empty semantic paint operations.
     */
    @NotNull
    private final List<HighlightNormalizer.Painted> tokens = new ArrayList<>();

    /**
     * Number of validated emissions including dropped empty ranges.
     */
    private int accepted;

    /**
     * Next non-empty semantic emission order.
     */
    private int order;

    /**
     * Whether the provider call remains active.
     */
    private boolean active = true;

    /**
     * Creates a collector for one current file and language legend.
     *
     * @param textLength the non-negative UTF-16 text length
     * @param legend the language highlight legend
     * @param cancellation the request-and-revision cancellation token
     * @throws NullPointerException if an object argument is {@code null}
     * @throws IllegalArgumentException if {@code textLength} is negative
     */
    public HighlightCollector(final int textLength, @NotNull final HighlightLegend legend,
                              @NotNull final Cancellation cancellation) {
        if (textLength < 0) {
            throw new IllegalArgumentException("textLength must not be negative: " + textLength);
        }
        this.textLength = textLength;
        this.legend = Objects.requireNonNull(legend, "legend");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Validates and records one semantic token.
     *
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @param kind the registered highlight kind
     * @param modifiers the standard modifier mask
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the range is invalid or outside the text, the kind is unregistered or the
     *                                  modifier mask contains an unsupported bit
     * @throws IllegalStateException if the provider call has ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public void token(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                      @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                      @NotNull final HighlightKind kind,
                      @Range(from = 0, to = HighlightModifier.ALL_MASK) final int modifiers) {
        this.ensureActive();
        Objects.requireNonNull(kind, "kind");
        if (start < 0 || end < start || end > this.textLength) {
            throw new IllegalArgumentException(
                    "highlight range " + start + ".." + end + " is outside text length " + this.textLength);
        }
        if ((modifiers & ~HighlightModifier.ALL_MASK) != 0) {
            throw new IllegalArgumentException("invalid highlight modifier mask " + modifiers);
        }
        if (!this.legend.contains(kind)) {
            throw new IllegalArgumentException("highlight kind is not registered in the language legend: " + kind);
        }
        if ((this.accepted++ & POLL_MASK) == 0) {
            this.cancellation.checkCancelled();
        }
        if (start == end) {
            return;
        }
        this.tokens.add(new HighlightNormalizer.Painted(start, end, kind, modifiers, 1, this.order++));
    }

    /**
     * Marks the provider call complete and rejects later emissions.
     */
    void close() {
        this.active = false;
    }

    /**
     * Returns an immutable snapshot of accepted non-empty paint operations.
     *
     * @return semantic operations in emission order
     */
    @NotNull
    @Unmodifiable
    List<HighlightNormalizer.Painted> tokens() {
        return List.copyOf(this.tokens);
    }

    /**
     * Rejects emission after provider return.
     *
     * @throws IllegalStateException if the collector is closed
     */
    private void ensureActive() {
        if (!this.active) {
            throw new IllegalStateException("the highlight sink is no longer active");
        }
    }
}
