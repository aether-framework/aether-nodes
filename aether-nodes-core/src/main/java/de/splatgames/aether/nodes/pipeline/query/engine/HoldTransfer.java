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

package de.splatgames.aether.nodes.pipeline.query.engine;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Atomically transfers one provisional hold while a fixpoint loop is merged.
 *
 * <p>{@link FixpointLoop#mergeInto(FixpointLoop, HoldTransfer)} invokes the callback on the merging thread once per
 * held slot whose current claim carries a provisional hold owned by the merged loop, after registering the slot with
 * the target loop. The engine replaces {@code expected} atomically with a new claim owned by the task of
 * {@code transferred.loop.owner}, carries {@code transferred} unchanged, and wakes waiters of {@code expected}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixpointLoop#mergeInto(FixpointLoop, HoldTransfer)
 */
@FunctionalInterface
@ApiStatus.Internal
public interface HoldTransfer {

    /**
     * Transfers one exact provisional claim to the target loop.
     *
     * @param slot the held engine slot
     * @param expected the exact claim that currently occupies the slot
     * @param transferred the restamped hold owned by the target loop
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code expected} is no longer the slot state
     */
    void transfer(@NotNull final ClaimSlot slot,
                  @NotNull final Claim<?> expected,
                  @NotNull final ProvisionalHold transferred);
}
