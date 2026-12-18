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

package de.splatgames.aether.nodes.driver.build.internal;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Marks the deterministic-interface violation that maps specifically to {@code AN0857}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnorderedCollectionException extends IllegalArgumentException {

    /**
     * Serialization version for the internal exception shape.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Most recently written field name, or {@code <none>}.
     */
    @NotNull
    private final String field;

    /**
     * Creates a rejection naming the collection implementation and field.
     *
     * @param collectionClass unordered collection implementation name
     * @param field most recent field name
     * @throws NullPointerException if an argument is {@code null}
     */
    UnorderedCollectionException(@NotNull final String collectionClass, @NotNull final String field) {
        super("unordered collection " + Objects.requireNonNull(collectionClass, "collectionClass")
                + " at field " + Objects.requireNonNull(field, "field"));
        this.field = field;
    }

    /**
     * Returns the field used by the dedicated diagnostic.
     *
     * @return field name or {@code <none>}
     */
    @NotNull
    String field() {
        return this.field;
    }
}
