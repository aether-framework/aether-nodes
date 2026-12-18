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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Carries one parsed external-tool message before it is mapped to a framework diagnostic.
 *
 * <p>Children are supplementary messages retained in tool order. Nesting is limited to {@value #MAX_DEPTH} levels so
 * generated record equality and list equality remain stack-safe. The value is immutable and thread-safe.
 *
 * @param severity tool-reported severity
 * @param message exact message without the severity prefix or a recognised option suffix
 * @param option option named by the tool as the reason, or {@code null}
 * @param location exact tool-reported position, or {@code null}
 * @param children immutable supplementary messages in tool order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticParser
 */
public record ToolDiagnostic(@NotNull ToolSeverity severity,
        @NotNull String message,
        @Nullable String option,
        @Nullable ToolLocation location,
        @NotNull @Unmodifiable List<ToolDiagnostic> children) {

    /**
     * Maximum number of diagnostic levels, counting a top-level message as level one.
     */
    public static final int MAX_DEPTH = 32;

    /**
     * Maximum message contribution to the bounded text form.
     */
    private static final int MAX_TEXT_MESSAGE = 120;

    /**
     * GNU undefined-reference phrase.
     */
    @NotNull
    private static final String UNDEFINED_REFERENCE = "undefined reference to ";

    /**
     * LLVM linker undefined-symbol phrase.
     */
    @NotNull
    private static final String UNDEFINED_SYMBOL = "undefined symbol: ";

    /**
     * Snapshots children and validates the maximum nesting depth iteratively.
     *
     * @throws NullPointerException if {@code severity}, {@code message}, {@code children}, or a child is {@code null}
     * @throws IllegalArgumentException if nesting exceeds {@link #MAX_DEPTH}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolDiagnostic {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
        final ArrayDeque<DepthEntry> pending = new ArrayDeque<>();
        for (final ToolDiagnostic child : children) {
            pending.addLast(new DepthEntry(child, 2));
        }
        while (!pending.isEmpty()) {
            final DepthEntry entry = pending.removeLast();
            if (entry.depth() > MAX_DEPTH) {
                throw new IllegalArgumentException("tool diagnostic nesting exceeds " + MAX_DEPTH + " levels");
            }
            for (final ToolDiagnostic child : entry.diagnostic().children()) {
                pending.addLast(new DepthEntry(child, entry.depth() + 1));
            }
        }
    }

    /**
     * Creates a locationless leaf diagnostic.
     *
     * @param severity tool-reported severity
     * @param message exact message text
     * @return a new diagnostic without option, location, or children
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ToolDiagnostic of(@NotNull final ToolSeverity severity, @NotNull final String message) {
        return new ToolDiagnostic(severity, message, null, null, List.of());
    }

    /**
     * Extracts a symbol named by common GNU and LLVM linker messages.
     *
     * <p>GNU forms retain apostrophes inside a symbol and therefore close at the final ASCII or right-curly apostrophe.
     * LLVM {@code undefined symbol:} forms use the trimmed remainder. Malformed or empty forms return {@code null}.
     *
     * @return the undefined linker symbol, or {@code null} when the message does not contain a complete form
     */
    @Nullable
    @Contract(pure = true)
    public String undefinedSymbol() {
        final int reference = this.message.indexOf(UNDEFINED_REFERENCE);
        if (reference >= 0) {
            final int open = reference + UNDEFINED_REFERENCE.length();
            if (open >= this.message.length()) {
                return null;
            }
            final char quote = this.message.charAt(open);
            if (quote != '`' && quote != '\'' && quote != '‘') {
                return null;
            }
            final int asciiClose = this.message.lastIndexOf('\'');
            final int curlyClose = this.message.lastIndexOf('’');
            final int close = Math.max(asciiClose, curlyClose);
            if (close <= open) {
                return null;
            }
            final String symbol = this.message.substring(open + 1, close);
            return symbol.isEmpty() ? null : symbol;
        }
        final int undefined = this.message.indexOf(UNDEFINED_SYMBOL);
        if (undefined >= 0) {
            final String symbol = this.message.substring(undefined + UNDEFINED_SYMBOL.length()).trim();
            return symbol.isEmpty() ? null : symbol;
        }
        return null;
    }

    /**
     * Compares every parsed component in tool order.
     *
     * @param other candidate value
     * @return {@code true} when all components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ToolDiagnostic diagnostic
                && this.severity == diagnostic.severity
                && this.message.equals(diagnostic.message)
                && Objects.equals(this.option, diagnostic.option)
                && Objects.equals(this.location, diagnostic.location)
                && this.children.equals(diagnostic.children);
    }

    /**
     * Computes a deterministic component hash without enum identity.
     *
     * @return the ordered component hash
     */
    @Override
    public int hashCode() {
        int hash = this.severity.ordinal();
        hash = 31 * hash + this.message.hashCode();
        hash = 31 * hash + Objects.hashCode(this.option);
        hash = 31 * hash + Objects.hashCode(this.location);
        return 31 * hash + this.children.hashCode();
    }

    /**
     * Returns a bounded summary that never traverses child diagnostics.
     *
     * @return severity, optional bounded location, a surrogate-safe message prefix, and child count
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("ToolDiagnostic[").append(this.severity);
        if (this.location != null) {
            text.append(' ').append(truncate(this.location.toString(), MAX_TEXT_MESSAGE));
        }
        return text.append(" \"")
                .append(truncate(this.message, MAX_TEXT_MESSAGE))
                .append("\" children=")
                .append(this.children.size())
                .append(']')
                .toString();
    }

    /**
     * Cuts text without leaving half of a surrogate pair at the boundary.
     *
     * @param text text to bound
     * @param maximum maximum complete length including an ellipsis
     * @return unchanged text or a prefix ending in three ASCII dots
     */
    @NotNull
    private static String truncate(@NotNull final String text, final int maximum) {
        if (text.length() <= maximum) {
            return text;
        }
        int end = maximum - 3;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Associates one already validated child with its prospective depth below the new value.
     *
     * @param diagnostic child being inspected
     * @param depth one-based depth in the new tree
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DepthEntry(@NotNull ToolDiagnostic diagnostic, int depth) {
    }
}
