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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Groups the immutable record values produced by the packet parser.
 *
 * <p>Layout equality identifies the declaration by its name and declaration span. Two declarations with the same
 * spelling remain distinct query keys, while hashing stays constant-time regardless of field count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PacketSyntax {

    /**
     * Prevents construction of the record namespace.
     */
    private PacketSyntax() {
    }

    /**
     * Separates layout names from field names during scope resolution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ns implements Namespace {

        /**
         * Namespace containing structures and packets.
         */
        TYPE,

        /**
         * Namespace containing the fields of one layout.
         */
        FIELD
    }

    // @formatter:off
    // @start region="packetSyntax"
    /**
     * Describes one field exactly as parsed from a layout body.
     *
     * @param type unresolved field-type name
     * @param typeSpan source span of the field-type spelling
     * @param name field name
     * @param nameSpan source span of the field-name spelling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Field(@NotNull Name type, @NotNull Span typeSpan, @NotNull Name name, @NotNull Span nameSpan)
            implements Symbol {

        /**
         * Returns the namespace local to a layout body.
         *
         * @return the field namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return Ns.FIELD;
        }
    }

    /**
     * Describes one structure or packet declaration and its fields.
     *
     * @param name declared type name
     * @param nameSpan source span of the declared name
     * @param packet whether the declaration owns a packet identifier
     * @param packetId non-negative packet identifier, or {@code -1} for a structure or rejected identifier
     * @param idSpan packet-id literal span, or {@code nameSpan} when no literal is present
     * @param fields immutable fields in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Layout(@NotNull Name name, @NotNull Span nameSpan, boolean packet, int packetId, @NotNull Span idSpan,
                  @NotNull List<Field> fields) implements Symbol {

        /**
         * Defensively copies fields and rejects null lists or elements.
         *
         * @throws NullPointerException if a reference component or a field is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Layout {
            fields = List.copyOf(fields);
        }

        /**
         * Compares declaration identity without recursively comparing every field.
         *
         * @param other object to compare
         * @return {@code true} when {@code other} denotes the same source declaration
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Layout layout
                    && this.name.equals(layout.name)
                    && this.nameSpan.equals(layout.nameSpan));
        }

        /**
         * Hashes declaration identity without traversing the field list.
         *
         * @return hash code for the declaration name and declaration span
         */
        @Override
        public int hashCode() {
            return 31 * this.name.hashCode() + this.nameSpan.hashCode();
        }

        /**
         * Returns the namespace shared by packet and structure declarations.
         *
         * @return the type namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return Ns.TYPE;
        }
    }
    // @end
    // @formatter:on
}
