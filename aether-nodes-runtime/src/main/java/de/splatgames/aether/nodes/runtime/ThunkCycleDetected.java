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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports a lazy guest value whose dependency chain requires the same value again.
 *
 * <p>The chain is ordered outermost first and its last entry is the value forced again.
 * {@link de.splatgames.aether.nodes.runtime.lazy.Thunk#force(ExecutionContext) Thunk.force} creates the
 * abort; the value shape is available independently so diagnostics can describe the complete cycle. Instances are
 * immutable, stackless and thread-safe. The chain is omitted by Java serialization and reads back as an empty list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AbortKind#CYCLE
 * @see de.splatgames.aether.nodes.runtime.lazy.Thunk
 */
public final class ThunkCycleDetected extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Dependency chain; Java deserialization leaves the transient field {@code null}.
     */
    @Nullable
    private final transient List<GuestFrame> chain;

    /**
     * Creates a cycle abort from a non-empty dependency chain.
     *
     * @param chain outermost-first entries ending with the value forced again
     * @param trace the guest stack at detection
     * @throws NullPointerException if {@code chain}, an element, or {@code trace} is {@code null}
     * @throws IllegalArgumentException if {@code chain} is empty
     */
    ThunkCycleDetected(@NotNull final List<GuestFrame> chain, @NotNull final GuestStackTrace trace) {
        super(trace);
        Objects.requireNonNull(chain, "chain");
        if (chain.isEmpty()) {
            throw new IllegalArgumentException("chain must not be empty");
        }
        this.chain = List.copyOf(chain);
    }

    /**
     * Returns the outermost-first dependency chain.
     *
     * @return the immutable chain, or an empty list after Java deserialization
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<GuestFrame> chain() {
        return this.chain == null ? List.of() : this.chain;
    }

    /**
     * Returns the cycle classification.
     *
     * @return {@link AbortKind#CYCLE}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.CYCLE;
    }

    /**
     * Returns the cycle diagnostic declaration.
     *
     * @return {@link RuntimeCodes#EVALUATION_CYCLE}
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return RuntimeCodes.EVALUATION_CYCLE;
    }

    /**
     * Binds the repeated value name.
     *
     * @return a fresh one-element argument array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        final List<GuestFrame> available = this.chain();
        final String description = available.isEmpty()
                ? "<unavailable>" : available.get(available.size() - 1).functionName();
        return new Arg[]{Arg.text("description", description)};
    }

    /**
     * Adds one ordered dependency note for every transition after the first entry.
     *
     * @param builder the diagnostic builder
     */
    @Override
    @SuppressWarnings("CheckReturnValue")
    void addDetails(@NotNull final Diagnostic.Builder builder) {
        final List<GuestFrame> available = this.chain();
        for (int index = 1; index < available.size(); index++) {
            final GuestFrame frame = available.get(index);
            final String message = "which requires " + frame.functionName();
            final Span location = frame.location();
            if (location == null) {
                builder.note(message);
            } else {
                builder.note(location, message);
            }
        }
    }
}
