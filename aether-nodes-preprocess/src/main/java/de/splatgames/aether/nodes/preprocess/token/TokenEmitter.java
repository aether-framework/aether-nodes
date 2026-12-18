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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Receives output from one procedural token macro.
 *
 * <p>Copy operations append significant tokens only. Slices must originate in the current run's row inputs or in a
 * token buffer whose source-unit instance is live in the run. A copied row retains its hide set; token-buffer rows
 * begin with the empty hide set. Synthesized spellings must lex as exactly one configured significant token of the
 * supplied kind. Every append counts against the invocation output limit and reports {@code AN0482} when crossed.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An emitter is valid only during its procedural callback and is confined to the run's caller thread. Later use throws
 * {@link IllegalStateException}. A callback that catches an overflow signal cannot clear it; every subsequent operation
 * propagates the sticky stop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProceduralMacro
 */
@ApiStatus.NonExtendable
public interface TokenEmitter {

    /**
     * Appends significant tokens with definition or argument provenance.
     *
     * @param tokens the compatible immutable slice to copy
     * @param role {@link SegmentRole#DEFINITION} or {@link SegmentRole#ARGUMENT}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the slice is foreign or {@code role} is synthesized
     * @throws IllegalStateException if the callback has ended
     */
    void copy(@NotNull final TokenSlice tokens, @NotNull final SegmentRole role);

    /**
     * Appends significant tokens with a full-provenance resolved-at override.
     *
     * <p>Flattened and absent provenance drop the override because resolved hygiene requires full detail.
     *
     * @param tokens the compatible immutable slice to copy
     * @param role {@link SegmentRole#DEFINITION} or {@link SegmentRole#ARGUMENT}
     * @param resolvedAt the live source location used for resolution
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the slice or span is foreign, or {@code role} is synthesized
     * @throws IllegalStateException if the callback has ended
     */
    void copyResolvedAt(@NotNull final TokenSlice tokens,
            @NotNull final SegmentRole role,
            @NotNull final Span resolvedAt);

    /**
     * Appends one validated synthesized token stored in the session scratch unit.
     *
     * @param kind the significant non-EOF token kind from the engine vocabulary
     * @param spelling text that lexes as exactly one token of {@code kind}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the kind is invalid or the spelling does not lex as that one token
     * @throws IllegalStateException if the callback has ended
     */
    void synthesized(@NotNull final SyntaxKind kind, @NotNull final String spelling);

    /**
     * Polls cancellation and the external budget without charging a preprocessing step.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the callback has ended
     */
    void checkpoint();

    /**
     * Returns the number of tokens appended by the callback so far.
     *
     * @return the non-negative emitted token count
     * @throws IllegalStateException if the callback has ended
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int emitted();
}
