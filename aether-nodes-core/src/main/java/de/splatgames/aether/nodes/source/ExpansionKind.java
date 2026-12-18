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

package de.splatgames.aether.nodes.source;

/**
 * Classifies the operation that produced an expanded source unit.
 *
 * <p>The set and declaration order are closed forever: no constant is ever added or reordered. Code that also consumes
 * extension-defined data should nevertheless use a {@code default} arm when forward compatibility matters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceOrigin.Expanded
 */
public enum ExpansionKind {

    /**
     * An object-like macro invocation without arguments.
     */
    OBJECT_MACRO,

    /**
     * A function-like macro invocation with arguments.
     */
    FUNCTION_MACRO,

    /**
     * A macro whose output is computed by user code.
     */
    PROCEDURAL_MACRO,

    /**
     * A rule-based pattern macro invocation.
     */
    PATTERN_MACRO,

    /**
     * An engine-computed replacement such as a current-line builtin.
     */
    BUILTIN,

    /**
     * A direct textual substitution.
     */
    TEXT_SUBSTITUTION,

    /**
     * A text transform such as logical-line processing or unescaping embedded source.
     */
    TEXT_TRANSFORM,

    /**
     * Expansion of a directive's arguments.
     */
    DIRECTIVE,

    /**
     * The assembly unit produced by one preprocessing run.
     *
     * <p>Its call site covers the whole root unit. Its segments are arguments or unanchored synthesized separators, and
     * it does not add an expansion frame when locations are rendered.
     */
    PREPROCESSED_OUTPUT,

    /**
     * A language construct lowered into simpler source-level constructs.
     */
    DESUGARING,

    /**
     * An expansion whose operation has no more specific classification.
     */
    OTHER
}
