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

package de.splatgames.aether.nodes.preprocess.ide;

/**
 * Identifies why a preprocessing occurrence cannot be mapped to one editable source range.
 *
 * <p>The constant set and declaration order are closed forever. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RenameFeasibility.Rejected
 */
public enum RejectReason {

    /**
     * The occurrence is spelled in a macro or template body, where one edit would affect every expansion.
     */
    IN_DEFINITION_BODY,

    /**
     * The occurrence was produced by preprocessing rather than copied one-to-one from editable input.
     */
    SYNTHESIZED,

    /**
     * The occurrence cannot be represented by one independent source edit.
     */
    NOT_ONE_TO_ONE,

    /**
     * The provenance chain does not end in a live root or included source unit within the walk limit.
     */
    NOT_EDITABLE
}
