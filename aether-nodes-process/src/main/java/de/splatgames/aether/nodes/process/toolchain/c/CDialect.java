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

package de.splatgames.aether.nodes.process.toolchain.c;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies an ISO C revision requested from a C compiler driver.
 *
 * <p>Each value maps to the same GNU-style argument for gcc and clang. Additional revisions may be added in later
 * releases, so an exhaustive source switch includes a {@code default} branch. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CSafetyProfile#withDialect(CDialect)
 */
public enum CDialect {

    /**
     * ISO/IEC 9899:2011.
     */
    C11("-std=c11"),

    /**
     * ISO/IEC 9899:2018, conventionally selected as C17.
     */
    C17("-std=c17");

    /**
     * Compiler-driver argument selecting the revision.
     */
    @NotNull
    private final String argument;

    /**
     * Associates one revision with its compiler argument.
     *
     * @param argument GNU-style compiler argument
     */
    CDialect(@NotNull final String argument) {
        this.argument = argument;
    }

    /**
     * Returns the compiler-driver argument selecting the revision.
     *
     * @return {@code -std=c11} or {@code -std=c17}
     */
    @NotNull
    @Contract(pure = true)
    public String argument() {
        return this.argument;
    }
}
