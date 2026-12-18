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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.source.Span;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Combines a public stash key with the exact nullable anchor used for replacement and stealing.
 *
 * @param key the logical stash kind
 * @param anchor the exact anchor, or {@code null} for a locationless diagnostic
 * @author Erik Pförtner
 * @since 0.1.0
 */
record StashSlot(@NotNull StashKey key, @Nullable Span anchor) {

    /**
     * Rejects a null key while preserving a nullable anchor.
     *
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    StashSlot {
        Objects.requireNonNull(key, "key");
    }
}
