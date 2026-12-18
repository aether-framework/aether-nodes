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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.TextEmitter;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Applies lifecycle, provenance, limit, and checkpoint rules to procedural macro output.
 *
 * <p>The session owns the actual append logic so a swallowed internal overflow signal leaves sticky state that the
 * macro invocation observes after the callback returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackEmitter implements TextEmitter {

    /**
     * Stores the owning session.
     */
    @NotNull
    private final TextSession session;

    /**
     * Stores parsed source and argument data.
     */
    @NotNull
    private final TextSession.InvocationData data;

    /**
     * Stores the per-invocation output accumulator.
     */
    @NotNull
    private final TextSession.InvocationBuild build;

    /**
     * Stores the matching callback context.
     */
    @NotNull
    private final CallbackContext context;

    /**
     * Records whether the procedural callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active emitter.
     *
     * @param session the owning session
     * @param data the parsed invocation data
     * @param build the per-invocation accumulator
     * @param context the matching callback context
     * @throws NullPointerException if an argument is {@code null}
     */
    public CallbackEmitter(@NotNull final TextSession session,
            @NotNull final TextSession.InvocationData data,
            @NotNull final TextSession.InvocationBuild build,
            @NotNull final CallbackContext context) {
        this.session = Objects.requireNonNull(session, "session");
        this.data = Objects.requireNonNull(data, "data");
        this.build = Objects.requireNonNull(build, "build");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Invalidates the emitter after its callback returns.
     */
    public void invalidate() {
        this.valid = false;
    }

    /**
     * Appends one live copied span.
     *
     * @param origin the source span
     * @param role definition or argument provenance
     */
    @Override
    public void copy(@NotNull final Span origin, @NotNull final SegmentRole role) {
        this.requireValid();
        this.session.emitterCopy(this.build, origin, role);
    }

    /**
     * Appends unanchored synthesized text.
     *
     * @param text the output text
     */
    @Override
    public void text(@NotNull final String text) {
        this.requireValid();
        this.session.emitterText(this.build, text, null);
    }

    /**
     * Appends anchored synthesized text.
     *
     * @param text the output text
     * @param anchor the live source anchor
     * @throws NullPointerException if {@code text} or {@code anchor} is {@code null}
     */
    @Override
    public void text(@NotNull final String text, @NotNull final Span anchor) {
        this.requireValid();
        this.session.emitterText(this.build, text, Objects.requireNonNull(anchor, "anchor"));
    }

    /**
     * Appends one exact raw invocation argument.
     *
     * @param index the zero-based argument index
     */
    @Override
    public void argument(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        this.requireValid();
        this.session.emitterArgument(this.build, this.data, index);
    }

    /**
     * Polls cancellation and the external budget deadline without charging a step.
     */
    @Override
    public void checkpoint() {
        this.requireValid();
        this.session.checkpoint(this.data.callSite());
    }

    /**
     * Rejects use after invalidation or session stop.
     *
     * @throws IllegalStateException if the callback has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("text emitter is no longer valid");
        }
        this.context.requireValid();
    }
}
