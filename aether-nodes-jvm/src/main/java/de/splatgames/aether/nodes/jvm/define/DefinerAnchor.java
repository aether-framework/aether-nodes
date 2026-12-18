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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.define.internal.anchor.FrameworkAnchor;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Identifies an empty host class whose lookup defines hidden generated classes in its package.
 *
 * <h2>Usage</h2>
 * <p>{@link #framework()} is the default for generated code that needs only framework-visible dependencies. A language
 * may provide a dedicated empty final anchor to define classes in its own package:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=userAnchor :
 * final DefinerAnchor anchor = DefinerAnchor.of(GeneratedAnchor.LOOKUP);
 * return anchor.packageName();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>The lookup must have full privilege access and its lookup class must be final, non-bootstrap, its own nest host,
 * and declare no methods. Every declared field must be static, final and have type {@link MethodHandles.Lookup}.
 * Constructors and a static initializer do not violate these rules. The lookup class should occupy a package by itself.
 *
 * <p>A hidden class receives package access to the anchor package. The {@code NESTMATE} option additionally grants
 * private access to the anchor's nest host. Requiring a class to be its own nest host and to declare no members
 * prevents generated code from acquiring private authority through an enclosing application class.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. {@link #framework()} returns one shared instance;
 * {@link #of(MethodHandles.Lookup)} creates a distinct identity value on each call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassDefiner#hidden(DefinerAnchor)
 */
public final class DefinerAnchor {

    /**
     * Shared validated framework anchor.
     */
    @NotNull
    private static final DefinerAnchor FRAMEWORK = new DefinerAnchor(FrameworkAnchor.LOOKUP);

    /**
     * Full-privilege lookup used for hidden-class definition.
     */
    @NotNull
    private final MethodHandles.Lookup lookup;

    /**
     * Package into which the lookup may define hidden classes.
     */
    @NotNull
    private final String packageName;

    /**
     * Stores one already validated full-privilege anchor lookup.
     *
     * @param lookup the lookup whose class owns the target package
     */
    private DefinerAnchor(@NotNull final MethodHandles.Lookup lookup) {
        this.lookup = lookup;
        this.packageName = lookup.lookupClass().getPackageName();
    }

    /**
     * Returns the framework's dedicated empty hidden-class anchor.
     *
     * <p>Its package is {@code de.splatgames.aether.nodes.jvm.define.internal.anchor}; generated code sees the same
     * classes as the class loader of {@code aether-nodes-jvm}.
     *
     * @return the shared framework anchor
     */
    @NotNull
    @Contract(pure = true)
    public static DefinerAnchor framework() {
        return FRAMEWORK;
    }

    /**
     * Validates and wraps a language-provided empty anchor lookup.
     *
     * @param lookup the full-privilege lookup obtained lexically from the anchor class
     * @return a new anchor identity
     * @throws NullPointerException if {@code lookup} is {@code null}
     * @throws IllegalArgumentException if the lookup lacks full privilege, or its lookup class is non-final,
     *         bootstrap-loaded, not its own nest host, declares a method, or declares a field other than a static
     *         final lookup
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DefinerAnchor of(@NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(lookup, "lookup");
        final Class<?> anchorClass = lookup.lookupClass();
        final String anchorName = anchorClass.getName();
        if (!lookup.hasFullPrivilegeAccess()) {
            throw new IllegalArgumentException(
                    "lookup for " + anchorName + " does not have full privilege access");
        }
        if (!Modifier.isFinal(anchorClass.getModifiers())) {
            throw new IllegalArgumentException("anchor class " + anchorName + " must be final");
        }
        if (anchorClass.getClassLoader() == null) {
            throw new IllegalArgumentException("anchor class " + anchorName + " must not use the bootstrap loader");
        }
        if (anchorClass.getDeclaredMethods().length != 0) {
            throw new IllegalArgumentException("anchor class " + anchorName + " must declare no methods");
        }
        for (final Field field : anchorClass.getDeclaredFields()) {
            final int modifiers = field.getModifiers();
            if (!Modifier.isStatic(modifiers)
                    || !Modifier.isFinal(modifiers)
                    || field.getType() != MethodHandles.Lookup.class) {
                throw new IllegalArgumentException(
                        "every field of anchor class " + anchorName + " must be a static final MethodHandles.Lookup");
            }
        }
        if (anchorClass.getNestHost() != anchorClass) {
            throw new IllegalArgumentException("anchor class " + anchorName + " must be its own nest host");
        }
        return new DefinerAnchor(lookup);
    }

    /**
     * Returns the class from which the full-privilege lookup was obtained.
     *
     * @return the final empty anchor class
     */
    @NotNull
    @Contract(pure = true)
    public Class<?> anchorClass() {
        return this.lookup.lookupClass();
    }

    /**
     * Returns the package in which generated hidden classes must be emitted.
     *
     * <p>The unnamed package is represented by the empty string, which may be passed directly to
     * {@link java.lang.constant.ClassDesc#of(String, String)}.
     *
     * @return the anchor package name, or the empty string for the unnamed package
     */
    @NotNull
    @Contract(pure = true)
    public String packageName() {
        return this.packageName;
    }

    /**
     * Returns the full-privilege lookup to the hidden-class definer without publishing it as API.
     *
     * @return the validated anchor lookup
     */
    @NotNull
    @Contract(pure = true)
    MethodHandles.Lookup lookup() {
        return this.lookup;
    }

    /**
     * Returns the stable anchor-class summary without exposing lookup privileges.
     *
     * @return the anchor class name enclosed in {@code DefinerAnchor[...]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DefinerAnchor[" + this.anchorClass().getName() + "]";
    }
}
