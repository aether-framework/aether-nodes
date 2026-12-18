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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.parse.Parser;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Parses one grammar construct at a parser's current position.
 *
 * <h2>Contract</h2>
 * A rule may consume no input, which permits empty delimited constructs. It owns every marker, checkpoint and scope it
 * opens and must close or finish those objects according to their individual contracts. A rule must not close an object
 * opened by its caller and must not call {@link Parser#finish()}. Runtime exceptions from an implementation propagate
 * unchanged.
 *
 * <h2>Thread safety</h2>
 * A rule is invoked on the parser's thread. Operator tables are immutable and may retain one rule for parses running on
 * different threads, so an implementation that keeps mutable state must provide its own synchronization or confinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OperatorTable.Builder#postfixDelimited(int, de.splatgames.aether.nodes.kind.SyntaxKind,
 *         de.splatgames.aether.nodes.kind.SyntaxKind, de.splatgames.aether.nodes.kind.SyntaxKind, Rule)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface Rule {

    /**
     * Parses one construct at the current significant-token position.
     *
     * @param parser the active parser whose cursor and event stream receive the construct
     * @throws RuntimeException if the implementation rejects its input or aborts; the exception propagates unchanged
     */
    void parse(@NotNull final Parser parser);
}
