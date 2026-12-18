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

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Keys a buffered operation by definition identity and structural key equality.
 *
 * <p>{@link InputDef} retains identity equality, so the generated record equality implements the required pairing while
 * the enclosing linked map preserves first-insertion order.
 *
 * @param input the identity-addressed input definition
 * @param key the non-array structural key
 * @author Erik Pförtner
 * @since 0.1.0
 */
record InputKey(@NotNull InputDef<?, ?> input, @NotNull Object key) {

    /**
     * Validates the non-null pair retained by the buffer.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    InputKey {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(key, "key");
    }
}
