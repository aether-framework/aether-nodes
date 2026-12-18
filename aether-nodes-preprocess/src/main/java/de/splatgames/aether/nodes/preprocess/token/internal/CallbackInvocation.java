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

import de.splatgames.aether.nodes.preprocess.token.MacroInvocation;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements one callback-scoped procedural token-macro invocation.
 *
 * <p>Raw and expanded arguments are materialized lazily into immutable row inputs. The slices remain usable after the
 * callback, while every invocation accessor observes callback lifetime and sticky session state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackInvocation implements MacroInvocation {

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
     * Memoized raw argument slices.
     */
    private final TokenSlice @NotNull [] raw;
    /**
     * Memoized expanded argument slices.
     */
    private final TokenSlice @NotNull [] expanded;
    /**
     * Whether the procedural callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active invocation view.
     *
     * @param session owning token session
     * @param state active callback state
     * @param context matching callback context
     * @throws NullPointerException if an argument is {@code null}
     */
    CallbackInvocation(@NotNull final TokenSession session,
            @NotNull final TokenSession.CallbackState state,
            @NotNull final CallbackContext context) {
        this.session = Objects.requireNonNull(session, "session");
        this.state = Objects.requireNonNull(state, "state");
        this.context = Objects.requireNonNull(context, "context");
        final int count = session.callbackArgumentCount(state);
        this.raw = new TokenSlice[count];
        this.expanded = new TokenSlice[count];
    }

    /**
     * Invalidates the invocation after its callback returns.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Returns the invoked name.
     *
     * @return exact macro name
     */
    @NotNull
    @Override
    public String name() {
        this.requireValid();
        return this.session.callbackName(this.state);
    }

    /**
     * Returns the macro-name location.
     *
     * @return live name span
     */
    @NotNull
    @Override
    public Span nameSpan() {
        this.requireValid();
        return this.session.callbackNameSpan(this.state);
    }

    /**
     * Returns the complete call site when representable as one span.
     *
     * @return live call-site span
     */
    @NotNull
    @Override
    public Span callSite() {
        this.requireValid();
        return this.session.callbackCallSite(this.state);
    }

    /**
     * Returns the collected argument count.
     *
     * @return non-negative argument count
     */
    @Override
    public int argumentCount() {
        this.requireValid();
        return this.raw.length;
    }

    /**
     * Returns one stable raw argument slice.
     *
     * @param index zero-based argument index
     * @return immutable raw argument
     */
    @NotNull
    @Override
    public TokenSlice argument(final int index) {
        this.requireValid();
        Objects.checkIndex(index, this.raw.length);
        TokenSlice result = this.raw[index];
        if (result == null) {
            final RowInput input = this.session.callbackArgument(this.state, index);
            result = TokenSlice.of(input, 0, input.size() - 1);
            this.raw[index] = result;
        }
        return result;
    }

    /**
     * Returns one memoized isolated pre-expansion.
     *
     * @param index zero-based argument index
     * @return immutable expanded argument
     */
    @NotNull
    @Override
    public TokenSlice expandedArgument(final int index) {
        this.requireValid();
        Objects.checkIndex(index, this.expanded.length);
        TokenSlice result = this.expanded[index];
        if (result == null) {
            result = this.session.expandCallback(this.state, this.argument(index), false);
            this.expanded[index] = result;
        }
        return result;
    }

    /**
     * Returns the presented line of the macro name.
     *
     * @return positive presumed line
     */
    @Override
    public int presumedLine() {
        return this.presumedPosition().line();
    }

    /**
     * Returns the presented source name of the macro name.
     *
     * @return presumed source name
     */
    @NotNull
    @Override
    public String presumedName() {
        return this.presumedPosition().name();
    }

    /**
     * Returns the matching callback context.
     *
     * @return active token directive context
     */
    @NotNull
    @Override
    public TokenDirectiveContext context() {
        this.requireValid();
        return this.context;
    }

    /**
     * Computes the presumed source position of the public name location.
     *
     * @return presumed position
     */
    @NotNull
    private PresumedPosition presumedPosition() {
        this.requireValid();
        final Span file = this.session.sources().fileLocation(
                this.session.callbackNameSpan(this.state));
        return this.session.presumedPosition(file.unit(), file.start(), ColumnUnit.UTF16);
    }

    /**
     * Rejects use after callback completion or sticky session failure.
     *
     * @throws IllegalStateException if the callback has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("macro invocation is no longer valid");
        }
        this.session.requireCallback(this.state);
    }
}
