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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.examples.packets.PacketKind.EQ;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.IDENT;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.L_BRACE;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.NUMBER;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.PACKET;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.R_BRACE;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.SEMI;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.STRUCT;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;

/**
 * Parses the flat packet-layout grammar directly into immutable records.
 *
 * <p>The grammar uses value mode and therefore records no syntax tree. Recovery scopes retain declarations after local
 * mistakes while every successful loop iteration consumes at least one token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PacketParser extends ParserBase<PacketKind> {

    /**
     * Creates a packet grammar facade over one single-use parser.
     *
     * @param parser the parser receiving grammar operations
     * @throws NullPointerException if {@code parser} is {@code null}
     * @throws IllegalArgumentException if the parser uses a foreign vocabulary
     */
    PacketParser(@NotNull final Parser parser) {
        super(parser, PacketKind.KINDS);
    }

    // @formatter:off
    // @start region="packetParser"
    /**
     * Parses every top-level packet or structure declaration through end of input.
     *
     * <p>Unexpected tokens, including unmatched braces, become individual error nodes so a closer cannot terminate
     * file-level recovery before a following declaration.
     *
     * @return an immutable declaration list in source order
     */
    @NotNull
    List<Layout> file() {
        final List<Layout> layouts = new ArrayList<>();
        while (!this.atEof()) {
            final int mark = this.parser().position();
            if (this.at(STRUCT) || this.at(PACKET)) {
                final Layout layout = this.layout();
                if (layout != null) {
                    layouts.add(layout);
                }
            } else {
                this.bumpError("expected `struct` or `packet`");
            }
            this.parser().requireAdvanced(mark);
        }
        return List.copyOf(layouts);
    }

    /**
     * Parses one declaration and omits it only when its required name is absent.
     *
     * @return the recovered declaration, or {@code null} when no name was parsed
     */
    @Nullable
    private Layout layout() {
        final boolean packet = this.at(PACKET);
        this.bump();
        final Span nameSpan = this.parser().currentSpan();
        final String nameText = this.takeText(IDENT);
        final ParsedId parsedId = packet ? this.packetHeader(nameSpan) : new ParsedId(-1, nameSpan);
        final List<Field> fields = new ArrayList<>();
        if (this.expect(L_BRACE)) {
            try (final var _ = this.recoverAt(this.set(R_BRACE, STRUCT, PACKET))) {
                while (this.at(IDENT)) {
                    final Span typeSpan = this.parser().currentSpan();
                    final String typeText = this.takeText(IDENT);
                    final Span fieldSpan = this.parser().currentSpan();
                    final String fieldText = this.takeText(IDENT);
                    this.expect(SEMI);
                    if (!fieldText.isEmpty()) {
                        fields.add(new Field(Name.of(typeText), typeSpan, Name.of(fieldText), fieldSpan));
                    }
                }
            }
            this.expect(R_BRACE);
        }
        if (nameText.isEmpty()) {
            return null;
        }
        return new Layout(
                Name.of(nameText), nameSpan, packet, parsedId.value(), parsedId.span(), List.copyOf(fields));
    }
    // @end
    // @formatter:on

    /**
     * Parses the equals sign and optional packet-id literal while preserving the declaration-name fallback span.
     *
     * @param nameSpan declaration-name span used when the equals sign is absent
     * @return decoded packet identifier and its diagnostic span
     */
    @NotNull
    private ParsedId packetHeader(@NotNull final Span nameSpan) {
        if (!this.expect(EQ)) {
            return new ParsedId(-1, nameSpan);
        }
        final Span idSpan = this.parser().currentSpan();
        return new ParsedId(this.packetId(), idSpan);
    }

    // @formatter:off
    // @start region="packetId"
    /**
     * Decodes the current integer token in decimal, hexadecimal, octal or binary notation.
     *
     * @return a non-negative signed-integer packet id, or {@code -1} after a reported error
     */
    private int packetId() {
        if (!this.at(NUMBER)) {
            this.parser().errorExpected();
            return -1;
        }
        final Span span = this.parser().currentSpan();
        final String text = this.takeText(NUMBER);
        final int radix = radix(text);
        final int start = radix == 10 ? 0 : 2;
        return switch (IntegerLiterals.parseLong(text, start, text.length(), radix, -1, false)) {
            case IntegerResult.Value(final long bits) when bits <= Integer.MAX_VALUE -> (int) bits;
            case IntegerResult.Value(_), IntegerResult.Overflow(_) -> {
                this.report(PacketCodes.PACKET_ID_RANGE, PacketCodes.PACKET_ID_RANGE.message(), span);
                yield -1;
            }
            case IntegerResult.Malformed(_, _) -> -1;
        };
    }
    // @end
    // @formatter:on

    /**
     * Determines the integer radix from a lexer-accepted prefix.
     *
     * @param text complete integer token text
     * @return radix 2, 8, 10 or 16
     */
    private static int radix(@NotNull final String text) {
        if (text.length() < 2 || text.charAt(0) != '0') {
            return 10;
        }
        return switch (text.charAt(1)) {
            case 'x', 'X' -> 16;
            case 'o', 'O' -> 8;
            case 'b', 'B' -> 2;
            default -> 10;
        };
    }

    /**
     * Carries a decoded packet identifier together with its exact source span.
     *
     * @param value decoded id or {@code -1}
     * @param span literal or declaration-name span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedId(int value, @NotNull Span span) {
    }
}
