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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Tracks one explicit-stack frame of deep memo verification.
 *
 * <p>The captured verified revision remains the comparison baseline even as checked dependencies advance to the current
 * snapshot revision. Verification entries do not consume provider-depth budget.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VerifyEntry extends ActiveEntry {

    /**
     * Previous memo being verified under the running claim.
     */
    @NotNull
    final Memo memo;

    /**
     * Memo verification revision captured before traversal began.
     */
    final long verifiedBefore;

    /**
     * Next dependency index to inspect.
     */
    int depIndex;

    /**
     * Creates one verification cursor at its first dependency.
     *
     * @param slot the claimed query slot
     * @param task the owning task
     * @param index the task-local stack position
     * @param claim the exact installed running claim
     * @param memo the previous memo being verified
     * @throws NullPointerException if a reference argument is {@code null}
     */
    VerifyEntry(@NotNull final QuerySlot slot, @NotNull final QueryTask task, final int index,
                @NotNull final Running claim, @NotNull final Memo memo) {
        super(slot, task, index, claim);
        this.memo = Objects.requireNonNull(memo, "memo");
        this.verifiedBefore = memo.verifiedAt();
    }
}
