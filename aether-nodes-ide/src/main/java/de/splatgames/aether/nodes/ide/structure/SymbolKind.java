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

package de.splatgames.aether.nodes.ide.structure;

/**
 * Classifies a document symbol with a closed, stable set of categories.
 *
 * <p>The declaration order mirrors a protocol enumeration and never changes. A protocol value is
 * {@code ordinal() + 1}, from {@link #FILE} value 1 through {@link #TYPE_PARAMETER} value 26. Enum values are immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSymbol
 */
public enum SymbolKind {
    /**
     * A file.
     */
    FILE,
    /**
     * A module.
     */
    MODULE,
    /**
     * A namespace.
     */
    NAMESPACE,
    /**
     * A package.
     */
    PACKAGE,
    /**
     * A class.
     */
    CLASS,
    /**
     * A method.
     */
    METHOD,
    /**
     * A property.
     */
    PROPERTY,
    /**
     * A field.
     */
    FIELD,
    /**
     * A constructor.
     */
    CONSTRUCTOR,
    /**
     * An enumeration.
     */
    ENUM,
    /**
     * An interface.
     */
    INTERFACE,
    /**
     * A free function.
     */
    FUNCTION,
    /**
     * A variable.
     */
    VARIABLE,
    /**
     * A constant.
     */
    CONSTANT,
    /**
     * A string.
     */
    STRING,
    /**
     * A number.
     */
    NUMBER,
    /**
     * A Boolean value.
     */
    BOOLEAN,
    /**
     * An array.
     */
    ARRAY,
    /**
     * An object.
     */
    OBJECT,
    /**
     * An object key.
     */
    KEY,
    /**
     * A null value.
     */
    NULL,
    /**
     * An enumeration member.
     */
    ENUM_MEMBER,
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
