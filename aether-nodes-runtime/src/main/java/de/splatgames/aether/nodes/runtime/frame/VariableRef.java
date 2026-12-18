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
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the result of resolving one variable name from a lexical slot scope.
 *
 * <p>A local reference addresses the current function frame. A captured reference follows a fixed number of function
 * frame parent links before addressing a slot. An unresolved reference retains the name so the language can report its
 * own diagnostic. The permitted result set is closed forever, and every variant is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SlotScope#resolve(String)
 * @see Frame#parent(int)
 */
public sealed interface VariableRef permits VariableRef.Local, VariableRef.Captured, VariableRef.Unresolved {

    /**
     * Addresses a slot in the current function frame.
     *
     * <p>The hash is deterministic across JVM runs and distinguishes every kind-slot pair in the supported range.
     *
     * @param kind the slot's storage space
     * @param slot the zero-based slot number in that storage space
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Frame
     */
    record Local(@NotNull SlotKind kind,
                 @Range(from = 0, to = SlotScope.MAX_SLOTS - 1) int slot) implements VariableRef {

        /**
         * Validates the storage kind and supported slot range.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Local {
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
            return object instanceof Local local
                    && this.slot == local.slot()
                    && this.kind == local.kind();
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
     * Addresses a slot in an enclosing function frame.
     *
     * <p>{@code depth} is the number of function boundaries crossed during resolution and is passed directly to
     * {@link Frame#parent(int)}. Blocks do not increase it. The hash is deterministic across JVM runs and is injective
     * for depths below {@code 32768} across the complete slot and kind ranges.
     *
     * @param depth the positive number of enclosing function frames to follow
     * @param kind the slot's storage space in the declaring frame
     * @param slot the zero-based slot number in that storage space
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Frame#parent(int)
     */
    record Captured(@Range(from = 1, to = SlotScope.MAX_FUNCTION_DEPTH) int depth,
                    @NotNull SlotKind kind,
                    @Range(from = 0, to = SlotScope.MAX_SLOTS - 1) int slot) implements VariableRef {

        /**
         * Validates the function depth, storage kind and supported slot range.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code depth} is outside {@code 1..65535} or {@code slot} is outside
         *         {@code 0..65535}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Captured {
            if (depth < 1 || depth > SlotScope.MAX_FUNCTION_DEPTH) {
                throw new IllegalArgumentException("depth must be in 1..65535: " + depth);
            }
            Objects.requireNonNull(kind, "kind");
            if (slot < 0 || slot >= SlotScope.MAX_SLOTS) {
                throw new IllegalArgumentException("slot must be in 0..65535: " + slot);
            }
        }

        /**
         * Compares the function depth, storage kind and slot number component-wise.
         *
         * @param object the value to compare with
         * @return {@code true} exactly when the other value has the same components
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            if (this == object) {
                return true;
            }
            return object instanceof Captured captured
                    && this.depth == captured.depth()
                    && this.slot == captured.slot()
                    && this.kind == captured.kind();
        }

        /**
         * Returns a deterministic hash formed from the depth, slot and kind ordinal.
         *
         * @return {@code (depth << 17) | (slot << 1) | kind.ordinal()}
         */
        @Override
        public int hashCode() {
            return (this.depth << 17) | (this.slot << 1) | this.kind.ordinal();
        }
    }

    /**
     * Retains a name that no visible scope declared.
     *
     * @param name the unresolved name
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SlotScope#resolve(String)
     */
    record Unresolved(@NotNull String name) implements VariableRef {

        /**
         * Rejects a null unresolved name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unresolved {
            Objects.requireNonNull(name, "name");
        }
    }
}
