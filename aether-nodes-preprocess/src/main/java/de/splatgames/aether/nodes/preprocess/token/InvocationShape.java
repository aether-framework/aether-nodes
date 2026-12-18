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

package de.splatgames.aether.nodes.preprocess.token;

/**
 * Selects the token sequence consumed by a procedural macro invocation.
 *
 * <p>The set of shapes is closed forever, so exhaustive switches over the constants are safe. Parenthesized invocations
 * split their balanced contents at top-level commas. Delimited invocations accept any configured bracket opener and
 * expose the complete balanced contents as one argument.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum InvocationShape {

    /**
     * Consumes only the macro name and supplies no arguments.
     */
    OBJECT_LIKE,

    /**
     * Consumes a configured parenthesized argument list and splits it at top-level commas.
     */
    PARENTHESIZED,

    /**
     * Consumes one balanced configured bracket group as exactly one argument.
     */
    DELIMITED
}
