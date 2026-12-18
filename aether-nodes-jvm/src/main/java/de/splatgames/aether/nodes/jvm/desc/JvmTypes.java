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

package de.splatgames.aether.nodes.jvm.desc;

import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.emit.literal.JavaNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.Objects;

/**
 * Converts validated Java type spellings to JVM nominal type descriptors.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=jvmTypes :
 * return List.of(
 *         JvmTypes.parse("int[][]").descriptorString(),
 *         JvmTypes.parse("java.util.Map$Entry").descriptorString(),
 *         Objects.requireNonNull(JvmTypes.primitive("void")).descriptorString());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>Primitive keywords are mapped explicitly to {@link ConstantDescs}; they are never passed to
 * {@link ClassDesc#of(String)}. A binary class name consists of non-empty dot-separated segments accepted by
 * {@link de.splatgames.aether.nodes.emit.literal.JavaNames#isValidIdentifier(String)} and occupies at most 65,535
 * modified UTF-8 bytes. Consequently, keywords, primitive names, the single underscore, malformed UTF-16 and JVM
 * descriptor punctuation are rejected as class names. A dollar sign is an ordinary identifier character, so nested
 * binary names such as {@code java.util.Map$Entry} are accepted.
 *
 * <p>{@link #parse(String)} accepts only an exact primitive keyword or binary class name followed by at most 255
 * adjacent {@code []} suffixes. Whitespace, varargs, generic arguments and incomplete brackets are invalid. The
 * {@code void} type cannot be an array, and the complete JVM descriptor must fit in one class-file UTF-8 entry.
 *
 * <h2>Thread safety</h2>
 * <p>The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassDesc
 */
public final class JvmTypes {

    /**
     * Maximum array rank represented by a JVM type descriptor.
     */
    public static final int MAX_ARRAY_DIMENSIONS = 255;

    /**
     * Maximum modified UTF-8 payload of a class-file UTF-8 entry.
     */
    private static final int MAX_DESCRIPTOR_BYTES = 65_535;

    /**
     * Prevents construction of the descriptor utility.
     */
    private JvmTypes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the JVM descriptor constant for a Java primitive keyword.
     *
     * <p>The accepted spellings are {@code boolean}, {@code byte}, {@code char}, {@code short}, {@code int},
     * {@code long}, {@code float}, {@code double} and {@code void}. Matching is exact and case-sensitive. Every other
     * string returns {@code null}.
     *
     * @param keyword the exact candidate keyword
     * @return the matching descriptor constant, or {@code null} when {@code keyword} is not a primitive keyword
     * @throws NullPointerException if {@code keyword} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ClassDesc primitive(@NotNull final String keyword) {
        Objects.requireNonNull(keyword, "keyword");
        return switch (keyword) {
            case "boolean" -> ConstantDescs.CD_boolean;
            case "byte" -> ConstantDescs.CD_byte;
            case "char" -> ConstantDescs.CD_char;
            case "short" -> ConstantDescs.CD_short;
            case "int" -> ConstantDescs.CD_int;
            case "long" -> ConstantDescs.CD_long;
            case "float" -> ConstantDescs.CD_float;
            case "double" -> ConstantDescs.CD_double;
            case "void" -> ConstantDescs.CD_void;
            default -> null;
        };
    }

    /**
     * Creates a class-or-interface descriptor from a validated binary name.
     *
     * <p>Segments are numbered from one in rejection messages. The method rejects primitive keywords even though the
     * JDK descriptor factory accepts some such text as a nominal class name.
     *
     * @param binaryName the dot-separated JVM binary name
     * @return a nominal class-or-interface descriptor
     * @throws NullPointerException if {@code binaryName} is {@code null}
     * @throws IllegalArgumentException if the name is empty, is a primitive keyword, contains an empty or invalid
     *         segment, or occupies more than 65,535 modified UTF-8 bytes
     * @see #isValidBinaryName(String)
     */
    @NotNull
    @Contract(pure = true)
    public static ClassDesc classType(@NotNull final String binaryName) {
        Objects.requireNonNull(binaryName, "binaryName");
        validateBinaryName(binaryName);
        return ClassDesc.of(binaryName);
    }

    /**
     * Parses one exact Java type spelling.
     *
     * @param javaTypeSpelling a primitive keyword or binary class name with optional adjacent array suffixes
     * @return the corresponding primitive, class or array descriptor
     * @throws NullPointerException if {@code javaTypeSpelling} is {@code null}
     * @throws IllegalArgumentException if the spelling is invalid, uses {@code void} as an array component, has more
     *         than 255 dimensions, or produces a descriptor longer than 65,535 modified UTF-8 bytes
     */
    @NotNull
    @Contract(pure = true)
    public static ClassDesc parse(@NotNull final String javaTypeSpelling) {
        Objects.requireNonNull(javaTypeSpelling, "javaTypeSpelling");
        int dimensions = 0;
        int baseEnd = javaTypeSpelling.length();
        while (baseEnd >= 2
                && javaTypeSpelling.charAt(baseEnd - 2) == '['
                && javaTypeSpelling.charAt(baseEnd - 1) == ']') {
            dimensions++;
            if (dimensions > MAX_ARRAY_DIMENSIONS) {
                throw new IllegalArgumentException(
                        "array dimensions exceed " + MAX_ARRAY_DIMENSIONS + ": " + dimensions);
            }
            baseEnd -= 2;
        }
        final String base = javaTypeSpelling.substring(0, baseEnd);
        final ClassDesc primitive = primitive(base);
        final ClassDesc component;
        if (primitive != null) {
            if (primitive.equals(ConstantDescs.CD_void) && dimensions != 0) {
                throw new IllegalArgumentException("void cannot be an array component");
            }
            component = primitive;
        } else {
            component = classType(base);
        }
        final ClassDesc result = dimensions == 0 ? component : component.arrayType(dimensions);
        final int descriptorBytes = JavaLiterals.modifiedUtf8Length(result.descriptorString());
        if (descriptorBytes > MAX_DESCRIPTOR_BYTES) {
            throw new IllegalArgumentException(
                    "type descriptor is longer than " + MAX_DESCRIPTOR_BYTES + " modified UTF-8 bytes: "
                            + descriptorBytes);
        }
        return result;
    }

    /**
     * Tests whether text is a valid JVM binary class name under the emitter's Java-name policy.
     *
     * <p>The result is false for an empty name, a primitive keyword, an empty or invalid segment, and a name longer
     * than 65,535 modified UTF-8 bytes. Restricted contextual words accepted by {@code JavaNames} remain valid
     * segments.
     *
     * @param binaryName the exact candidate binary name
     * @return {@code true} when {@link #classType(String)} accepts the name
     * @throws NullPointerException if {@code binaryName} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidBinaryName(@NotNull final String binaryName) {
        Objects.requireNonNull(binaryName, "binaryName");
        if (binaryName.isEmpty() || primitive(binaryName) != null
                || JavaLiterals.modifiedUtf8Length(binaryName) > MAX_DESCRIPTOR_BYTES) {
            return false;
        }
        int segmentStart = 0;
        while (segmentStart <= binaryName.length()) {
            final int dot = binaryName.indexOf('.', segmentStart);
            final int segmentEnd = dot < 0 ? binaryName.length() : dot;
            if (segmentEnd == segmentStart
                    || !JavaNames.isValidIdentifier(binaryName.substring(segmentStart, segmentEnd))) {
                return false;
            }
            if (dot < 0) {
                return true;
            }
            segmentStart = dot + 1;
        }
        return false;
    }

    /**
     * Validates a binary name and reports the first failing segment or whole-name bound.
     *
     * @param binaryName the non-null candidate
     * @throws IllegalArgumentException if the name is not valid
     */
    private static void validateBinaryName(@NotNull final String binaryName) {
        if (binaryName.isEmpty()) {
            throw new IllegalArgumentException("binary name segment 1 is empty");
        }
        if (primitive(binaryName) != null) {
            throw new IllegalArgumentException("binary name is a primitive type: " + binaryName);
        }
        int segmentStart = 0;
        int segmentIndex = 1;
        while (segmentStart <= binaryName.length()) {
            final int dot = binaryName.indexOf('.', segmentStart);
            final int segmentEnd = dot < 0 ? binaryName.length() : dot;
            if (segmentEnd == segmentStart) {
                throw new IllegalArgumentException("binary name segment " + segmentIndex + " is empty: " + binaryName);
            }
            final String segment = binaryName.substring(segmentStart, segmentEnd);
            if (!JavaNames.isValidIdentifier(segment)) {
                throw new IllegalArgumentException(
                        "binary name segment " + segmentIndex + " is an invalid identifier: " + segment);
            }
            if (dot < 0) {
                break;
            }
            segmentStart = dot + 1;
            segmentIndex++;
        }
        final int length = JavaLiterals.modifiedUtf8Length(binaryName);
        if (length > MAX_DESCRIPTOR_BYTES) {
            throw new IllegalArgumentException(
                    "binary name segment " + segmentIndex + " contributes to a name longer than "
                            + MAX_DESCRIPTOR_BYTES + " modified UTF-8 bytes: " + length);
        }
    }
}
