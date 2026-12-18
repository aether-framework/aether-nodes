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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Provides compiled snippets for class-oracle composition and class metadata construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmsigOracleSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private JvmsigOracleSnippets() {
    }

    /**
     * Composes fixed project metadata with the running platform and a bounded cache.
     *
     * @return the configured oracle shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static ClassOracle oracleComposition() {
        // @formatter:off
        // @start region="oracleComposition"
        final ClassInfo inner = ClassInfo.present("com/example/Outer$Inner", ClassKind.CLASS)
                .nestKind(NestKind.INNER_MEMBER)
                .outerInternalName("com/example/Outer")
                .build();
        final ClassOracle oracle = ClassOracle.caching(
                ClassOracle.of(List.of(inner)).orElse(ClassOracle.platform()), 4_096);
        // oracle.lookup("com/example/Outer$Inner").nestKind() -> NestKind.INNER_MEMBER
        // oracle.lookup("java/util/Map$Entry").kind()         -> ClassKind.INTERFACE
        // oracle.lookup("com/example/Missing").status()       -> LookupStatus.ABSENT
        // @end
        // @formatter:on
        return oracle;
    }

    /**
     * Looks up a generated generic interface without loading it.
     *
     * @param compiled the generated class files keyed by internal name
     * @return the class information shown in the documentation
     * @throws NullPointerException if {@code compiled} is {@code null}
     */
    @NotNull
    public static ClassInfo classBytesOracle(@NotNull final Map<String, byte[]> compiled) {
        Objects.requireNonNull(compiled, "compiled");
        // @formatter:off
        // @start region="classBytesOracle"
        final ClassOracle project = ClassOracle.fromClassBytes(compiled::get);
        final ClassInfo api = project.lookup("com/example/Api");
        // api.status()             -> LookupStatus.PRESENT
        // api.typeParameterCount() -> 1
        // @end
        // @formatter:on
        return api;
    }

    /**
     * Describes a static member interface explicitly.
     *
     * @return the metadata shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static ClassInfo classInfoBuilder() {
        // @formatter:off
        // @start region="classInfoBuilder"
        final ClassInfo entry = ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                .nestKind(NestKind.STATIC_MEMBER)
                .outerInternalName("java/util/Map")
                .typeParameterCount(2)
                .build();
        // entry.status()             -> LookupStatus.PRESENT
        // entry.outerInternalName()  -> java/util/Map
        // entry.typeParameterCount() -> 2
        // @end
        // @formatter:on
        return entry;
    }
}
