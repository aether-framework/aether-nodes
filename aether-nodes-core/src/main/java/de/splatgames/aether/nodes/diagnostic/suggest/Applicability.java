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

package de.splatgames.aether.nodes.diagnostic.suggest;

/**
 * States how safely a diagnostic suggestion can be applied without user review.
 *
 * <p>The enum is immutable, thread-safe and frozen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestion
 */
public enum Applicability {

    /**
     * The edit is complete, preserves intent and can be applied automatically.
     */
    MACHINE_APPLICABLE,

    /**
     * The edit is plausible but requires user review.
     */
    MAYBE_INCORRECT,

    /**
     * The replacement contains placeholders that the user must fill.
     */
    HAS_PLACEHOLDERS,

    /**
     * The producer does not know whether automatic application is safe.
     */
    UNSPECIFIED
}
