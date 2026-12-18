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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares the token and node kinds of Java-like JVM signature syntax.
 *
 * <p>The shared binding belongs to a private registry under namespace {@code jvmsig}; kinds from another language must
 * not be mixed with it. The shared vocabulary treats angle brackets as a bracket pair in addition to parentheses and
 * square brackets, allowing parser recovery and nesting overflow to skip complete type-argument groups.
 *
 * <p>The declarations, binding, and vocabulary are immutable and thread-safe. The enum belongs to an experimental
 * package, so its constants may change before promotion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureLexer
 * @see SignatureParser
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum SignatureKind implements KindDeclaration {

    /**
     * Java identifier token.
     */
    IDENT(KindSpec.token().withDisplay("an identifier")),
    /**
     * Annotation marker.
     */
    AT(KindSpec.fixed("@")),
    /**
     * Opening type-argument delimiter.
     */
    LT(KindSpec.fixed("<")),
    /**
     * Closing type-argument delimiter.
     */
    GT(KindSpec.fixed(">")),
    /**
     * Opening array bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),
    /**
     * Closing array bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),
    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),
    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),
    /**
     * List separator.
     */
    COMMA(KindSpec.fixed(",")),
    /**
     * Qualified-name separator.
     */
    DOT(KindSpec.fixed(".")),
    /**
     * Variable-arity ellipsis.
     */
    ELLIPSIS(KindSpec.fixed("...")),
    /**
     * Wildcard marker.
     */
    QUESTION(KindSpec.fixed("?")),
    /**
     * Intersection-bound separator.
     */
    AMP(KindSpec.fixed("&")),
    /**
     * Optional declaration terminator.
     */
    SEMI(KindSpec.fixed(";")),
    /**
     * {@code void} keyword.
     */
    VOID(KindSpec.keyword("void")),
    /**
     * {@code boolean} keyword.
     */
    BOOLEAN(KindSpec.keyword("boolean")),
    /**
     * {@code byte} keyword.
     */
    BYTE(KindSpec.keyword("byte")),
    /**
     * {@code char} keyword.
     */
    CHAR(KindSpec.keyword("char")),
    /**
     * {@code short} keyword.
     */
    SHORT(KindSpec.keyword("short")),
    /**
     * {@code int} keyword.
     */
    INT(KindSpec.keyword("int")),
    /**
     * {@code long} keyword.
     */
    LONG(KindSpec.keyword("long")),
    /**
     * {@code float} keyword.
     */
    FLOAT(KindSpec.keyword("float")),
    /**
     * {@code double} keyword.
     */
    DOUBLE(KindSpec.keyword("double")),
    /**
     * {@code extends} keyword.
     */
    EXTENDS(KindSpec.keyword("extends")),
    /**
     * {@code super} keyword.
     */
    SUPER(KindSpec.keyword("super")),
    /**
     * {@code throws} keyword.
     */
    THROWS(KindSpec.keyword("throws")),
    /**
     * {@code final} keyword.
     */
    FINAL(KindSpec.keyword("final")),
    /**
     * {@code class} keyword.
     */
    CLASS(KindSpec.keyword("class")),
    /**
     * {@code interface} keyword.
     */
    INTERFACE(KindSpec.keyword("interface")),
    /**
     * {@code implements} keyword.
     */
    IMPLEMENTS(KindSpec.keyword("implements")),
    /**
     * {@code this} keyword.
     */
    THIS(KindSpec.keyword("this")),
    /**
     * Any declaration modifier without its own fixed kind.
     */
    MODIFIER(KindSpec.token().withDisplay("a modifier")),
    /**
     * Any keyword or literal spelling excluded from identifiers without its own fixed kind.
     */
    RESERVED(KindSpec.token().withDisplay("a non-identifier word")),
    /**
     * String literal skipped inside an annotation.
     */
    STRING(KindSpec.token().withDisplay("a string literal")),
    /**
     * Character literal skipped inside an annotation.
     */
    CHAR_LITERAL(KindSpec.token().withDisplay("a character literal")),
    /**
     * Number-like token skipped inside an annotation.
     */
    NUMBER(KindSpec.token().withDisplay("a number")),
    /**
     * Punctuation skipped inside an annotation or rejected as trailing input.
     */
    PUNCT(KindSpec.token().withDisplay("punctuation")),
    /**
     * Java whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),
    /**
     * Input that has no signature lexical rule.
     */
    ERROR_TOKEN(KindSpec.errorToken()),
    /**
     * Mandatory end-of-input token.
     */
    EOF(KindSpec.eof()),
    /**
     * Complete method-signature node.
     */
    METHOD_SIG(KindSpec.node()),
    /**
     * Complete constructor-signature node.
     */
    CONSTRUCTOR_SIG(KindSpec.node()),
    /**
     * Complete field-signature node.
     */
    FIELD_SIG(KindSpec.node()),
    /**
     * Complete class-header node.
     */
    CLASS_HEADER(KindSpec.node()),
    /**
     * Formal type-parameter list node.
     */
    TYPE_PARAMS(KindSpec.node()),
    /**
     * One formal type-parameter node.
     */
    TYPE_PARAM(KindSpec.node()),
    /**
     * Formal parameter list node.
     */
    PARAMS(KindSpec.node()),
    /**
     * One formal parameter node.
     */
    PARAM(KindSpec.node()),
    /**
     * Any parsed type node.
     */
    TYPE(KindSpec.node()),
    /**
     * Class or interface type node.
     */
    CLASS_TYPE(KindSpec.node()),
    /**
     * One qualified class-type segment node.
     */
    SEGMENT(KindSpec.node()),
    /**
     * Generic type-argument list node.
     */
    TYPE_ARGS(KindSpec.node()),
    /**
     * One generic type-argument node.
     */
    TYPE_ARG(KindSpec.node()),
    /**
     * Wildcard type-argument node.
     */
    WILDCARD(KindSpec.node()),
    /**
     * Array-dimension run node.
     */
    DIMS(KindSpec.node()),
    /**
     * Throws-clause node.
     */
    THROWS_CLAUSE(KindSpec.node()),
    /**
     * Source annotation node.
     */
    ANNOTATION(KindSpec.node()),
    /**
     * Declaration-modifier run node.
     */
    MODIFIERS(KindSpec.node()),
    /**
     * Recovered malformed syntax node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Maps declarations to kinds in the kit-private registry.
     */
    @NotNull
    private static final EnumKinds<SignatureKind> KINDS =
            KindRegistry.create().register("jvmsig", SignatureKind.class);

    /**
     * Adds angle brackets to the conventional bracket pairs.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary().toBuilder()
            .bracket(KINDS.kind(LT), KINDS.kind(GT))
            .build();

    /**
     * Retains the immutable declaration properties copied during registration.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration constant.
     *
     * @param spec the immutable kind properties
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    SignatureKind(@NotNull final KindSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    /**
     * Returns the properties copied into the registered syntax kind.
     *
     * @return the constant's immutable specification
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public KindSpec spec() {
        return this.spec;
    }

    /**
     * Returns the shared enum-to-kind binding in the kit-private registry.
     *
     * @return the same immutable binding on every call
     */
    @NotNull
    @Contract(pure = true)
    public static EnumKinds<SignatureKind> kinds() {
        return KINDS;
    }

    /**
     * Returns the shared lexer and parser vocabulary.
     *
     * @return the same immutable vocabulary, including the {@code <}/{@code >} bracket pair, on every call
     */
    @NotNull
    @Contract(pure = true)
    public static Vocabulary vocabulary() {
        return VOCABULARY;
    }
}
