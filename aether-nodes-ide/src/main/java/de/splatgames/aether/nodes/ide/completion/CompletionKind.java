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

package de.splatgames.aether.nodes.ide.completion;

/**
 * Classifies a completion item, so that an editor can show a fitting icon.
 *
 * <p>The declaration order mirrors a protocol enumeration and never changes. A protocol value is {@code ordinal() + 1},
 * from {@link #TEXT} value 1 through {@link #TYPE_PARAMETER} value 25. Constants may be added at the end, so a
 * source-compatible switch requires a {@code default} branch. Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionItem
 */
public enum CompletionKind {
    /**
     * Plain text without a meaning of its own.
     */
    TEXT,
    /**
     * A method of a type or object.
     */
    METHOD,
    /**
     * A function.
     */
    FUNCTION,
    /**
     * A constructor.
     */
    CONSTRUCTOR,
    /**
     * A field of a type or record.
     */
    FIELD,
    /**
     * A variable or parameter.
     */
    VARIABLE,
    /**
     * A class.
     */
    CLASS,
    /**
     * An interface.
     */
    INTERFACE,
    /**
     * A module, namespace or package.
     */
    MODULE,
    /**
     * A property or configuration key.
     */
    PROPERTY,
    /**
     * A unit of measurement.
     */
    UNIT,
    /**
     * A literal or permitted value.
     */
    VALUE,
    /**
     * An enumeration type.
     */
    ENUM,
    /**
     * A word with a fixed meaning in the language.
     */
    KEYWORD,
    /**
     * A piece of text made of several parts. The kind only selects the icon; the text is inserted as it is.
     */
    SNIPPET,
    /**
     * A colour.
     */
    COLOR,
    /**
     * A file.
     */
    FILE,
    /**
     * A reference to something declared elsewhere.
     */
    REFERENCE,
    /**
     * A directory.
     */
    FOLDER,
    /**
     * A constant of an enumeration.
     */
    ENUM_MEMBER,
    /**
     * A constant.
     */
    CONSTANT,
    /**
     * A structure.
     */
    STRUCT,
    /**
     * An event.
     */
    EVENT,
    /**
     * An operator.
     */
    OPERATOR,
    /**
     * A type parameter.
     */
    TYPE_PARAMETER
}
