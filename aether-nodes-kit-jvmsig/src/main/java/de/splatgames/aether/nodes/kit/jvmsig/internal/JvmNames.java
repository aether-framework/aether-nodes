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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.util.Objects;

/**
 * Centralizes the name rules shared by every model value.
 *
 * <p>The constant API deliberately accepts characters that terminate generic-signature identifiers. Validation here
 * prevents a descriptor accepted by {@link ClassDesc} from producing an invalid generic signature later.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JvmNames {

    /**
     * The maximum number of UTF-16 code units retained by a bounded rendering.
     */
    public static final int TO_STRING_LIMIT = 256;

    /**
     * Prevents instantiation of the stateless validator.
     */
    private JvmNames() {
    }

    /**
     * Requires a non-empty JVMS signature identifier.
     *
     * @param name the candidate name
     * @param role the phrase used at the start of an exception message
     * @return {@code name} unchanged
     * @throws NullPointerException if {@code name} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the name is empty or contains {@code . ; [ / < > :}
     */
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> param1", pure = true)
    @NotNull
    public static String requireIdentifier(@NotNull final String name, @NotNull final String role) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(role, "role");
        if (name.isEmpty()) {
            throw new IllegalArgumentException(role + " must not be empty");
        }
        for (int index = 0; index < name.length(); index++) {
            final char unit = name.charAt(index);
            if (isForbiddenIdentifierUnit(unit)) {
                throw new IllegalArgumentException(role + " must not contain '" + unit + "': " + name);
            }
        }
        return name;
    }

    /**
     * Requires a slash-separated JVM class internal name.
     *
     * <p>Each path segment must be non-empty and must satisfy the same delimiter restrictions as a signature
     * identifier. The name is validated but never normalized.
     *
     * @param name the candidate internal name
     * @param role the phrase used at the start of an exception message
     * @return {@code name} unchanged
     * @throws NullPointerException if {@code name} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the name is empty, has an empty segment, or contains
     *         {@code . ; [ < > :}
     */
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> param1", pure = true)
    @NotNull
    public static String requireInternalName(@NotNull final String name, @NotNull final String role) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(role, "role");
        if (name.isEmpty()) {
            throw new IllegalArgumentException(role + " must not be empty");
        }
        if (name.charAt(0) == '/' || name.charAt(name.length() - 1) == '/' || name.contains("//")) {
            throw new IllegalArgumentException(role + " must not have an empty segment: " + name);
        }
        for (int index = 0; index < name.length(); index++) {
            final char unit = name.charAt(index);
            if (unit != '/' && isForbiddenIdentifierUnit(unit)) {
                throw new IllegalArgumentException(role + " must not contain '" + unit + "': " + name);
            }
        }
        return name;
    }

    /**
     * Requires a class or interface descriptor whose internal name can occur in a generic signature.
     *
     * @param desc the candidate descriptor
     * @param role the phrase used at the start of an exception message
     * @return {@code desc} unchanged
     * @throws NullPointerException if {@code desc} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the descriptor is not a class or interface type, or its internal name
     *         contains
     *         {@code <}, {@code >}, or {@code :}
     */
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> param1", pure = true)
    @NotNull
    public static ClassDesc requireClassOrInterface(@NotNull final ClassDesc desc, @NotNull final String role) {
        Objects.requireNonNull(desc, "desc");
        Objects.requireNonNull(role, "role");
        final String descriptor = desc.descriptorString();
        if (!desc.isClassOrInterface()) {
            throw new IllegalArgumentException(role + " must be a class or interface type: " + descriptor);
        }
        final String internalName = descriptor.substring(1, descriptor.length() - 1);
        for (int index = 0; index < internalName.length(); index++) {
            final char unit = internalName.charAt(index);
            if (unit == '<' || unit == '>' || unit == ':') {
                throw new IllegalArgumentException(role + " must not contain '" + unit + "': " + internalName);
            }
        }
        return desc;
    }

    /**
     * Extracts the slash-separated internal name from a validated class or interface descriptor.
     *
     * @param desc the class or interface descriptor
     * @return the descriptor text without its leading {@code L} and trailing semicolon
     * @throws NullPointerException if {@code desc} is {@code null}
     * @throws IllegalArgumentException if {@code desc} is not a class or interface type
     */
    @Contract(pure = true)
    @NotNull
    public static String internalName(@NotNull final ClassDesc desc) {
        Objects.requireNonNull(desc, "desc");
        if (!desc.isClassOrInterface()) {
            throw new IllegalArgumentException(
                    "descriptor must be a class or interface type: " + desc.descriptorString());
        }
        final String descriptor = desc.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1);
    }

    /**
     * Truncates text to a stable, surrogate-safe representation.
     *
     * <p>Text of at most 256 UTF-16 code units is returned unchanged. Longer text keeps at most the first 256 units and
     * appends {@code ...}; a high surrogate at the cut is omitted so the result never splits its pair.
     *
     * @param text the text to bound
     * @return {@code text} itself when short enough, otherwise its bounded prefix followed by {@code ...}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(value = "null -> fail", pure = true)
    @NotNull
    public static String bounded(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= TO_STRING_LIMIT) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(TO_STRING_LIMIT - 1))
                ? TO_STRING_LIMIT - 1
                : TO_STRING_LIMIT;
        return text.substring(0, end) + "...";
    }

    /**
     * Reports whether a UTF-16 unit terminates or invalidates a JVM signature identifier.
     *
     * @param unit the unit to inspect
     * @return {@code true} for one of the seven forbidden units
     */
    @Contract(pure = true)
    private static boolean isForbiddenIdentifierUnit(final char unit) {
        return unit == '.' || unit == ';' || unit == '[' || unit == '/' || unit == '<' || unit == '>' || unit == ':';
    }
}
