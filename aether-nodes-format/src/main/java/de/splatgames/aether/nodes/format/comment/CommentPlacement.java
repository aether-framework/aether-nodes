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

package de.splatgames.aether.nodes.format.comment;

/**
 * Identifies where a formatter emits a comment relative to its owner.
 *
 * <p>The constants form a frozen closed set and never grow, so exhaustive switches are safe. Values are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PlacedComment
 */
public enum CommentPlacement {

    /**
     * Prints the comment before its owner.
     */
    LEADING,

    /**
     * Prints the comment after its owner.
     */
    TRAILING,

    /**
     * Lets an owner without an attachment child place the comment, typically between brackets.
     */
    DANGLING
}
