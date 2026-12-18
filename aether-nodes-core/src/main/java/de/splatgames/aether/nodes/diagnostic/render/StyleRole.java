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

package de.splatgames.aether.nodes.diagnostic.render;

/**
 * Identifies one semantic part of human-rendered diagnostic output.
 *
 * <p>Constants may be added in a minor release. Custom palettes and exhaustive switches therefore require a
 * {@code default} branch. An empty palette value for {@link #PRIMARY_UNDERLINE} asks the human renderer to use the
 * diagnostic severity role instead.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Palette
 */
public enum StyleRole {

    /**
     * Styles error severity text and error-primary decorations.
     */
    ERROR,

    /**
     * Styles warning severity text and warning-primary decorations.
     */
    WARNING,

    /**
     * Styles informational severity text and info-primary decorations.
     */
    INFO,

    /**
     * Styles hint severity text and hint-primary decorations.
     */
    HINT,

    /**
     * Styles internal-error severity text and bug-primary decorations.
     */
    BUG,

    /**
     * Styles the {@code note:} keyword.
     */
    NOTE,

    /**
     * Styles the {@code help:} keyword.
     */
    HELP,

    /**
     * Styles literal headline message text.
     */
    HEADER_MESSAGE,

    /**
     * Styles prose-layout titles and is unused by the annotated layout.
     */
    TITLE,

    /**
     * Styles message arguments that contain source code.
     */
    CODE,

    /**
     * Styles message arguments that name symbols.
     */
    SYMBOL,

    /**
     * Styles message arguments that name types.
     */
    TYPE,

    /**
     * Styles message arguments that contain language keywords.
     */
    KEYWORD,

    /**
     * Styles message arguments and locations that contain paths.
     */
    PATH,

    /**
     * Styles numeric message arguments.
     */
    NUMBER,

    /**
     * Styles physical snippet and diff line numbers.
     */
    LINE_NUMBER,

    /**
     * Styles gutter bars, arrows and lane-neutral decorations.
     */
    GUTTER,

    /**
     * Styles primary underlines, falling back to the diagnostic severity when its SGR is empty.
     */
    PRIMARY_UNDERLINE,

    /**
     * Styles secondary underlines and their connectors.
     */
    SECONDARY_UNDERLINE,

    /**
     * Styles visible spellings of unsafe source characters.
     */
    ESCAPE,

    /**
     * Styles inserted suggestion-diff rows.
     */
    INSERTION,

    /**
     * Styles deleted suggestion-diff rows.
     */
    DELETION
}
