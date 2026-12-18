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
 * Exposes literal red-green metadata to same-package correctness tests without publishing engine internals.
 *
 * @param state {@code "EMPTY"}, {@code "MEMO"}, {@code "EVICTED"} or {@code "RUNNING"}
 * @param changedAt the retained changed revision, or zero without a memo
 * @param verifiedAt the retained verified revision, or zero without a memo
 * @param durability the retained durability ordinal, or zero without a memo
 * @param dependencies the exact recorded dependency count, or zero without a memo
 * @author Erik Pförtner
 * @since 0.1.0
 */
record MemoInfo(@NotNull String state, long changedAt, long verifiedAt, int durability, int dependencies) {

    /**
     * Validates the non-null state label.
     *
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    MemoInfo {
        Objects.requireNonNull(state, "state");
    }
}
