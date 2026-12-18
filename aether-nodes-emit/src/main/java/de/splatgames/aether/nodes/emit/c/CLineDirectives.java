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

package de.splatgames.aether.nodes.emit.c;

import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Emits strict UTF-8 {@code #line} directives for mapping generated statements to presumed source locations.
 *
 * <p>A directive sets the presumed line number of the next generated line. A statement spanning multiple physical
 * lines advances that number, so callers re-emit a directive before each mapped statement. In particular, a statement
 * at 2,147,483,647 cannot safely be followed by an implicitly numbered line.
 *
 * <p>The presumed name is normally an opaque key registered with a tool-diagnostic mapper. C permits escaped newline
 * bytes in the name, but such a key is unsuitable for line-oriented textual diagnostics. Indentation inserted before
 * the {@code #} by {@link de.splatgames.aether.nodes.emit.CodeWriter#line(CharSequence)} is accepted by supported gcc
 * and clang modes. The utility is stateless and thread-safe; spelling is linear in the presumed-name length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CLineDirectives {

    /**
     * Prevents construction of the directive utility.
     */
    private CLineDirectives() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a C line-control directive without appending a line terminator.
     *
     * <p>The presumed name is encoded as strict UTF-8 and escaped using the same trigraph-safe byte table as
     * {@link CLiterals#string(byte[])}. Unlike ordinary string output it remains one quoted directive name and is never
     * split. A backend converts a lone-surrogate failure to {@code AN0700} through
     * {@link de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics#unrepresentable} at the guest span.
     *
     * @param line the 1-based presumed line number assigned to the next generated line
     * @param presumedName the opaque presumed-file key, which may be empty
     * @return an ASCII-only {@code #line} directive without a terminator
     * @throws NullPointerException if {@code presumedName} is {@code null}
     * @throws IllegalArgumentException if {@code line} is less than one, the name contains a lone surrogate, or the
     *         output would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String directive(@Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                   @NotNull final String presumedName) {
        Objects.requireNonNull(presumedName, "presumedName");
        if (line < 1) {
            throw new IllegalArgumentException(
                    "line must be between 1 and 2147483647, got " + line);
        }
        final byte[] bytes = StrictUtf8.encode(presumedName);
        long length = 9L + Integer.toString(line).length();
        for (final byte value : bytes) {
            length += CEscapes.escapedLength(Byte.toUnsignedInt(value), false);
        }
        final StringBuilder result = new StringBuilder(CEscapes.checkedLength(length, "C line directive"));
        result.append("#line ").append(line).append(" \"");
        for (final byte value : bytes) {
            CEscapes.appendByte(result, Byte.toUnsignedInt(value), false);
        }
        return result.append('"').toString();
    }
}
