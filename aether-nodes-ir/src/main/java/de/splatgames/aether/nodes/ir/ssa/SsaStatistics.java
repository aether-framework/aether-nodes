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

package de.splatgames.aether.nodes.ir.ssa;

import org.jetbrains.annotations.Range;

/**
 * Reports the work performed by one completed SSA builder.
 *
 * <p>Created parameters include parameters removed again as trivial. Removed parameters count only simplifications
 * performed during construction; a later {@link SsaMinimizer} call has its own return count. Undefined reads count
 * calls to {@link SsaHooks#undefined(Object, de.splatgames.aether.nodes.ir.cfg.BlockId,
 * de.splatgames.aether.nodes.ir.cfg.Cfg)}.
 *
 * <p>Instances are immutable and safe to share between threads.
 *
 * @param parametersCreated the number of block parameters allocated by the builder
 * @param parametersRemoved the number of trivial block parameters removed by the builder
 * @param undefinedReads the number of reads delegated to the undefined-value hook
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SsaBuilder#finish()
 */
public record SsaStatistics(@Range(from = 0, to = Integer.MAX_VALUE) int parametersCreated,
        @Range(from = 0, to = Integer.MAX_VALUE) int parametersRemoved,
        @Range(from = 0, to = Integer.MAX_VALUE) int undefinedReads) {

    /**
     * Validates that every counter is non-negative.
     *
     * @throws IllegalArgumentException if a counter is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SsaStatistics {
        if (parametersCreated < 0) {
            throw new IllegalArgumentException("parametersCreated must not be negative: " + parametersCreated);
        }
        if (parametersRemoved < 0) {
            throw new IllegalArgumentException("parametersRemoved must not be negative: " + parametersRemoved);
        }
        if (undefinedReads < 0) {
            throw new IllegalArgumentException("undefinedReads must not be negative: " + undefinedReads);
        }
    }
}
