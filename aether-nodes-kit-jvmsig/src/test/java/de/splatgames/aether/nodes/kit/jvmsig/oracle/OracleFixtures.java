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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Supplies compiled classes for every JVM nesting form used by both built-in oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OracleFixtures {

    /**
     * Prevents construction of the fixture namespace.
     */
    private OracleFixtures() {
    }

    /**
     * Represents an ordinary static member class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class StaticNested {

        /**
         * Creates the empty fixture.
         */
        private StaticNested() {
        }
    }

    /**
     * Represents a generic static member class with two formal parameters.
     *
     * @param <A> the first fixture parameter
     * @param <B> the second fixture parameter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("UnusedTypeParameter")
    static final class GenericStaticNested<A, B> {

        /**
         * Creates the empty fixture.
         */
        private GenericStaticNested() {
        }
    }

    /**
     * Represents a non-static member class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ClassCanBeStatic")
    final class Inner {

        /**
         * Creates the empty fixture.
         */
        private Inner() {
        }
    }

    /**
     * Represents an implicitly static nested interface.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface NestedInterface {
    }

    /**
     * Represents an implicitly static nested annotation type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @interface NestedAnnotation {
    }

    /**
     * Represents an implicitly static nested enum and an enum constant body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum NestedEnum {

        /**
         * The constant whose specialized body has its own anonymous class.
         */
        SPECIAL {
        },

        /**
         * An ordinary enum constant without a specialized body.
         */
        PLAIN
    }

    /**
     * Represents an implicitly static generic nested record.
     *
     * @param value the fixture value
     * @param <T> the fixture value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record NestedRecord<T>(@NotNull T value) {
    }

    /**
     * Returns the class of a method-local declaration.
     *
     * @return the local class
     */
    @NotNull
    static Class<?> localClass() {
        /* Marks the local-class nesting form. */
        final class Local {
        }
        return Local.class;
    }

    /**
     * Returns the anonymous subclass used by the specialized enum constant.
     *
     * @return the enum constant body class
     */
    @SuppressWarnings("GetClassOnEnum")
    @NotNull
    static Class<?> enumConstantBody() {
        return NestedEnum.SPECIAL.getClass();
    }

    /**
     * Returns the class of an anonymous declaration.
     *
     * @return the anonymous class
     */
    @NotNull
    static Class<?> anonymousClass() {
        return new Object() {
        }.getClass();
    }

    /**
     * Converts a fixture class's binary name to its internal-name spelling.
     *
     * @param type the fixture class
     * @return the slash-separated internal name
     */
    @Contract(pure = true)
    @NotNull
    static String internalName(@NotNull final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /**
     * Reads one fixture class file from the test module's own package resources.
     *
     * @param internalName the internal name whose final path component names the class file
     * @return the complete compiled class bytes
     * @throws AssertionError if the fixture resource is missing or unreadable
     */
    @NotNull
    static byte[] classBytes(@NotNull final String internalName) {
        Objects.requireNonNull(internalName, "internalName");
        final int slash = internalName.lastIndexOf('/');
        final String fileName = internalName.substring(slash + 1) + ".class";
        try (final InputStream stream = OracleFixtures.class.getResourceAsStream(fileName)) {
            if (stream == null) {
                throw new AssertionError("missing fixture class resource " + fileName);
            }
            return stream.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fixture class resource " + fileName, exception);
        }
    }
}
