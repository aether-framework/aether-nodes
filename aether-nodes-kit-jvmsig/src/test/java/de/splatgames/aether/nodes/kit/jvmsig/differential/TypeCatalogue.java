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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.util.List;

/**
 * Supplies the fixed JDK and generated types used by the differential declaration generator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeCatalogue {

    /**
     * Fixed type entries in deterministic generator order.
     */
    @NotNull
    private static final List<Entry> ENTRIES = List.of(
            new Entry("java.lang.Object", "java/lang/Object", false, 0),
            new Entry("java.lang.String", "java/lang/String", false, 0),
            new Entry("java.lang.Integer", "java/lang/Integer", false, 0),
            new Entry("java.lang.Number", "java/lang/Number", false, 0),
            new Entry("java.lang.Exception", "java/lang/Exception", false, 0),
            new Entry("java.lang.RuntimeException", "java/lang/RuntimeException", false, 0),
            new Entry("java.io.IOException", "java/io/IOException", false, 0),
            new Entry("java.lang.Comparable", "java/lang/Comparable", true, 1),
            new Entry("java.lang.Runnable", "java/lang/Runnable", true, 0),
            new Entry("java.lang.CharSequence", "java/lang/CharSequence", true, 0),
            new Entry("java.lang.AutoCloseable", "java/lang/AutoCloseable", true, 0),
            new Entry("java.io.Serializable", "java/io/Serializable", true, 0),
            new Entry("java.util.List", "java/util/List", true, 1),
            new Entry("java.util.Collection", "java/util/Collection", true, 1),
            new Entry("java.util.Map", "java/util/Map", true, 2),
            new Entry("java.util.Map.Entry", "java/util/Map$Entry", true, 2),
            new Entry("java.util.function.Function", "java/util/function/Function", true, 2),
            new Entry("gen.Outer", "gen/Outer", false, 1),
            new Entry("gen.Outer.In", "gen/Outer$In", false, 1),
            new Entry("gen.Outer.Nest", "gen/Outer$Nest", false, 1),
            new Entry("gen.GBase", "gen/GBase", false, 1));

    /**
     * Prevents instantiation of the fixed catalogue.
     */
    private TypeCatalogue() {
    }

    /**
     * Returns all entries in stable generator order.
     *
     * @return the unmodifiable entry list
     */
    @Contract(pure = true)
    @NotNull
    static List<Entry> entries() {
        return ENTRIES;
    }

    /**
     * Finds a catalogue entry by source name.
     *
     * @param sourceName the fully qualified Java source name
     * @return the matching entry
     * @throws IllegalArgumentException if the name is absent
     */
    @Contract(pure = true)
    @NotNull
    static Entry require(@NotNull final String sourceName) {
        for (final Entry entry : ENTRIES) {
            if (entry.sourceName().equals(sourceName)) {
                return entry;
            }
        }
        throw new IllegalArgumentException("unknown catalogue type: " + sourceName);
    }

    /**
     * Describes one source-visible class or interface used by generated declarations.
     *
     * @param sourceName the fully qualified Java source name
     * @param internalName the JVM internal name
     * @param interfaceType whether the declaration is an interface
     * @param arity the generic type-parameter count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull String sourceName, @NotNull String internalName, boolean interfaceType, int arity) {

        /**
         * Returns the constant API class descriptor.
         *
         * @return a descriptor built from {@link #sourceName()}
         */
        @Contract(pure = true)
        @NotNull
        ClassDesc descriptor() {
            return ClassDesc.of(this.sourceName);
        }
    }
}
