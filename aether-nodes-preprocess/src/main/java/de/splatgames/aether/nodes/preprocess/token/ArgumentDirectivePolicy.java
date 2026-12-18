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

package de.splatgames.aether.nodes.preprocess.token;

/**
 * Selects how an engine that recognizes directives handles a directive inside macro arguments.
 *
 * <p>The set of policies is closed forever, so exhaustive switches over the constants are safe. The policy is applied
 * only by engines that recognize token directives; it does not change ordinary macro argument collection. The default
 * is {@link #PROCESS}. Under {@link #REJECT}, the first directive reports {@code AN0432}, the invocation recovers as an
 * error token, and no directive in that argument list is applied. A directive between a function-like macro name and
 * its opening parenthesis is outside the arguments and therefore follows normal processing under either policy.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenDirectiveSyntax
 * @see TokenPreprocessor.Builder#directivesInArguments(ArgumentDirectivePolicy)
 */
public enum ArgumentDirectivePolicy {

    /**
     * Processes the directive line as though the surrounding invocation were absent.
     */
    PROCESS,

    /**
     * Reports {@code AN0432} and recovers at the invocation's closing delimiter.
     */
    REJECT
}
