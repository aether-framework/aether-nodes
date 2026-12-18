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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes parser totality, deterministic output, and iterative source-range invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureParserFuzzTest {

    @FuzzTest
    void fuzzParser(@NotNull final FuzzedDataProvider data) {
        final String text = arbitraryUtf16(data.consumeRemainingAsBytes());
        final ParseResult<MethodSyntax> first = SignatureParser.parseMethod(SourceText.of("<fuzz>", text));
        final ParseResult<MethodSyntax> second = SignatureParser.parseMethod(SourceText.of("<fuzz>", text));

        assertThat(first.aborted()).isEqualTo(second.aborted());
        assertThat(first.value()).isEqualTo(second.value());
        assertThat(first.diagnostics()).isEqualTo(second.diagnostics());
        if (!first.aborted()) {
            final MethodSyntax method = Objects.requireNonNull(first.value(), "non-aborted method");
            assertRanges(method, text.length());
        }
    }

    /**
     * Checks all produced ranges without recursively traversing input-shaped values.
     *
     * @param method the non-aborted syntax value
     * @param length the input length in UTF-16 units
     */
    private static void assertRanges(@NotNull final MethodSyntax method, final int length) {
        assertRange(method.start(), method.end(), 0, length);
        final ArrayDeque<Pending> pending = new ArrayDeque<>();
        pending.addLast(new Pending(method.returnType(), method.start(), method.end()));
        addAll(pending, method.typeParameters(), method.start(), method.end());
        addAll(pending, method.parameters(), method.start(), method.end());
        addAll(pending, method.exceptions(), method.start(), method.end());
        addAll(pending, method.features(), method.start(), method.end());

        while (!pending.isEmpty()) {
            final Pending item = pending.removeLast();
            final Object value = item.value();
            if (value instanceof final TypeSyntax type) {
                assertRange(type.start(), type.end(), item.parentStart(), item.parentEnd());
                if (type instanceof final TypeSyntax.Named named) {
                    addAll(pending, named.segments(), type.start(), type.end());
                }
            } else if (value instanceof final SegmentSyntax segment) {
                assertRange(segment.start(), segment.end(), item.parentStart(), item.parentEnd());
                if (segment.arguments() != null) {
                    addAll(pending, segment.arguments(), segment.start(), segment.end());
                }
            } else if (value instanceof final TypeArgSyntax argument) {
                assertRange(argument.start(), argument.end(), item.parentStart(), item.parentEnd());
                if (argument instanceof final TypeArgSyntax.Type exact) {
                    pending.addLast(new Pending(exact.type(), argument.start(), argument.end()));
                } else if (argument instanceof final TypeArgSyntax.Wildcard wildcard && wildcard.bound() != null) {
                    pending.addLast(new Pending(wildcard.bound(), argument.start(), argument.end()));
                }
            } else if (value instanceof final TypeParamSyntax parameter) {
                assertRange(parameter.start(), parameter.end(), item.parentStart(), item.parentEnd());
                addAll(pending, parameter.bounds(), parameter.start(), parameter.end());
            } else if (value instanceof final ParamSyntax parameter) {
                assertRange(parameter.start(), parameter.end(), item.parentStart(), item.parentEnd());
                pending.addLast(new Pending(parameter.type(), parameter.start(), parameter.end()));
            } else if (value instanceof final FeatureUse feature) {
                assertRange(feature.start(), feature.end(), item.parentStart(), item.parentEnd());
            } else {
                throw new AssertionError("unhandled syntax value " + value.getClass().getName());
            }
        }
    }

    /**
     * Adds a list of children with one enclosing source range.
     *
     * @param pending traversal work list
     * @param children children to append
     * @param parentStart enclosing inclusive offset
     * @param parentEnd enclosing exclusive offset
     */
    private static void addAll(@NotNull final ArrayDeque<Pending> pending,
                               @NotNull final List<?> children,
                               final int parentStart, final int parentEnd) {
        for (final Object child : children) {
            pending.addLast(new Pending(Objects.requireNonNull(child, "child"), parentStart, parentEnd));
        }
    }

    /**
     * Checks one child range against its input and parent bounds.
     *
     * @param start inclusive child offset
     * @param end exclusive child offset
     * @param parentStart inclusive parent offset
     * @param parentEnd exclusive parent offset
     */
    private static void assertRange(final int start, final int end, final int parentStart, final int parentEnd) {
        assertThat(start).isBetween(parentStart, parentEnd);
        assertThat(end).isBetween(start, parentEnd);
    }

    /**
     * Maps arbitrary bytes directly to UTF-16 code units, retaining lone surrogates and odd trailing bytes.
     *
     * @param bytes fuzzer-provided bytes
     * @return a string containing every generated code unit
     */
    @NotNull
    private static String arbitraryUtf16(@NotNull final byte @NotNull [] bytes) {
        final char[] chars = new char[(bytes.length + 1) / 2];
        for (int index = 0; index < chars.length; index++) {
            final int low = bytes[index * 2] & 0xFF;
            final int high = index * 2 + 1 < bytes.length ? bytes[index * 2 + 1] & 0xFF : 0;
            chars[index] = (char) (low | high << 8);
        }
        return new String(chars);
    }

    /**
     * Carries one syntax value and the enclosing source range in the iterative work list.
     *
     * @param value syntax value to inspect
     * @param parentStart enclosing inclusive offset
     * @param parentEnd enclosing exclusive offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull Object value, int parentStart, int parentEnd) {
    }
}
