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

package de.splatgames.aether.nodes.preprocess;

/**
 * Selects the treatment of an active directive for which no handler is registered.
 *
 * <p>The policy applies only in active conditional regions. The set of constants is closed forever, so exhaustive
 * switches are safe. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum UnknownDirectivePolicy {

    /**
     * Reports {@code AN0420} and does not execute the unknown directive.
     */
    ERROR,

    /**
     * Reports {@code AN0436} and does not execute the unknown directive.
     */
    WARNING,

    /**
     * Drops the directive line without reporting a diagnostic.
     */
    IGNORE,

    /**
     * Copies the complete directive line to output unchanged.
     */
    PASS_THROUGH
}
