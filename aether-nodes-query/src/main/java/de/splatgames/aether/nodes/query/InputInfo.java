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
 * Exposes literal input-state metadata to same-package correctness tests and graph rendering.
 *
 * @param state the literal input status word
 * @param changedAt the last changed revision, or zero for an untouched pair
 * @param durability the recorded durability ordinal, or zero without a retained value or loaded absence
 * @author Erik Pförtner
 * @since 0.1.0
 */
record InputInfo(@NotNull String state, long changedAt, int durability) {

    /**
     * Validates the non-null status word.
     *
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    InputInfo {
        Objects.requireNonNull(state, "state");
    }
}
