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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Parses external-tool diagnostics without attributing them to guest source.
 *
 * <p>Implementations accept arbitrary text, never throw because text is malformed, count lines they cannot interpret,
 * and return deterministic output in time linear in the input. A separately captured structured log can be supplied
 * through {@code structuredOutput}; ordinary tool invocation passes {@code null} because supported compilers write
 * structured diagnostics to standard error.
 *
 * <p>Implementations are thread-safe. Callers may invoke built-in parser instances concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticParsers
 */
@FunctionalInterface
public interface DiagnosticParser {

    /**
     * Parses standard error and an optional separately captured structured log.
     *
     * @param stderr decoded UTF-8 standard error
     * @param structuredOutput complete separately captured structured log, or {@code null}
     * @return parsed diagnostics and an unparsed-line count
     * @throws NullPointerException if {@code stderr} is {@code null}
     */
    @NotNull
    ParsedToolOutput parse(@NotNull final String stderr, @Nullable final String structuredOutput);
}
