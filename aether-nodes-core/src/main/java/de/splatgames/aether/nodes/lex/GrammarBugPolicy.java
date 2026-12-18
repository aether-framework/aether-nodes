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

package de.splatgames.aether.nodes.lex;

/**
 * Selects how lexer and parser drivers handle a grammar implementation that violates its framework contract.
 *
 * <p>The set of policies is closed for compatibility. {@link #REPORT} is suitable for production tools because it
 * preserves a usable, lossless result and records a bug diagnostic. {@link #THROW} exposes the original contract
 * exception and is intended for grammar tests. An aborted run does not invoke its finish callback under either policy.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and safe to share between runs and threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LexOptions#withContractPolicy(GrammarBugPolicy)
 * @see LexerContractException
 */
public enum GrammarBugPolicy {

    /**
     * Stops the run and represents the violation as a bug diagnostic in a lossless result.
     */
    REPORT,

    /**
     * Propagates the unchanged contract exception to the caller.
     */
    THROW
}
