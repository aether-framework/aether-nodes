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
 * Classifies why a structural include request failed.
 *
 * <p>The set is frozen. Code that deliberately remains source-compatible with a hypothetical extended release may use
 * a {@code default} switch branch. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum IncludeFailure {

    /**
     * The resolver found no resource and reported {@code AN0400}.
     */
    NOT_FOUND,

    /**
     * The resource policy refused the request and reported {@code AN0401}.
     */
    DENIED,

    /**
     * The resolver rejected the request shape and reported {@code AN0404}.
     */
    INVALID_REQUEST,

    /**
     * Loading failed and reported one of {@code AN0001}-{@code AN0006}.
     */
    LOAD_FAILED,

    /**
     * The canonical resource was already active and reported {@code AN0402}.
     */
    CYCLE,

    /**
     * Entering the resource would exceed graph depth and reported {@code AN0403}.
     */
    DEPTH_EXCEEDED,

    /**
     * Source-map insertion exceeded a source limit and reported one of {@code AN0010}-{@code AN0015}.
     */
    SOURCE_LIMIT
}
