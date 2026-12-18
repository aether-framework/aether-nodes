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

package de.splatgames.aether.nodes.preprocess;

/**
 * Selects how a preprocessing engine responds to supported expansion overflows.
 *
 * <p>The set of constants is closed forever, so exhaustive switches are safe. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum OverflowAction {

    /**
     * Reports one error, marks the run as budget-exhausted, and truncates output after the offending invocation.
     */
    ABORT,

    /**
     * Keeps an over-deep or over-large invocation verbatim as error output and continues with half the effective depth.
     *
     * <p>The reduced depth is never below one. Continuing applies only to expansion depth ({@code AN0483}) and
     * per-invocation output ({@code AN0482}); step and total-output exhaustion always abort the run.
     */
    CONTINUE
}
