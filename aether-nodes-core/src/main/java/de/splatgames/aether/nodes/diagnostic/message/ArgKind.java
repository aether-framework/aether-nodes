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

package de.splatgames.aether.nodes.diagnostic.message;

/**
 * Describes the semantic presentation of one message argument.
 *
 * <p>Plain messages wrap {@link #CODE}, {@link #SYMBOL}, {@link #TYPE} and {@link #KEYWORD} values in backticks.
 * Renderers may style each kind more richly. The enum is immutable, thread-safe and frozen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Arg
 */
public enum ArgKind {

    /**
     * Unquoted prose or user-provided text.
     */
    TEXT,

    /**
     * A source spelling or code fragment rendered in backticks.
     */
    CODE,

    /**
     * A declared name rendered in backticks.
     */
    SYMBOL,

    /**
     * A type spelling rendered in backticks.
     */
    TYPE,

    /**
     * A language keyword rendered in backticks.
     */
    KEYWORD,

    /**
     * A path rendered verbatim.
     */
    PATH,

    /**
     * A locale-independent number rendered verbatim.
     */
    NUMBER
}
