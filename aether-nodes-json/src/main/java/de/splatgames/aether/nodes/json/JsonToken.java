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

package de.splatgames.aether.nodes.json;

/**
 * Identifies one token returned by the pull JSON reader.
 *
 * <p>The token grammar is {@code document = value END}; a value is a scalar token, an array delimited by
 * {@link #BEGIN_ARRAY}/{@link #END_ARRAY}, or an object containing repeated {@link #NAME} followed by value pairs and
 * delimited by {@link #BEGIN_OBJECT}/{@link #END_OBJECT}. {@link #ERROR} may replace any token and is terminal.
 * Additional tokens may be added in later releases, so source-compatible switches require a {@code default} branch.
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonReader
 */
public enum JsonToken {

    /**
     * Opens an object whose contents are alternating {@link #NAME} and value tokens.
     */
    BEGIN_OBJECT,

    /**
     * Closes the innermost object.
     */
    END_OBJECT,

    /**
     * Opens an array whose contents are value tokens.
     */
    BEGIN_ARRAY,

    /**
     * Closes the innermost array.
     */
    END_ARRAY,

    /**
     * Carries a decoded object member name available from {@link JsonReader#name()}.
     */
    NAME,

    /**
     * Carries decoded string content available from {@link JsonReader#stringValue()}.
     */
    STRING,

    /**
     * Carries an exact number available from {@link JsonReader#numberValue()}.
     */
    NUMBER,

    /**
     * Represents the literal {@code true}.
     */
    TRUE,

    /**
     * Represents the literal {@code false}.
     */
    FALSE,

    /**
     * Represents the literal {@code null}.
     */
    NULL,

    /**
     * Marks the validated end of one complete document.
     */
    END,

    /**
     * Marks the first terminal syntax or limit error, available from {@link JsonReader#error()}.
     */
    ERROR
}
