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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import org.jetbrains.annotations.NotNull;

/**
 * Centralizes eager diagnostic arguments for pass failures and false preservation claims.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PassDiagnostics {

    /**
     * Prevents construction of the stateless argument builder.
     */
    private PassDiagnostics() {
    }

    /**
     * Reports {@code AN0551} for one unexpected pass-related throwable.
     *
     * @param diagnostics the open collector
     * @param pass the captured pass name
     * @param failure the unexpected throwable
     */
    static void reportPassFailure(@NotNull final Diagnostics diagnostics,
            @NotNull final String pass,
            @NotNull final Throwable failure) {
        diagnostics.report(
                IrCodes.PASS_FAILED,
                null,
                Arg.code("pass", pass),
                Arg.code("exception", failure.getClass().getName()),
                Arg.text("message", messageOf(failure)));
    }

    /**
     * Reports {@code AN0552} for one changed result claimed as preserved.
     *
     * @param diagnostics the open collector
     * @param pass the captured pass name
     * @param analysis the stable analysis name
     */
    static void reportPreservedChanged(@NotNull final Diagnostics diagnostics,
            @NotNull final String pass,
            @NotNull final String analysis) {
        diagnostics.report(
                IrCodes.PRESERVED_ANALYSIS_CHANGED,
                null,
                Arg.code("pass", pass),
                Arg.code("analysis", analysis));
    }

    /**
     * Supplies a stable fallback when a throwable has no message.
     *
     * @param failure the throwable to render
     * @return its message or {@code no message}
     */
    @NotNull
    static String messageOf(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null ? "no message" : message;
    }
}
