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

import java.util.Arrays;
import java.util.Objects;

/**
 * Requests that one root unwind, wait for a contested claim and retry from a fresh task.
 *
 * <p>The stackless signal converts a cross-task waits-for cycle into an ordinary same-task cycle without exposing
 * scheduling to cycle strategies. Suppression is disabled because a signal may be captured at several fan-out levels.
 * Its slot and claim identify the exact execution the root must wait for; frame arrays are defensive copies used only
 * if the retry limit is exhausted. Engines treat the published arrays as read-only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class YieldSignal extends RuntimeException {

    /**
     * Serialization identity for the internal signal representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Contested slot whose claim was observed during cycle detection.
     */
    @NotNull
    public final transient ClaimSlot slot;

    /**
     * Exact contested claim at detection time.
     */
    @NotNull
    public final transient Claim<?> running;

    /**
     * Cross-task cycle frames in head-first traversal order; engines treat the array as read-only.
     */
    @NotNull
    public final transient CycleFrame[] chain;

    /**
     * Detecting task's active root-to-leaf frame snapshot; engines treat the array as read-only.
     */
    @NotNull
    public final transient CycleFrame[] detector;

    /**
     * Creates one immutable, stackless yield request.
     *
     * @param slot the contested slot
     * @param running the claim observed in the slot
     * @param chain the non-empty observed cycle in head-first order
     * @param detector the detecting task's active frames
     * @throws NullPointerException if an argument is {@code null}
     */
    public YieldSignal(@NotNull final ClaimSlot slot,
                       @NotNull final Claim<?> running,
                       @NotNull final CycleFrame[] chain,
                       @NotNull final CycleFrame[] detector) {
        super("a cross-task query cycle requires this task to yield and retry", null, false, false);
        this.slot = Objects.requireNonNull(slot, "slot");
        this.running = Objects.requireNonNull(running, "running");
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(detector, "detector");
        this.chain = Arrays.copyOf(chain, chain.length);
        this.detector = Arrays.copyOf(detector, detector.length);
    }
}
