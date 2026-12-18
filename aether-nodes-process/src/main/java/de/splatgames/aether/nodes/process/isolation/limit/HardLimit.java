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

package de.splatgames.aether.nodes.process.isolation.limit;

import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies a hard limit enforced by the host or worker JVM.
 *
 * <p>The enum is immutable and thread-safe. Additional hard-limit kinds may be added in later releases, so a switch
 * requires a {@code default} branch when it must remain source-compatible. Cooperative task budgets use
 * {@link BudgetKind} instead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolationLimits
 * @see IsolationResult.LimitExceeded
 */
public enum HardLimit {

    /**
     * The host deadline passed before an answer, or the worker reported its cooperative deadline.
     */
    WALL_TIME("wall-clock time"),

    /**
     * The worker exited after exhausting its configured Java heap.
     */
    HEAP("heap"),

    /**
     * The worker exited after exhausting metaspace or compressed class space.
     */
    METASPACE("metaspace"),

    /**
     * The worker sent, or the host would send, a message larger than the configured frame limit.
     */
    FRAME_SIZE("message size"),

    /**
     * The worker rejected supplied source text because its source-map limit was exceeded.
     */
    SOURCE_SIZE("source size");

    /**
     * Stores the lower-case phrase inserted into an isolation diagnostic.
     */
    @NotNull
    private final String label;

    /**
     * Creates a kind with its stable human-readable label.
     *
     * @param label the lower-case diagnostic phrase
     */
    HardLimit(@NotNull final String label) {
        this.label = label;
    }

    /**
     * Returns the phrase used to identify the limit in diagnostics.
     *
     * @return the lower-case stable label
     */
    @ApiStatus.Internal
    @NotNull
    public String label() {
        return this.label;
    }
}
