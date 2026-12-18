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
 * Classifies the observed outcome of one include request.
 *
 * <p>The set of constants is closed forever, so exhaustive switches are safe. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum IncludeEdgeKind {

    /**
     * A new source unit was created or interned and processed.
     */
    ENTERED,

    /**
     * A canonical resource already processed by structural resolution was reused.
     */
    CACHED,

    /**
     * A defined include-guard macro suppressed the request without creating a unit.
     */
    SKIPPED_GUARDED,

    /**
     * A resource marked for one-time processing suppressed the request without creating a unit.
     */
    SKIPPED_ONCE,

    /**
     * The request was reported as an error.
     */
    FAILED
}
