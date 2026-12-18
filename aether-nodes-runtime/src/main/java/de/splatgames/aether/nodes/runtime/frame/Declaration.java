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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes whether a scope declaration allocated a slot or repeated a name in the same lexical scope.
 *
 * <p>The permitted result set is closed forever so language compilers may handle declarations with an exhaustive
 * switch. Both result records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SlotScope#declare(String, Span, SlotKind)
 */
public sealed interface Declaration permits Declaration.Declared, Declaration.Duplicate {

    /**
     * Identifies the newly allocated slot in its function layout.
     *
     * <p>The hash is deterministic across JVM runs and distinguishes every kind-slot pair in the supported range.
     *
     * @param kind the storage space containing the slot
     * @param slot the zero-based slot number in that storage space
     * @author Erik Pförtner
     * @since 0.1.0
     * @see FrameLayout
     */
    record Declared(@NotNull SlotKind kind,
                    @Range(from = 0, to = SlotScope.MAX_SLOTS - 1) int slot) implements Declaration {

        /**
         * Validates the storage kind and supported slot range.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Declared {
            Objects.requireNonNull(kind, "kind");
            if (slot < 0 || slot >= SlotScope.MAX_SLOTS) {
                throw new IllegalArgumentException("slot must be in 0..65535: " + slot);
            }
        }

        /**
         * Compares the storage kind and slot number component-wise.
         *
         * @param object the value to compare with
         * @return {@code true} exactly when the other value has the same components
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            if (this == object) {
                return true;
            }
            return object instanceof Declared declared
                    && this.slot == declared.slot()
                    && this.kind == declared.kind();
        }

        /**
         * Returns a deterministic, collision-free hash for the supported kind-slot pairs.
         *
         * @return {@code (slot << 1) | kind.ordinal()}
         */
        @Override
        public int hashCode() {
            return (this.slot << 1) | this.kind.ordinal();
        }
    }

    /**
     * Reports that the same lexical scope already owns the requested name.
     *
     * <p>The previous span may be absent when the language did not retain a declaration location. The attempted
     * declaration does not consume a slot.
     *
     * @param name the duplicate name
     * @param previous the first declaration's span, or {@code null} when unknown
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SlotScope#declare(String, Span, SlotKind)
     */
    record Duplicate(@NotNull String name, @Nullable Span previous) implements Declaration {

        /**
         * Rejects a null name while allowing an unknown previous location.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Duplicate {
            Objects.requireNonNull(name, "name");
        }
    }
}
