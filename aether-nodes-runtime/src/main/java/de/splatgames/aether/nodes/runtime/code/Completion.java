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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.frame.Frame;

/**
 * Classifies how a compiled guest statement completed.
 *
 * <p>{@link #BREAK} and {@link #CONTINUE} carry their target in {@link Frame#completionLabel()};
 * {@link Frame#NO_LABEL} selects the innermost loop. {@link #RETURN} carries an object or primitive result in the
 * frame's return register. The constant set is closed forever so language code may switch exhaustively. Values are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StatementCode
 * @see Frame
 */
public enum Completion {

    /**
     * The statement completed normally and execution continues with the next statement.
     */
    NORMAL,

    /**
     * A loop break must be consumed by its target loop or propagated outward.
     */
    BREAK,

    /**
     * A loop continue must be consumed by its target loop or propagated outward.
     */
    CONTINUE,

    /**
     * A function return must propagate to the function boundary.
     */
    RETURN
}
