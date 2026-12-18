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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Describes classes through non-initializing lookup and read-only {@link Class} metadata.
 *
 * <p>Failure to link the requested class yields an unknown answer. Once the class itself has loaded, a linkage failure
 * from optional nesting or generic metadata leaves that field unknown while preserving the present result.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe when their class loader is safe for concurrent class loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#platform()
 * @see ClassOracle#classLoader(ClassLoader)
 */
final class LoaderOracle implements ClassOracle {

    /**
     * The shared platform-loader oracle with its bounded answer cache.
     */
    static final ClassOracle PLATFORM = new CachingOracle(
            new LoaderOracle(ClassLoader.getPlatformClassLoader(), true), 4_096);

    /**
     * The explicit loader used for non-initializing class lookup.
     */
    @NotNull
    private final ClassLoader loader;

    /**
     * Whether the rendering identifies the shared platform factory.
     */
    private final boolean platform;

    /**
     * Creates an uncached loader-backed oracle.
     *
     * @param loader the non-null lookup loader
     * @param platform whether the oracle belongs to the shared platform factory
     */
    LoaderOracle(@NotNull final ClassLoader loader, final boolean platform) {
        this.loader = loader;
        this.platform = platform;
    }

    /**
     * Loads a class without initialization and describes the metadata that can be read safely.
     *
     * @param internalName the validated slash-separated internal name
     * @return an absent, unknown, or present class description
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     * @throws RuntimeException if the class loader itself fails
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        final String binaryName = checkedName.replace('/', '.');
        final Class<?> type;
        try {
            type = Class.forName(binaryName, false, this.loader);
        } catch (final ClassNotFoundException absent) {
            return ClassInfo.absent(checkedName);
        } catch (final LinkageError unresolved) {
            return ClassInfo.unknown(checkedName);
        }

        final ClassKind kind = type.isInterface() ? ClassKind.INTERFACE : ClassKind.CLASS;
        final ClassInfo.Builder builder = ClassInfo.present(checkedName, kind);
        try {
            final boolean enumType = type.isEnum();
            builder.enumType(enumType);
            if (type.isMemberClass()) {
                final boolean staticMember = Modifier.isStatic(type.getModifiers());
                final Class<?> declaringClass = type.getDeclaringClass();
                if (declaringClass != null) {
                    builder.nestKind(staticMember ? NestKind.STATIC_MEMBER : NestKind.INNER_MEMBER)
                            .outerInternalName(toInternalName(declaringClass));
                }
            } else if (type.isAnonymousClass() || type.isLocalClass()) {
                final Class<?> enclosingClass = type.getEnclosingClass();
                builder.nestKind(NestKind.LOCAL_OR_ANONYMOUS);
                if (enclosingClass != null) {
                    builder.outerInternalName(toInternalName(enclosingClass));
                }
            } else {
                builder.nestKind(NestKind.TOP_LEVEL);
            }
        } catch (final LinkageError ignored) {
            // The class exists even when an enclosing type needed for optional metadata cannot link.
        }

        final int typeParameterCount = typeParameterCount(type);
        return builder.typeParameterCount(typeParameterCount).build();
    }

    /**
     * Reads generic arity while isolating a malformed generic signature from other metadata.
     *
     * @param type the successfully loaded class
     * @return the formal parameter count, or {@code -1} when the metadata cannot link
     */
    private static int typeParameterCount(@NotNull final Class<?> type) {
        try {
            return type.getTypeParameters().length;
        } catch (final LinkageError ignored) {
            return -1;
        }
    }

    /**
     * Converts a loaded outer class's binary name to the internal-name spelling.
     *
     * @param type the declaring or enclosing class
     * @return the slash-separated internal name
     */
    @Contract(pure = true)
    @NotNull
    private static String toInternalName(@NotNull final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /**
     * Reports whether a surrounding cache represents the shared platform factory.
     *
     * @return whether the loader oracle is the platform delegate
     */
    @Contract(pure = true)
    boolean isPlatform() {
        return this.platform;
    }

    /**
     * Returns the originating factory expression with bounded loader text.
     *
     * @return {@code ClassOracle.platform()} or an explicit class-loader rendering
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        if (this.platform) {
            return "ClassOracle.platform()";
        }
        return "ClassOracle.classLoader(" + JvmNames.bounded(String.valueOf(this.loader)) + ")";
    }
}
