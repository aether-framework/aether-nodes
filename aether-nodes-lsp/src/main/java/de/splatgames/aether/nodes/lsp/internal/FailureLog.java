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

package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lsp.LspCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.PrintStream;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;

/**
 * Writes a failed request to the server log by exception classes and stack frames only.
 *
 * <p>The message of an exception may carry text of the files open in the editor, and the server log is kept by the
 * host. The log entry therefore names the class of the failure, of each cause as {@code caused by} and of each
 * suppressed exception as {@code suppressed}, each followed by its frames, but never a message. The answer sent to the
 * editor is not affected. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class FailureLog {

    /**
     * Most frames written for one exception.
     */
    private static final int MAX_FRAMES = 64;

    /**
     * Most exceptions written for one failure, causes and suppressed ones included.
     */
    private static final int MAX_EXCEPTIONS = 16;

    /**
     * Prevents construction of the stateless utility.
     */
    private FailureLog() {
    }

    /**
     * Writes one failed request.
     *
     * @param out log stream
     * @param method protocol method whose handler failed
     * @param failure unexpected failure
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void requestFailed(@NotNull final PrintStream out,
                                     @NotNull final String method,
                                     @NotNull final Throwable failure) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(failure, "failure");
        final StringBuilder text = new StringBuilder();
        text.append(LspCodes.REQUEST_FAILED.defaultSeverity().label())
                .append('[').append(LspCodes.REQUEST_FAILED.id()).append("]: ")
                .append(LspCodes.REQUEST_FAILED.template().bind(
                        Arg.code("method", method),
                        Arg.text("exception", failure.getClass().getName())).toPlainString())
                .append('\n');
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.add(failure);
        final int[] budget = {MAX_EXCEPTIONS - 1};
        frames(text, failure, "");
        related(text, failure, "", seen, budget);
        out.print(text);
        out.flush();
    }

    /**
     * Appends the causes and suppressed exceptions of one exception, depth first.
     *
     * @param text log entry under construction
     * @param failure exception whose relatives are written
     * @param indent indentation of the exception
     * @param seen exceptions already written
     * @param budget remaining number of exceptions that may be written
     */
    private static void related(@NotNull final StringBuilder text,
                                @NotNull final Throwable failure,
                                @NotNull final String indent,
                                @NotNull final Set<Throwable> seen,
                                @NotNull final int[] budget) {
        for (final Throwable suppressed : failure.getSuppressed()) {
            write(text, suppressed, indent + "\t", "suppressed ", seen, budget);
        }
        final Throwable cause = failure.getCause();
        if (cause != null) {
            write(text, cause, indent, "caused by ", seen, budget);
        }
    }

    /**
     * Appends one related exception and its relatives unless it was written before or the budget is spent.
     *
     * @param text log entry under construction
     * @param failure related exception
     * @param indent indentation of the exception
     * @param prefix {@code caused by } or {@code suppressed }
     * @param seen exceptions already written
     * @param budget remaining number of exceptions that may be written
     */
    private static void write(@NotNull final StringBuilder text,
                              @NotNull final Throwable failure,
                              @NotNull final String indent,
                              @NotNull final String prefix,
                              @NotNull final Set<Throwable> seen,
                              @NotNull final int[] budget) {
        if (!seen.add(failure)) {
            text.append(indent).append(prefix).append(failure.getClass().getName()).append(" (repeated)\n");
            return;
        }
        if (budget[0] <= 0) {
            text.append(indent).append("... further exceptions omitted\n");
            return;
        }
        budget[0]--;
        text.append(indent).append(prefix).append(failure.getClass().getName()).append('\n');
        frames(text, failure, indent);
        related(text, failure, indent, seen, budget);
    }

    /**
     * Appends the frames of one exception.
     *
     * @param text log entry under construction
     * @param failure exception whose frames are written
     * @param indent indentation of the exception
     */
    private static void frames(@NotNull final StringBuilder text,
                               @NotNull final Throwable failure,
                               @NotNull final String indent) {
        final StackTraceElement[] frames = failure.getStackTrace();
        final int shown = Math.min(frames.length, MAX_FRAMES);
        for (int index = 0; index < shown; index++) {
            text.append(indent).append("\tat ").append(frames[index]).append('\n');
        }
        if (frames.length > shown) {
            text.append(indent).append("\t... ").append(frames.length - shown).append(" more frames\n");
        }
    }
}
