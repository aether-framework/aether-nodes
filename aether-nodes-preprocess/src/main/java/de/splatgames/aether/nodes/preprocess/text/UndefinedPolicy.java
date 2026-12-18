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

/**
 * Selects how textual preprocessing handles an invocation with no macro definition.
 *
 * <p>The set is frozen, so exhaustive switches are safe. The policy does not apply to protected names or to a name
 * already being expanded; those invocations always remain verbatim. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum UndefinedPolicy {

    /**
     * Reports {@code AN0448} and retains the invocation verbatim.
     */
    ERROR,

    /**
     * Retains the invocation verbatim without a diagnostic.
     */
    KEEP,

    /**
     * Removes the invocation without a diagnostic.
     */
    EMPTY
}
