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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.engine.ClaimSlot;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * Publishes the state machine of one input-definition and structural-key pair.
 *
 * <p>The state is an immutable {@link InputState} except while one task owns a {@link LoadClaim}. Readers install
 * loader claims with compare-and-set and publish completion with a volatile write. Writers run only after all snapshots
 * release the revision gate, when every slot has returned to an input state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputSlot extends EngineSlot implements ClaimSlot {

    /**
     * VarHandle used for identity compare-and-set publication.
     */
    @NotNull
    private static final VarHandle STATE;

    static {
        try {
            STATE = MethodHandles.lookup().findVarHandle(InputSlot.class, "state", Object.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Immutable input state or an active loader claim.
     */
    @NotNull
    private volatile Object state = InputState.NEVER_SET;

    /**
     * Creates a never-set input slot.
     *
     * @param input the identity-addressed input definition
     * @param key the validated structural key
     */
    InputSlot(@NotNull final InputDef<?, ?> input, @NotNull final Object key) {
        super(input, key);
    }

    /**
     * Returns the current volatile input state or loader claim.
     *
     * @return an immutable input state or active loader claim
     */
    @NotNull
    @Override
    public Object state() {
        return this.state;
    }

    /**
     * Returns the stable structural key exposed to the shared wait graph.
     *
     * @return the non-array key retained by the slot
     */
    @NotNull
    @Override
    public Object key() {
        return this.key;
    }

    /**
     * Performs one identity compare-and-set transition.
     *
     * @param expected the exact non-null expected state
     * @param update the non-null replacement state
     * @return {@code true} when the transition won
     */
    boolean compareAndSet(@NotNull final Object expected, @NotNull final Object update) {
        return STATE.compareAndSet(this, expected, update);
    }

    /**
     * Publishes a terminal state with volatile semantics.
     *
     * @param update the non-null immutable input state
     */
    void setVolatile(@NotNull final Object update) {
        STATE.setVolatile(this, update);
    }

    /**
     * Returns the erased input definition that owns the slot table.
     *
     * @return the identity-addressed input definition
     */
    @NotNull
    InputDef<?, ?> input() {
        return (InputDef<?, ?>) this.definition;
    }
}
