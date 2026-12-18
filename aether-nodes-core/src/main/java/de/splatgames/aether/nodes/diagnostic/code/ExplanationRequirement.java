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

package de.splatgames.aether.nodes.diagnostic.code;

/**
 * States which declared diagnostic codes require a long-form explanation.
 *
 * <p>A verifier enforces the requirement; code-space construction does not read resources. Bug diagnostics are always
 * exempt. Constants may be added in a minor release, so exhaustive switches require a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExplanationSource
 */
public enum ExplanationRequirement {

    /**
     * Requires no long-form explanations.
     */
    NONE,

    /**
     * Requires explanations for error- and warning-severity codes.
     */
    ERRORS_AND_WARNINGS,

    /**
     * Requires explanations for every non-bug code.
     */
    ALL
}
