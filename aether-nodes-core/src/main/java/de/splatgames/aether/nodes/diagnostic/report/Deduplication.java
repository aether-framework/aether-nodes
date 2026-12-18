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

package de.splatgames.aether.nodes.diagnostic.report;

/**
 * Selects whether a root collector drops structurally equal diagnostics after their first acceptance.
 *
 * <p>Deduplication uses the complete structural equality of a diagnostic, which excludes only its creation site. A
 * dropped duplicate error still returns an {@link ErrorReported} proof. The enum is immutable, thread-safe and frozen;
 * no constants are added after the first release.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#emit(de.splatgames.aether.nodes.diagnostic.Diagnostic)
 */
public enum Deduplication {

    /**
     * Delivers every accepted diagnostic.
     */
    NONE,

    /**
     * Delivers only the first structurally equal diagnostic accepted by one root collector.
     */
    EXACT
}
