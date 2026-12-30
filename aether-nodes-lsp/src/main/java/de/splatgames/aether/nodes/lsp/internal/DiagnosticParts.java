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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Computes the parts of a published diagnostic by which a client's copy is recognized later.
 *
 * <p>Publication and code actions share these rules: a code action names a diagnostic the client shows only when both
 * compute the same headline and range.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class DiagnosticParts {

    /**
     * Prevents construction of the stateless rule namespace.
     */
    private DiagnosticParts() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the headline, making framework bugs explicit to the client.
     *
     * @param diagnostic original diagnostic
     * @return plain headline text
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @NotNull
    public static String headline(@NotNull final Diagnostic diagnostic) {
        final String plain = diagnostic.message().toPlainString();
        return diagnostic.severity() == Severity.BUG ? "internal error: " + plain : plain;
    }

    /**
     * Converts a physical source range after clamping stale endpoints to current text.
     *
     * @param range physical range
     * @param converter current target positions
     * @return clamped LSP range
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LspRange clampedRange(@NotNull final TextRange range, @NotNull final PositionConverter converter) {
        final int end = Math.min(range.end(), converter.text().length());
        final int start = Math.min(range.start(), end);
        return converter.toRange(TextRange.of(start, end));
    }
}
