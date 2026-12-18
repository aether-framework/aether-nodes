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

import de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext;
import de.splatgames.aether.nodes.preprocess.text.TextInvocation;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Implements one callback-scoped procedural invocation view over parsed session data.
 *
 * <p>Argument text comes from the underlying live or pending source even when public spans collapse to the outer call
 * site in a pending detail mode.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackInvocation implements TextInvocation {

    /**
     * Stores immutable parsed invocation data.
     */
    @NotNull
    private final TextSession.InvocationData data;

    /**
     * Stores the matching macro callback context.
     */
    @NotNull
    private final CallbackContext context;

    /**
     * Stores public argument spans computed for the active detail mode.
     */
    @NotNull
    private final List<Span> arguments;

    /**
     * Records whether the procedural callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active invocation view.
     *
     * @param data the parsed invocation data
     * @param context the matching macro context
     * @throws NullPointerException if an argument is {@code null}
     */
    public CallbackInvocation(@NotNull final TextSession.InvocationData data,
            @NotNull final CallbackContext context) {
        this.data = Objects.requireNonNull(data, "data");
        this.context = Objects.requireNonNull(context, "context");
        this.arguments = data.publicArgumentSpans();
    }

    /**
     * Invalidates the view after its procedural callback returns.
     */
    public void invalidate() {
        this.valid = false;
    }

    /**
     * Returns the invoked name.
     *
     * @return the exact case-sensitive name
     */
    @NotNull
    @Override
    public String name() {
        this.requireValid();
        return this.data.name();
    }

    /**
     * Returns the complete public call site.
     *
     * @return the exact or outer call site
     */
    @NotNull
    @Override
    public Span callSite() {
        this.requireValid();
        return this.data.callSite();
    }

    /**
     * Returns public argument spans in positional order.
     *
     * @return the immutable argument spans
     */
    @NotNull
    @Override
    public @Unmodifiable List<Span> arguments() {
        this.requireValid();
        return this.arguments;
    }

    /**
     * Returns exact raw argument text.
     *
     * @param index the zero-based argument index
     * @return the exact trimmed argument text
     */
    @NotNull
    @Override
    public String argumentText(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        this.requireValid();
        return this.data.argumentText(index);
    }

    /**
     * Returns the macro callback context.
     *
     * @return the matching active context
     */
    @NotNull
    @Override
    public TextDirectiveContext context() {
        this.requireValid();
        return this.context;
    }

    /**
     * Rejects use after invalidation or a sticky session stop.
     *
     * @throws IllegalStateException if the callback has ended
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("text invocation is no longer valid");
        }
        this.context.requireValid();
    }
}
