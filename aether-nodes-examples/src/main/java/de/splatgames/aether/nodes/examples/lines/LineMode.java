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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.lex.LexMode;

/**
 * Distinguishes line structure, free-form values and embedded expressions in the lexer state stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface LineMode extends LexMode {

    // @formatter:off
    // @start region="lineModeFrames"
    /**
     * Scans section headers and entry keys at line level.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Line() implements LineMode {
    }

    /**
     * Scans free text after an entry's equals sign.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value() implements LineMode {
    }

    /**
     * Scans operators and atoms between an interpolation's braces.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Interpolation() implements LineMode {
    }
    // @end
    // @formatter:on
}
