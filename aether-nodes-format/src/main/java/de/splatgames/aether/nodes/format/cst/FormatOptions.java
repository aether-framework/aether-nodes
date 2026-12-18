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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.function.Function;

/**
 * Stores immutable settings for one concrete-syntax formatter.
 *
 * <p>A builder requires the comment kinds of the formatted language. Defaults use {@link PrintOptions#defaults()},
 * {@link CommentRule#defaults()}, one preserved blank line, {@link SyntaxErrorPolicy#VERBATIM}, and no verification
 * parser. An empty comment set is valid. The set's kind registry must match the formatted tree and is checked when a
 * formatting call builds its comment map.
 *
 * <h2>Verification</h2>
 * A configured parser receives the printed text once on the calling thread and returns a tree of the same language.
 * The formatter compares kind identity and token text, then formats that reparsed tree once more to check idempotence.
 * Returning {@code null} or throwing from the parser fails the call; callback exceptions propagate unchanged.
 *
 * <h2>Identity and thread safety</h2>
 * Instances deliberately retain identity equality because they can hold functions. They are immutable and thread-safe
 * when the comment rule and verification parser are thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Formatter
 * @see Builder
 */
public final class FormatOptions {

    /**
     * Printer settings retained by the formatter.
     */
    @NotNull
    private final PrintOptions print;

    /**
     * Kinds whose trivia pieces are placed as comments.
     */
    @NotNull
    private final KindSet commentKinds;

    /**
     * Per-comment placement customization.
     */
    @NotNull
    private final CommentRule commentRule;

    /**
     * Maximum preserved blank lines between formatted items.
     */
    private final int maxBlankLines;

    /**
     * Policy for subtrees containing error kinds.
     */
    @NotNull
    private final SyntaxErrorPolicy errorPolicy;

    /**
     * Optional parser used for token and idempotence verification.
     */
    @Nullable
    private final Function<? super String, ? extends SyntaxTree> verifier;

    /**
     * Snapshots one builder's current settings.
     *
     * @param builder mutable source settings
     */
    private FormatOptions(@NotNull final Builder builder) {
        this.print = builder.print;
        this.commentKinds = builder.commentKinds;
        this.commentRule = builder.commentRule;
        this.maxBlankLines = builder.maxBlankLines;
        this.errorPolicy = builder.errorPolicy;
        this.verifier = builder.verifier;
    }

    /**
     * Starts a builder for one language's comment vocabulary.
     *
     * @param commentKinds immutable set of kinds treated as comments
     * @return a new builder with standard defaults
     * @throws NullPointerException if {@code commentKinds} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final KindSet commentKinds) {
        return new Builder(Objects.requireNonNull(commentKinds, "commentKinds"));
    }

    /**
     * Returns settings used by the document printer.
     *
     * @return the immutable configured print options
     */
    @NotNull
    @Contract(pure = true)
    public PrintOptions print() {
        return this.print;
    }

    /**
     * Returns trivia kinds placed and verified as comments.
     *
     * @return the immutable configured kind set
     */
    @NotNull
    @Contract(pure = true)
    public KindSet commentKinds() {
        return this.commentKinds;
    }

    /**
     * Returns the placement customization invoked in comment document order.
     *
     * @return the configured rule
     */
    @NotNull
    @Contract(pure = true)
    public CommentRule commentRule() {
        return this.commentRule;
    }

    /**
     * Returns the maximum number of blank lines preserved by formatter context helpers.
     *
     * @return an inclusive value in {@code [0, 100]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 100) int maxBlankLines() {
        return this.maxBlankLines;
    }

    /**
     * Returns how error-containing syntax subtrees are handled.
     *
     * @return the configured policy
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxErrorPolicy errorPolicy() {
        return this.errorPolicy;
    }

    /**
     * Returns the parser used to verify printed output.
     *
     * @return the configured parser, or {@code null} when verification is disabled
     */
    @Nullable
    @Contract(pure = true)
    public Function<? super String, ? extends SyntaxTree> verifier() {
        return this.verifier;
    }

    /**
     * Returns a bounded deterministic summary without function implementation names.
     *
     * @return width, blank-line cap, error policy and verification state
     */
    @NotNull
    @Override
    public String toString() {
        return "FormatOptions[width=" + this.print.lineWidth()
                + ", maxBlankLines=" + this.maxBlankLines
                + ", errorPolicy=" + this.errorPolicy
                + ", verify=" + (this.verifier != null) + "]";
    }

    /**
     * Mutably assembles immutable formatter options.
     *
     * <p>Each {@link #build()} call snapshots the current fields. The builder stays usable, and later setter calls do
     * not affect already built options. Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see FormatOptions
     */
    public static final class Builder {

        /**
         * Printer settings copied into the next snapshot.
         */
        @NotNull
        private PrintOptions print = PrintOptions.defaults();

        /**
         * Required language comment vocabulary.
         */
        @NotNull
        private final KindSet commentKinds;

        /**
         * Placement rule copied into the next snapshot.
         */
        @NotNull
        private CommentRule commentRule = CommentRule.defaults();

        /**
         * Preserved blank-line cap copied into the next snapshot.
         */
        private int maxBlankLines = 1;

        /**
         * Syntax-error policy copied into the next snapshot.
         */
        @NotNull
        private SyntaxErrorPolicy errorPolicy = SyntaxErrorPolicy.VERBATIM;

        /**
         * Optional verification parser copied into the next snapshot.
         */
        @Nullable
        private Function<? super String, ? extends SyntaxTree> verifier;

        /**
         * Starts with standard defaults around the required comment set.
         *
         * @param commentKinds immutable set of kinds treated as comments
         */
        private Builder(@NotNull final KindSet commentKinds) {
            this.commentKinds = commentKinds;
        }

        /**
         * Selects document-printer settings.
         *
         * @param options immutable print options
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder print(@NotNull final PrintOptions options) {
            this.print = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Selects comment placement customization.
         *
         * @param rule rule invoked for each placed comment
         * @return this builder
         * @throws NullPointerException if {@code rule} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder commentRule(@NotNull final CommentRule rule) {
            this.commentRule = Objects.requireNonNull(rule, "rule");
            return this;
        }

        /**
         * Selects the maximum preserved blank-line count.
         *
         * @param max inclusive value in {@code [0, 100]}
         * @return this builder
         * @throws IllegalArgumentException if {@code max} is outside {@code [0, 100]}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder maxBlankLines(@Range(from = 0, to = 100) final int max) {
            if (max < 0 || max > 100) {
                throw new IllegalArgumentException("maxBlankLines must be in [0, 100]: " + max);
            }
            this.maxBlankLines = max;
            return this;
        }

        /**
         * Selects how error-containing syntax subtrees are handled.
         *
         * @param policy desired syntax-error policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder errorPolicy(@NotNull final SyntaxErrorPolicy policy) {
            this.errorPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Enables token-sequence and idempotence verification with a reparsing callback.
         *
         * @param parser parser receiving complete printed text
         * @return this builder
         * @throws NullPointerException if {@code parser} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder verifyWith(@NotNull final Function<? super String, ? extends SyntaxTree> parser) {
            this.verifier = Objects.requireNonNull(parser, "parser");
            return this;
        }

        /**
         * Snapshots the current settings without consuming the builder.
         *
         * @return a new immutable option set
         */
        @NotNull
        @Contract("-> new")
        public FormatOptions build() {
            return new FormatOptions(this);
        }
    }
}
