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

package de.splatgames.aether.nodes.pipeline.query.parity;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one fixed input copied into every fresh parity-test engine.
 *
 * @param <K> the input key type
 * @param <V> the input value type
 * @param input the identity-addressed input definition
 * @param key the non-array structural key
 * @param value the fixed non-null value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record InputSeed<K, V>(@NotNull InputDef<K, V> input, @NotNull K key, @NotNull V value) {

    /**
     * Validates non-null seed components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InputSeed {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
    }
}
