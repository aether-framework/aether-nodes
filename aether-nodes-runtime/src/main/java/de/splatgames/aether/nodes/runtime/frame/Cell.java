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

package de.splatgames.aether.nodes.runtime.frame;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides one mutable reference box for languages that implement flat closures.
 *
 * <p>A display-chain language normally shares captured variables through linked {@link Frame} instances instead. A flat
 * closure may place a cell in an object slot and copy the cell reference into each closure. The value may be
 * {@code null} and may refer to the cell itself.
 *
 * <p>A cell is mutable and confined to one evaluation thread. Instances use identity equality. The bounded string form
 * reveals a stable value-type label and never invokes the value's own string conversion. Hidden and anonymous component
 * types use the literal labels {@code hidden} and {@code anonymous}, including when they occur in arrays, so
 * JVM-generated names do not enter output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Frame
 */
public final class Cell {

    /**
     * Boxed reference, including {@code null}.
     */
    @Nullable
    private Object value;

    /**
     * Creates a cell with an initial reference.
     *
     * @param value the initial reference, including {@code null}
     */
    public Cell(@Nullable final Object value) {
        this.value = value;
    }

    /**
     * Returns the current boxed reference.
     *
     * @return the current value, including {@code null}
     */
    @Nullable
    public Object get() {
        return this.value;
    }

    /**
     * Replaces the boxed reference.
     *
     * @param value the new reference, including {@code null}
     */
    public void set(@Nullable final Object value) {
        this.value = value;
    }

    /**
     * Returns a bounded description that cannot recurse through the boxed value.
     *
     * <p>Named component types contribute their simple class name. Hidden and anonymous component types contribute
     * stable literal labels rather than JVM-generated names. Array dimensions follow the component label.
     *
     * @return the value's stable type label, or {@code null} when the value is absent
     */
    @NotNull
    @Override
    public String toString() {
        final Object current = this.value;
        if (current == null) {
            return "Cell[null]";
        }
        return "Cell[" + typeLabel(current.getClass()) + "]";
    }

    /**
     * Derives a stable type label from the innermost component type and its array dimensions.
     *
     * @param valueClass the runtime type of the boxed value
     * @return the stable label for the value type
     */
    @NotNull
    private static String typeLabel(@NotNull final Class<?> valueClass) {
        Class<?> componentClass = valueClass;
        int dimensions = 0;
        while (componentClass.isArray()) {
            componentClass = componentClass.getComponentType();
            dimensions++;
        }
        final String componentLabel = componentClass.isHidden() ? "hidden"
                : componentClass.isAnonymousClass() ? "anonymous" : componentClass.getSimpleName();
        return componentLabel + "[]".repeat(dimensions);
    }
}
