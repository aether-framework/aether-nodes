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
 * Describes how a segment of expanded text relates to its origin.
 *
 * <p>The set and declaration order are closed forever: no constant is ever added or reordered. The ordinal is used by
 * the compact segment-table representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Segment
 * @see SegmentMap
 */
public enum SegmentRole {

    /**
     * Text copied one-to-one from a definition body or template.
     */
    DEFINITION,

    /**
     * Text copied one-to-one from invocation input or other pass-through input.
     */
    ARGUMENT,

    /**
     * Text produced by the expansion engine.
     *
     * <p>Its origin may be a one-to-one spelling, an anchor span of any length or absent, in which case the expansion's
     * call site is the fallback origin.
     */
    SYNTHESIZED
}
