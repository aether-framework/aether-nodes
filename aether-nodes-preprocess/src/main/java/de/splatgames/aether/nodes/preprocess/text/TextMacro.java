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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes a named template or procedural macro used by textual preprocessing.
 *
 * <p>The permitted set is frozen, so exhaustive switches are safe. Names use the case-sensitive grammar
 * {@code [A-Za-z_][A-Za-z0-9_.-]*}. A definition span is provenance only and may be absent for predefined or
 * programmatically constructed macros.
 *
 * <h2>Thread safety</h2>
 * Template macros are immutable. A procedural implementation shared between runs is responsible for synchronizing its
 * mutable state; each engine run invokes it on that run's caller thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextMacroTable
 */
public sealed interface TextMacro permits TemplateTextMacro, ProceduralTextMacro {

    /**
     * Returns the exact case-sensitive macro name.
     *
     * @return a valid non-empty macro name
     */
    @NotNull
    String name();

    /**
     * Returns the whole defining directive line used for provenance.
     *
     * @return the definition line, or {@code null} for a predefined or programmatic macro
     */
    @Nullable
    Span definition();
}
