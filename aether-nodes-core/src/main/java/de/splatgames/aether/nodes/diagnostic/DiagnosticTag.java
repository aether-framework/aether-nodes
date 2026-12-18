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

package de.splatgames.aether.nodes.diagnostic;

/**
 * Carries standardized metadata understood by editors and reporting tools.
 *
 * <p>Constants may be added in a minor release. Exhaustive switches therefore require a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostic#tags()
 */
public enum DiagnosticTag {

    /**
     * Marks source that can be removed without changing intended behavior.
     */
    UNNECESSARY,

    /**
     * Marks use of a deprecated language or library feature.
     */
    DEPRECATED
}
