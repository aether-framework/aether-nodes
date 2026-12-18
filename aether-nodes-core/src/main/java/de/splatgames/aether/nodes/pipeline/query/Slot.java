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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.pipeline.query.engine.ClaimSlot;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;

/**
 * Stores the explicit state machine for one definition-and-key pair.
 *
 * <p>The volatile state is {@code null} when empty, {@link Running} while claimed and {@link Memo} after publication.
 * A VarHandle compare-and-set avoids recursive map-computation callbacks and provides one stable seam for later
 * concurrent waiting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Slot implements ClaimSlot {

    /**
     * VarHandle for atomic transitions of {@link #state}.
     */
    @NotNull
    private static final VarHandle STATE;

    static {
        try {
            STATE = MethodHandles.lookup().findVarHandle(Slot.class, "state", Object.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Identity-addressed query or input definition.
     */
    @NotNull
    final Object definition;

    /**
     * Structural non-array slot key.
     */
    @NotNull
    final Object key;

    /**
     * Empty, running or published state.
     */
    @Nullable
    private volatile Object state;

    /**
     * Creates an empty slot.
     *
     * @param definition the owning query or input definition
     * @param key the structural key
     * @throws NullPointerException if an argument is {@code null}
     */
    Slot(@NotNull final Object definition, @NotNull final Object key) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.key = Objects.requireNonNull(key, "key");
    }

    /**
     * Returns the current volatile state.
     *
     * @return {@code null}, a running claim or a published memo
     */
    @Nullable
    @Contract(pure = true)
    @Override
    public Object state() {
        return this.state;
    }

    /**
     * Returns the structural key used to identify this slot.
     *
     * @return the stable non-array slot key
     */
    @NotNull
    @Override
    public Object key() {
        return this.key;
    }

    /**
     * Atomically claims the expected state.
     *
     * @param expected the expected state, including {@code null}
     * @param update the non-null replacement state
     * @return {@code true} when the transition succeeded
     * @throws NullPointerException if {@code update} is {@code null}
     */
    boolean compareAndSet(@Nullable final Object expected, @NotNull final Object update) {
        return STATE.compareAndSet(this, expected, Objects.requireNonNull(update, "update"));
    }

    /**
     * Publishes or reverts a state with volatile-release semantics.
     *
     * @param update the replacement state, or {@code null} to make the slot empty
     */
    void state(@Nullable final Object update) {
        STATE.setVolatile(this, update);
    }
}
