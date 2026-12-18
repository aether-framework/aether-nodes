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

package de.splatgames.aether.nodes.preprocess.text;

/**
 * Selects whether directive and skipped lines retain their physical line terminators.
 *
 * <p>The set is frozen, so exhaustive switches are safe. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum LineStructure {

    /**
     * Preserves every processed unit's line terminators, replacing directive and skipped lines with empty lines.
     *
     * <p>Without substitutions and includes, output and input have equal line counts and copied output remains on its
     * original physical line.
     */
    PRESERVE_LINE_BREAKS,

    /**
     * Removes directive and skipped lines with their terminators.
     *
     * <p>A directive that produces non-empty text without a final terminator retains its own terminator so its output
     * cannot join the following ordinary line.
     */
    REMOVE_LINES
}
