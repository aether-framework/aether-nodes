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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes how token preprocessing recognizes one directive line.
 *
 * <h2>Contract</h2>
 * A directive begins when the configured non-trivia introducer is the first significant token of an input unit or
 * follows a newline outside {@link #spliceTrivia()}. It ends at the first later newline outside those splice kinds.
 * The next significant token of any kind is its name. A logical line containing only the introducer is a null
 * directive: the engine consumes it without a handler call, occurrence, step, or diagnostic. Macro-produced tokens are
 * not input lines and are never recognized. C-like configurations include backslash-newline and multi-line-comment
 * trivia in the splice set so their internal newlines do not create false directive starts.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenDirectiveSyntax :
 * final TokenDirectiveSyntax syntax = TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
 *         .withSpliceTrivia(KindSet.of(KINDS.kind(Kind.SPLICE)));
 * return syntax;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArgumentDirectivePolicy
 * @see TokenPreprocessor.Builder#directives(TokenDirectiveSyntax)
 */
public final class TokenDirectiveSyntax {

    /**
     * Stores the significant token that starts a directive.
     */
    @NotNull
    private final SyntaxKind introducer;

    /**
     * Stores trivia whose contained newlines splice adjacent physical lines.
     */
    @NotNull
    private final KindSet spliceTrivia;

    /**
     * Creates a validated immutable syntax value.
     *
     * @param introducer the significant line-start token
     * @param spliceTrivia trivia whose newlines do not terminate the directive
     */
    private TokenDirectiveSyntax(@NotNull final SyntaxKind introducer, @NotNull final KindSet spliceTrivia) {
        this.introducer = introducer;
        this.spliceTrivia = spliceTrivia;
    }

    /**
     * Creates a line-start syntax with no splice trivia.
     *
     * @param introducer the non-trivia, non-EOF token that starts directives
     * @return a new immutable directive syntax
     * @throws NullPointerException if {@code introducer} is {@code null}
     * @throws IllegalArgumentException if {@code introducer} is not a significant non-EOF token kind
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TokenDirectiveSyntax lineStart(@NotNull final SyntaxKind introducer) {
        Objects.requireNonNull(introducer, "introducer");
        requireIntroducer(introducer);
        return new TokenDirectiveSyntax(introducer, KindSet.empty(introducer.registry()));
    }

    /**
     * Returns a copy that recognizes newlines in selected trivia as line splices.
     *
     * @param kinds the trivia kinds from the introducer's registry
     * @return a new syntax with the supplied immutable set
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if a kind is foreign or is not trivia
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TokenDirectiveSyntax withSpliceTrivia(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        if (kinds.registry() != this.introducer.registry()) {
            throw new IllegalArgumentException("splice trivia must use the introducer registry");
        }
        for (final SyntaxKind kind : kinds.toList()) {
            if (!kind.isTrivia()) {
                throw new IllegalArgumentException("splice kind must be trivia: " + kind);
            }
        }
        return new TokenDirectiveSyntax(this.introducer, kinds);
    }

    /**
     * Returns the significant token kind that starts a directive at a logical line start.
     *
     * @return the configured introducer
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind introducer() {
        return this.introducer;
    }

    /**
     * Returns trivia kinds whose internal newlines splice physical lines.
     *
     * @return the immutable configured set, empty by default
     */
    @NotNull
    @Contract(pure = true)
    public KindSet spliceTrivia() {
        return this.spliceTrivia;
    }

    /**
     * Compares the registry-interned introducer and splice-trivia value.
     *
     * @param other the candidate value
     * @return {@code true} when both components agree
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof TokenDirectiveSyntax syntax
                && this.introducer == syntax.introducer
                && this.spliceTrivia.equals(syntax.spliceTrivia));
    }

    /**
     * Returns a deterministic hash based on the registry-local introducer id and splice set.
     *
     * @return the stable component hash
     */
    @Override
    public int hashCode() {
        return 31 * this.introducer.id() + this.spliceTrivia.hashCode();
    }

    /**
     * Returns a bounded configuration summary without enumerating the splice set.
     *
     * @return the introducer display and splice-kind count
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenDirectiveSyntax[lineStart " + this.introducer.display()
                + ", splice " + this.spliceTrivia.size() + " kinds]";
    }

    /**
     * Rejects kinds that cannot introduce directives.
     *
     * @param introducer the candidate kind
     * @throws IllegalArgumentException if the kind is trivia, EOF, or not a token
     */
    private static void requireIntroducer(@NotNull final SyntaxKind introducer) {
        if (!introducer.isToken() || introducer.isTrivia() || introducer.isEof()) {
            throw new IllegalArgumentException("directive introducer must be a significant non-EOF token: "
                    + introducer);
        }
    }
}
