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

package de.splatgames.aether.nodes.kit.jvmsig;

/**
 * Selects how signature compilation handles class names that no configured oracle can confirm.
 *
 * <p>A single unresolved simple name is always an error because there is no package information from which a binary
 * name can be inferred. Under {@link #ASSUME_WITH_WARNING}, {@code AN1076} names the inferred binary form with
 * package separators rendered as dots and member separators retained as {@code $}. Additional policies may be added
 * in later releases, so exhaustive switches require a {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * <p>Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler.Builder#unknownClasses(UnknownClassPolicy)
 */
public enum UnknownClassPolicy {

    /**
     * Reports {@code AN1075} and produces no compiled value.
     */
    ERROR,

    /**
     * Infers a binary name, reports warning {@code AN1076}, and continues.
     */
    ASSUME_WITH_WARNING
}
