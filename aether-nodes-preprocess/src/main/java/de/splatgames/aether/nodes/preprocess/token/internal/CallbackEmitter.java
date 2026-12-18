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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.token.TokenEmitter;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Applies lifecycle, provenance, limit, and checkpoint rules to procedural token output.
 *
 * <p>The session owns row import and accounting so an overflow remains sticky even when callback code catches the
 * engine's internal unwind signal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackEmitter implements TokenEmitter {

    /**
     * Owning token session.
     */
    @NotNull private final TokenSession session;
    /**
     * Active callback state.
     */
    @NotNull private final TokenSession.CallbackState state;
    /**
     * Matching callback context.
     */
    @NotNull private final CallbackContext context;
    /**
     * Whether the procedural callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active emitter.
     *
     * @param session owning token session
     * @param state active callback state
     * @param context matching callback context
     * @throws NullPointerException if an argument is {@code null}
     */
    CallbackEmitter(@NotNull final TokenSession session,
            @NotNull final TokenSession.CallbackState state,
            @NotNull final CallbackContext context) {
        this.session = Objects.requireNonNull(session, "session");
        this.state = Objects.requireNonNull(state, "state");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Invalidates the emitter after its callback returns.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Copies significant slice tokens with one provenance role.
     *
     * @param tokens compatible slice
     * @param role definition or argument role
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void copy(@NotNull final TokenSlice tokens, @NotNull final SegmentRole role) {
        this.requireValid();
        this.session.emitterCopy(
                this.state, Objects.requireNonNull(tokens, "tokens"),
                Objects.requireNonNull(role, "role"), null);
    }

    /**
     * Copies significant definition tokens, materializing foreign stored inputs when necessary.
     *
     * <p>Unlike {@link #copy(TokenSlice, SegmentRole)}, the input may come from another preprocessing run or from a
     * token buffer not registered in the active source map. Its kind registry must still match the engine vocabulary.
     *
     * @param tokens definition-token slice
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if the definition tokens use another kind registry
     */
    public void copyDefinition(@NotNull final TokenSlice tokens) {
        this.requireValid();
        this.session.emitterCopyDefinition(this.state, Objects.requireNonNull(tokens, "tokens"));
    }

    /**
     * Copies significant slice tokens with a resolution override.
     *
     * @param tokens compatible slice
     * @param role definition or argument role
     * @param resolvedAt live resolution location
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void copyResolvedAt(@NotNull final TokenSlice tokens,
            @NotNull final SegmentRole role,
            @NotNull final Span resolvedAt) {
        this.requireValid();
        this.session.emitterCopy(
                this.state, Objects.requireNonNull(tokens, "tokens"),
                Objects.requireNonNull(role, "role"), Objects.requireNonNull(resolvedAt, "resolvedAt"));
    }

    /**
     * Appends one validated synthesized token.
     *
     * @param kind expected significant token kind
     * @param spelling exact spelling
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void synthesized(@NotNull final SyntaxKind kind, @NotNull final String spelling) {
        this.requireValid();
        this.session.emitterSynthesized(
                this.state, Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(spelling, "spelling"));
    }

    /**
     * Polls cancellation and the external budget without charging a step.
     */
    @Override
    public void checkpoint() {
        this.requireValid();
        this.session.callbackCheckpoint(this.state);
    }

    /**
     * Returns the number of tokens appended so far.
     *
     * @return emitted token count
     */
    @Override
    public int emitted() {
        this.requireValid();
        return this.session.callbackEmitted(this.state);
    }

    /**
     * Rejects use after callback completion or sticky session failure.
     *
     * @throws IllegalStateException if the callback has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("token emitter is no longer valid");
        }
        this.context.requireValid();
    }
}
