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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.SourceOrigin;

/**
 * Classifies one user-facing step in a source unit's origin lineage.
 *
 * <p>The set is frozen: no constant is ever added. Exhaustive switches over origin frames remain exhaustive. Values
 * describe renderer data derived from {@link SourceOrigin}; diagnostics themselves never retain provenance.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OriginFrame
 */
public enum OriginKind {

    /**
     * Marks a {@link SourceOrigin.Included} unit.
     *
     * <p>The frame site is the include directive, the definition is absent, the name belongs to the included unit and
     * the argument flag is false.
     */
    INCLUDED,

    /**
     * Marks a user-visible {@link SourceOrigin.Expanded} unit.
     *
     * <p>The frame site is the call site, the optional definition is the expansion definition, the name identifies the
     * expansion and the argument flag reports relocation through an argument spelling or anchor.
     */
    EXPANDED,

    /**
     * Marks a {@link SourceOrigin.Synthetic} unit.
     *
     * <p>The frame site is the optional cause, the definition is absent, the name is the synthetic description and the
     * argument flag is false.
     */
    SYNTHETIC
}
