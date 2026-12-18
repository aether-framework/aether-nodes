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

package de.splatgames.aether.nodes.jvm.trampoline.secret;

import org.jetbrains.annotations.NotNull;

/**
 * Exposes interface shapes whose declarations or descriptors contain inaccessible fixture types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecretTypes {

    /**
     * Prevents construction of the fixture container.
     */
    private SecretTypes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the package-private top-level functional interface.
     *
     * @return the inaccessible interface class
     */
    @NotNull
    public static Class<?> packageFunction() {
        return PackageFunction.class;
    }

    /**
     * Returns the protected member functional interface.
     *
     * @return the protected interface class whose class-file access is public
     */
    @NotNull
    public static Class<?> protectedFunction() {
        return ProtectedFunction.class;
    }

    /**
     * Returns the private member functional interface.
     *
     * @return the inaccessible private interface class
     */
    @NotNull
    public static Class<?> privateFunction() {
        return PrivateFunction.class;
    }

    /**
     * Accepts one inaccessible descriptor type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface SecretConsumer {

        /**
         * Consumes one secret.
         *
         * @param secret inaccessible value
         * @return fixture result
         */
        int consume(@NotNull final Secret secret);
    }

    /**
     * Returns one inaccessible descriptor type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface SecretSupplier {

        /**
         * Supplies one secret.
         *
         * @return inaccessible value
         */
        @NotNull
        Secret supply();
    }

    /**
     * Accepts an array whose element type is inaccessible.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface SecretArrayConsumer {

        /**
         * Consumes inaccessible elements.
         *
         * @param secrets array of secret values
         * @return fixture result
         */
        int consume(@NotNull final Secret[] secrets);
    }

    /**
     * Models a protected member type whose class-file access flag is public.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    protected interface ProtectedFunction {

        /**
         * Applies the protected fixture operation.
         *
         * @param value input value
         * @return operation result
         */
        int apply(final int value);
    }

    /**
     * Models a private member type inaccessible to every external anchor package.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface PrivateFunction {

        /**
         * Applies the private fixture operation.
         *
         * @param value input value
         * @return operation result
         */
        int apply(final int value);
    }
}

/**
 * Provides an inaccessible top-level functional interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
interface PackageFunction {

    /**
     * Applies the package-private fixture operation.
     *
     * @param value input value
     * @return operation result
     */
    int apply(final int value);
}

/**
 * Provides the inaccessible class used in public interface descriptors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Secret {
}
