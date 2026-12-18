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

package de.splatgames.aether.nodes.preprocess.include;

/**
 * Selects whether includes are processed in an isolated structural environment or the includer's textual environment.
 *
 * <p>{@link IncludeGraph} always performs structural resolution. The set of constants is closed forever, so exhaustive
 * switches are safe. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum IncludeMode {

    /**
     * Processes each canonical resource once in a fresh environment. That environment remains active while the resource
     * is current, and every active-stack cycle is reported as an error.
     */
    STRUCTURAL,

    /**
     * Processes each include site in its includer's environment unless an include guard or once policy suppresses it.
     */
    TEXTUAL
}
