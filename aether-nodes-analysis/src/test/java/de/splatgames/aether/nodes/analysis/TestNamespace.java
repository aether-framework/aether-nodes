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

package de.splatgames.aether.nodes.analysis;

/**
 * Supplies representative overload and display-name policies to analysis tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum TestNamespace implements Namespace {
    /**
     * Namespace without overloads.
     */
    VALUE,

    /**
     * Namespace whose default display phrase contains two words.
     */
    TYPE_ALIAS,

    /**
     * Namespace in which several declarations of one name may coexist.
     */
    FUNCTION {
        /**
         * Enables overload sets for function declarations.
         *
         * @return {@code true}
         */
        @Override
        public boolean allowsOverloads() {
            return true;
        }
    },

    /**
     * Namespace used to verify locale-independent case conversion.
     */
    ITEM
}
