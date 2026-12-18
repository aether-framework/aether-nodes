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

package de.splatgames.aether.nodes.syntax;

/**
 * Selects how an indented syntax dump represents trivia around significant tokens.
 *
 * <p>The enum is open: new constants may be added, so a {@code switch} over it needs a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxDump#indented(SyntaxNode, TriviaDisplay)
 */
public enum TriviaDisplay {

    /**
     * Prints each trivia piece as a sibling line at the carrying token's indentation.
     */
    SIBLINGS,

    /**
     * Prints each trivia piece one level deeper than its carrying token and labels it as leading or trailing.
     * Leading pieces precede that token in source order.
     */
    ATTACHED,

    /**
     * Omits trivia lines while retaining semantic token ranges that exclude trivia.
     */
    HIDDEN
}
