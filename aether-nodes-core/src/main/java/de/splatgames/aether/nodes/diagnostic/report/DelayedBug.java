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
 * Captures a possible host defect that is emitted only when no ordinary error explains the failed path.
 *
 * @param span the optional source location
 * @param reason the literal defect description
 * @param creationSite the optional recording frame
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DelayedBug(@Nullable Span span, @NotNull String reason, @Nullable String creationSite) {

    /**
     * Rejects a null reason while permitting locationless and untracked records.
     *
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    DelayedBug {
        Objects.requireNonNull(reason, "reason");
    }
}
