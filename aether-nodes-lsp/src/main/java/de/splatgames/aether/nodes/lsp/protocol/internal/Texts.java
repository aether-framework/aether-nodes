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

package de.splatgames.aether.nodes.lsp.protocol.internal;

import de.splatgames.aether.nodes.json.JsonString;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Renders peer-controlled strings and lists without allowing a value's description to grow with the whole document.
 *
 * <p>String rendering delegates to JSON's escaped, surrogate-safe bounded representation. List rendering includes at
 * most three elements and therefore remains bounded when its elements also have bounded descriptions. Operations are
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Texts {

    /**
     * Maximum number of list elements shown in a description.
     */
    private static final int SHOWN_ELEMENTS = 3;

    /**
     * Prevents construction of the rendering namespace.
     */
    private Texts() {
    }

    /**
     * Renders optional text as bounded escaped JSON text.
     *
     * @param value the optional UTF-16 text
     * @return {@code null} for Java null, otherwise a bounded JSON string literal
     */
    @NotNull
    public static String text(@Nullable final String value) {
        return value == null ? "null" : new JsonString(value).toString();
    }

    /**
     * Renders at most three values from a list in iteration order.
     *
     * @param values the source values
     * @return ordinary list syntax, with a total-count suffix when values were omitted
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    public static String list(@NotNull final List<?> values) {
        Objects.requireNonNull(values, "values");
        final StringBuilder result = new StringBuilder("[");
        final Iterator<?> iterator = values.iterator();
        int shown = 0;
        while (iterator.hasNext() && shown < SHOWN_ELEMENTS) {
            if (shown > 0) {
                result.append(", ");
            }
            result.append(iterator.next());
            shown++;
        }
        if (iterator.hasNext()) {
            if (shown > 0) {
                result.append(", ");
            }
            result.append("...(").append(values.size()).append(" items)");
        }
        return result.append(']').toString();
    }
}
