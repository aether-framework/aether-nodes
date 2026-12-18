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
import org.jetbrains.annotations.Nullable;

/**
 * Exposes the volatile state and structural key of one engine-owned query slot.
 *
 * <p>The state is {@code null} while empty, a {@link Claim} while claimed or held, or an engine-defined published
 * value. Engines install claims by compare-and-set and replace them only through a volatile write or compare-and-set
 * by the claim owner's thread. Shared machinery compares state objects by identity only.
 *
 * <p>Implementations are thread-safe for both methods. The key is structural, non-array and stable for the slot's
 * lifetime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Claim
 */
@ApiStatus.Internal
public interface ClaimSlot {

    /**
     * Returns the slot's current state through a volatile read.
     *
     * @return {@code null}, the exact current claim, or an engine-defined published value
     */
    @Nullable
    Object state();

    /**
     * Returns the stable structural key reported to scheduling hooks.
     *
     * @return the non-array slot key
     */
    @NotNull
    Object key();
}
