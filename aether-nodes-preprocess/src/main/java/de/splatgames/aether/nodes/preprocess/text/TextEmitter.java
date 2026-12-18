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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Receives output from one procedural text macro.
 *
 * <p>Every append contributes UTF-16 characters to the invocation's own output limit. Crossing that limit reports
 * {@code AN0482}; the engine then applies its overflow action. Copied spans must be live in the current source map and
 * cannot use {@link SegmentRole#SYNTHESIZED}. Synthesized text may be unanchored or mapped to a live source span.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An emitter is valid only during the procedural callback that receives it. Calls after the callback, or after the run
 * has stopped, throw {@link IllegalStateException} or the engine's internal abort. Emitters are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProceduralTextMacro
 */
@ApiStatus.NonExtendable
public interface TextEmitter {

    /**
     * Appends a one-to-one copy with explicit definition or argument provenance.
     *
     * @param origin the live source span to copy
     * @param role {@link SegmentRole#DEFINITION} or {@link SegmentRole#ARGUMENT}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the span is not live or {@code role} is synthesized
     * @throws IllegalStateException if the callback has ended
     */
    void copy(@NotNull final Span origin, @NotNull final SegmentRole role);

    /**
     * Appends unanchored synthesized text.
     *
     * @param text the possibly empty text to append
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if the callback has ended
     */
    void text(@NotNull final String text);

    /**
     * Appends synthesized text mapped to a live source anchor.
     *
     * @param text the possibly empty text to append
     * @param anchor the live source span responsible for it
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code anchor} is not live
     * @throws IllegalStateException if the callback has ended
     */
    void text(@NotNull final String text, @NotNull final Span anchor);

    /**
     * Appends the exact raw argument with {@link SegmentRole#ARGUMENT} provenance.
     *
     * @param index the zero-based invocation argument index
     * @throws IndexOutOfBoundsException if {@code index} is outside the argument list
     * @throws IllegalStateException if the callback has ended
     */
    void argument(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Polls cancellation and the external budget deadline without charging a preprocessing step.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the callback has ended
     */
    void checkpoint();
}
