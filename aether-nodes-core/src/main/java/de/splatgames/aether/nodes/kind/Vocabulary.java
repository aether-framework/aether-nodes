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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Captures the roles and fixed-text lookup data shared by lexers and parsers for one registry.
 *
 * <h2>Contents</h2>
 * Every vocabulary names one end-of-input token, one error token and one error node. Bracket pairs retain builder
 * insertion order. Reserved keywords support case-sensitive lookup over a caller's string region without allocating a
 * substring. Punctuation is ordered for maximal munch by descending UTF-16 text length and then ascending kind id.
 * Contextual kinds participate in neither automatic lookup.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=keywordLookup :
 * final SyntaxKind keyword = CalcKind.KINDS.vocabulary().keyword("let x = 1", 0, 3);
 * // calckind:LET
 * return Objects.requireNonNull(keyword);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Snapshots and extensions</h2>
 * A built vocabulary is a snapshot: kinds registered later do not enter its keyword or punctuation tables. A builder
 * that has never received {@link Builder#include(KindSet)} snapshots every currently registered fixed-text kind at each
 * build. Once inclusion is explicit, only the union of included sets is used. This permits a derived vocabulary to opt
 * into plugin kinds without allowing unrelated later registrations to leak into a cached base vocabulary.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pluginKinds :
 * final KindRegistry registry = KindRegistry.create();
 * final EnumKinds<CalcKind> base = registry.register("calc", CalcKind.class);
 * final SyntaxKind power = registry.register("calc.power", "STAR_STAR", KindSpec.fixed("**"));
 * final Vocabulary vocabulary = base.vocabulary()
 *         .toBuilder()
 *         .include(KindSet.of(power))
 *         .build();
 * final List<String> punctuation = new ArrayList<>();
 * for (final SyntaxKind kind : vocabulary.punctuation()) {
 *     punctuation.add(Objects.requireNonNull(kind.fixedText()));
 * }
 * // ["**", "+", "-", "*", "(", ")"]
 * return List.copyOf(punctuation);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread. Building performs work
 * proportional to the registry snapshot and retained fixed-text lengths. Keyword lookup performs one pass over the
 * requested UTF-16 region followed by expected constant-time open-addressing probes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see EnumKinds#vocabulary()
 * @see KindSpec#keyword(String)
 */
public final class Vocabulary {

    /**
     * Retains the registry whose ids and identities all vocabulary members use.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Retains the required end-of-input token.
     */
    @NotNull
    private final SyntaxKind eof;

    /**
     * Retains the required error token.
     */
    @NotNull
    private final SyntaxKind errorToken;

    /**
     * Retains the required error node.
     */
    @NotNull
    private final SyntaxKind errorNode;

    /**
     * Retains bracket pairs in builder insertion order.
     */
    @NotNull
    private final List<BracketPair> brackets;

    /**
     * Stores opener membership by dense kind id.
     */
    @NotNull
    private final long[] openWords;

    /**
     * Stores closer membership by dense kind id.
     */
    @NotNull
    private final long[] closeWords;

    /**
     * Stores keyword texts in open-addressing table slots.
     */
    @NotNull
    private final String[] keywordTexts;

    /**
     * Stores precomputed string hashes parallel to keyword texts.
     */
    @NotNull
    private final int[] keywordHashes;

    /**
     * Stores keyword kinds parallel to keyword texts.
     */
    @NotNull
    private final SyntaxKind[] keywordKinds;

    /**
     * Records the number of occupied keyword slots for bounded summaries.
     */
    private final int keywordCount;

    /**
     * Retains non-keyword fixed tokens in maximal-munch order.
     */
    @NotNull
    private final List<SyntaxKind> punctuation;

    /**
     * Retains the exact fixed-kind snapshot used to construct lookup data.
     */
    @NotNull
    private final KindSet fixedKinds;

    /**
     * Records whether inclusion had become explicit before this snapshot was built.
     */
    private final boolean explicitIncludes;

    /**
     * Stores validated and precomputed immutable vocabulary state.
     *
     * @param registry the bound registry
     * @param eof the end-of-input role
     * @param errorToken the error-token role
     * @param errorNode the error-node role
     * @param brackets immutable bracket pairs in insertion order
     * @param openWords canonical opener membership words
     * @param closeWords canonical closer membership words
     * @param keywordTexts keyword texts in hash-table slots
     * @param keywordHashes hashes parallel to {@code keywordTexts}
     * @param keywordKinds kinds parallel to {@code keywordTexts}
     * @param keywordCount the number of occupied keyword slots
     * @param punctuation immutable punctuation kinds in maximal-munch order
     * @param fixedKinds the fixed-kind snapshot used by the build
     * @param explicitIncludes whether inclusion had been made explicit
     */
    private Vocabulary(@NotNull final KindRegistry registry, @NotNull final SyntaxKind eof,
                       @NotNull final SyntaxKind errorToken, @NotNull final SyntaxKind errorNode,
                       @NotNull final List<BracketPair> brackets, @NotNull final long[] openWords,
                       @NotNull final long[] closeWords, @NotNull final String[] keywordTexts,
                       @NotNull final int[] keywordHashes, @NotNull final SyntaxKind[] keywordKinds,
                       final int keywordCount, @NotNull final List<SyntaxKind> punctuation,
                       @NotNull final KindSet fixedKinds, final boolean explicitIncludes) {
        this.registry = registry;
        this.eof = eof;
        this.errorToken = errorToken;
        this.errorNode = errorNode;
        this.brackets = brackets;
        this.openWords = openWords;
        this.closeWords = closeWords;
        this.keywordTexts = keywordTexts;
        this.keywordHashes = keywordHashes;
        this.keywordKinds = keywordKinds;
        this.keywordCount = keywordCount;
        this.punctuation = punctuation;
        this.fixedKinds = fixedKinds;
        this.explicitIncludes = explicitIncludes;
    }

    /**
     * Creates a reusable builder bound to a registry.
     *
     * <p>The builder initially has no required roles or brackets and has not made fixed-kind inclusion explicit.
     *
     * @param registry the registry all roles, brackets and included kinds must belong to
     * @return a new empty builder
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final KindRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        return new Builder(registry);
    }

    /**
     * Returns the registry that owns every role and lookup result.
     *
     * @return the bound registry
     */
    @NotNull
    @Contract(pure = true)
    public KindRegistry registry() {
        return this.registry;
    }

    /**
     * Returns the required end-of-input token.
     *
     * @return the role kind whose {@link SyntaxKind#isEof()} is {@code true}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind eof() {
        return this.eof;
    }

    /**
     * Returns the required error token.
     *
     * @return the role kind that is both a token and an error
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind errorToken() {
        return this.errorToken;
    }

    /**
     * Returns the required error node.
     *
     * @return the role kind that is both a node and an error
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind errorNode() {
        return this.errorNode;
    }

    /**
     * Returns bracket pairs in builder insertion order.
     *
     * @return the immutable bracket-pair snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<BracketPair> brackets() {
        return this.brackets;
    }

    /**
     * Finds the closing kind paired with an opening kind.
     *
     * @param open a kind from the bound registry
     * @return the paired closer, or {@code null} when {@code open} is not an opener
     * @throws NullPointerException if {@code open} is {@code null}
     * @throws IllegalArgumentException if {@code open} belongs to another registry
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxKind closerOf(@NotNull final SyntaxKind open) {
        Objects.requireNonNull(open, "open");
        requireRegistry(this.registry, open);
        if (!containsBit(this.openWords, open.id())) {
            return null;
        }
        for (final BracketPair pair : this.brackets) {
            if (pair.open() == open) {
                return pair.close();
            }
        }
        throw new AssertionError("opening bracket bit has no pair: " + open.qualifiedName());
    }

    /**
     * Reports opener membership by registry-local id without a registry check.
     *
     * @param kindId the registry-local id to test
     * @return {@code true} when the id is an opening bracket; {@code false} for negative or out-of-range ids
     */
    @Contract(pure = true)
    public boolean isOpenBracket(final int kindId) {
        return containsBit(this.openWords, kindId);
    }

    /**
     * Reports closer membership by registry-local id without a registry check.
     *
     * @param kindId the registry-local id to test
     * @return {@code true} when the id is a closing bracket; {@code false} for negative or out-of-range ids
     */
    @Contract(pure = true)
    public boolean isCloseBracket(final int kindId) {
        return containsBit(this.closeWords, kindId);
    }

    /**
     * Looks up a reserved keyword in a half-open region without allocating a substring.
     *
     * <p>Indices are UTF-16 code-unit offsets and matching is exact and case-sensitive. Empty regions, contextual text,
     * punctuation and unknown text return {@code null}. Bounds are validated even when the vocabulary has no keywords.
     *
     * @param text the string containing the candidate region
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @return the keyword kind whose complete fixed text matches, or {@code null}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxKind keyword(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int hash = 0;
        for (int index = start; index < end; index++) {
            hash = 31 * hash + text.charAt(index);
        }
        final int length = end - start;
        int slot = (hash ^ hash >>> 16) & (this.keywordTexts.length - 1);
        while (this.keywordTexts[slot] != null) {
            final String keywordText = this.keywordTexts[slot];
            if (keywordText.length() == length && this.keywordHashes[slot] == hash
                    && text.regionMatches(start, keywordText, 0, length)) {
                return this.keywordKinds[slot];
            }
            slot = slot + 1 & (this.keywordTexts.length - 1);
        }
        return null;
    }

    /**
     * Returns fixed token kinds in maximal-munch order.
     *
     * <p>Reserved and contextual keywords are excluded. Ordering is descending fixed-text length in UTF-16 code units,
     * then ascending kind id for equal lengths.
     *
     * @return the immutable punctuation snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxKind> punctuation() {
        return this.punctuation;
    }

    /**
     * Creates a builder initialized from the vocabulary's roles, brackets and inclusion mode.
     *
     * <p>If the original builder never made inclusion explicit, the returned builder also snapshots all fixed kinds at
     * each future build and may therefore observe later registrations. Otherwise it starts with the exact included set.
     *
     * @return a new independent builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        final Builder builder = new Builder(this.registry);
        builder.eof = this.eof;
        builder.errorToken = this.errorToken;
        builder.errorNode = this.errorNode;
        builder.brackets.addAll(this.brackets);
        if (this.explicitIncludes) {
            builder.explicitIncludes = true;
            builder.includedKinds = this.fixedKinds;
        }
        return builder;
    }

    /**
     * Returns a bounded summary of roles and lookup-table counts.
     *
     * @return a summary naming qualified role kinds and bracket, keyword and punctuation counts
     */
    @NotNull
    @Override
    public String toString() {
        return "Vocabulary[eof=" + this.eof.qualifiedName()
                + ", errorToken=" + this.errorToken.qualifiedName()
                + ", errorNode=" + this.errorNode.qualifiedName()
                + ", brackets=" + this.brackets.size()
                + ", keywords=" + this.keywordCount
                + ", punctuation=" + this.punctuation.size() + "]";
    }

    /**
     * Tests one dense id against canonical membership words.
     *
     * @param words the canonical bitset words
     * @param id the id to test
     * @return {@code true} when a non-negative represented id has its bit set
     */
    @Contract(pure = true)
    private static boolean containsBit(@NotNull final long[] words, final int id) {
        if (id < 0) {
            return false;
        }
        final int wordIndex = id >>> 6;
        return wordIndex < words.length && (words[wordIndex] & 1L << id) != 0;
    }

    /**
     * Rejects a kind from another registry with the shared stable message.
     *
     * @param registry the required registry identity
     * @param kind the kind to validate
     * @throws IllegalArgumentException if the registry identities differ
     */
    private static void requireRegistry(@NotNull final KindRegistry registry, @NotNull final SyntaxKind kind) {
        if (kind.registry() != registry) {
            throw new IllegalArgumentException(
                    "kind " + kind.qualifiedName() + " belongs to a different registry");
        }
    }

    /**
     * Builds immutable vocabulary snapshots for one registry.
     *
     * <p>A builder is reusable: each {@link #build()} call creates independent lookup arrays and does not mutate
     * builder state. Role setters replace the previous role. Brackets and explicit included sets accumulate. Instances
     * are mutable and must be confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Vocabulary#builder(KindRegistry)
     * @see Vocabulary#toBuilder()
     */
    public static final class Builder {

        /**
         * Retains the required registry identity for every supplied kind and set.
         */
        @NotNull
        private final KindRegistry registry;

        /**
         * Accumulates validated bracket pairs in insertion order.
         */
        @NotNull
        private final ArrayList<BracketPair> brackets = new ArrayList<>();

        /**
         * Stores the replaceable end-of-input role until build validation.
         */
        @Nullable
        private SyntaxKind eof;

        /**
         * Stores the replaceable error-token role until build validation.
         */
        @Nullable
        private SyntaxKind errorToken;

        /**
         * Stores the replaceable error-node role until build validation.
         */
        @Nullable
        private SyntaxKind errorNode;

        /**
         * Accumulates the union of explicitly included fixed-text kinds.
         */
        @NotNull
        private KindSet includedKinds;

        /**
         * Distinguishes no include call from an explicit empty set.
         */
        private boolean explicitIncludes;

        /**
         * Creates an empty builder for a non-null registry already validated by its factory.
         *
         * @param registry the registry required by every supplied value
         */
        Builder(@NotNull final KindRegistry registry) {
            this.registry = registry;
            this.includedKinds = KindSet.empty(registry);
        }

        /**
         * Sets or replaces the required end-of-input role.
         *
         * @param kind an end-of-input kind from the builder's registry
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code kind} belongs to another registry or is not an end-of-input kind
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder eof(@NotNull final SyntaxKind kind) {
            Objects.requireNonNull(kind, "kind");
            requireRegistry(this.registry, kind);
            if (!kind.isEof()) {
                throw new IllegalArgumentException(
                        "kind " + kind.qualifiedName() + " is not an eof kind");
            }
            this.eof = kind;
            return this;
        }

        /**
         * Sets or replaces the required error-token role.
         *
         * @param kind a kind that is both a token and an error from the builder's registry
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code kind} belongs to another registry or lacks the required flags
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder errorToken(@NotNull final SyntaxKind kind) {
            Objects.requireNonNull(kind, "kind");
            requireRegistry(this.registry, kind);
            if (!kind.isError() || !kind.isToken()) {
                throw new IllegalArgumentException(
                        "kind " + kind.qualifiedName() + " is not an error token kind");
            }
            this.errorToken = kind;
            return this;
        }

        /**
         * Sets or replaces the required error-node role.
         *
         * @param kind a kind that is both a node and an error from the builder's registry
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code kind} belongs to another registry or lacks the required flags
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder errorNode(@NotNull final SyntaxKind kind) {
            Objects.requireNonNull(kind, "kind");
            requireRegistry(this.registry, kind);
            if (!kind.isError() || !kind.isNode()) {
                throw new IllegalArgumentException(
                        "kind " + kind.qualifiedName() + " is not an error node kind");
            }
            this.errorNode = kind;
            return this;
        }

        /**
         * Adds a distinct opening and closing token pair.
         *
         * <p>Each kind may occur in at most one pair in either role. Pairs retain call order.
         *
         * @param open the opening token kind
         * @param close the closing token kind
         * @return this builder
         * @throws NullPointerException if {@code open} or {@code close} is {@code null}
         * @throws IllegalArgumentException if the pair is invalid, belongs to another registry, or reuses a paired kind
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder bracket(@NotNull final SyntaxKind open, @NotNull final SyntaxKind close) {
            final BracketPair pair = new BracketPair(open, close);
            requireRegistry(this.registry, open);
            for (final BracketPair existing : this.brackets) {
                if (existing.open() == open || existing.open() == close) {
                    throw new IllegalArgumentException(
                            "kind " + existing.open().qualifiedName() + " already belongs to a bracket pair");
                }
                if (existing.close() == open || existing.close() == close) {
                    throw new IllegalArgumentException(
                            "kind " + existing.close().qualifiedName() + " already belongs to a bracket pair");
                }
            }
            this.brackets.add(pair);
            return this;
        }

        /**
         * Adds fixed-text kinds to the explicit lookup set.
         *
         * <p>The first successful call, including an empty set, changes builds from automatic registry snapshots to the
         * exact union of included sets. Contextual kinds may be included but do not enter automatic lookup tables.
         *
         * @param kinds the registry-bound set whose members all have fixed text
         * @return this builder
         * @throws NullPointerException if {@code kinds} is {@code null}
         * @throws IllegalArgumentException if the set belongs to another registry or a member lacks fixed text
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder include(@NotNull final KindSet kinds) {
            Objects.requireNonNull(kinds, "kinds");
            if (kinds.registry() != this.registry) {
                throw new IllegalArgumentException("kind sets belong to different registries");
            }
            for (final SyntaxKind kind : kinds.toList()) {
                if (kind.fixedText() == null) {
                    throw new IllegalArgumentException(
                            "kind " + kind.qualifiedName() + " has no fixed text");
                }
            }
            this.includedKinds = this.includedKinds.union(kinds);
            this.explicitIncludes = true;
            return this;
        }

        /**
         * Builds an immutable vocabulary snapshot from current builder state.
         *
         * <p>Required roles are checked in end-of-input, error-token, error-node order. Non-contextual fixed text must
         * be unique across keywords and punctuation; the first duplicate is reported in ascending id order. The builder
         * remains reusable and unchanged whether construction succeeds or throws.
         *
         * @return a new independent immutable vocabulary
         * @throws IllegalStateException if a required role is missing or two non-contextual kinds declare equal fixed
         *         text
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public Vocabulary build() {
            if (this.eof == null) {
                throw new IllegalStateException("vocabulary has no eof kind");
            }
            if (this.errorToken == null) {
                throw new IllegalStateException("vocabulary has no error token kind");
            }
            if (this.errorNode == null) {
                throw new IllegalStateException("vocabulary has no error node kind");
            }
            final SyntaxKind builtEof = this.eof;
            final SyntaxKind builtErrorToken = this.errorToken;
            final SyntaxKind builtErrorNode = this.errorNode;
            final KindSet builtFixedKinds = this.explicitIncludes ? this.includedKinds : allFixedKinds();
            final List<SyntaxKind> fixed = builtFixedKinds.toList();
            validateUniqueFixedText(fixed);

            int keywordCount = 0;
            final ArrayList<SyntaxKind> punctuation = new ArrayList<>();
            for (final SyntaxKind kind : fixed) {
                if (kind.isContextual()) {
                    continue;
                }
                if (kind.isKeyword()) {
                    keywordCount++;
                } else {
                    punctuation.add(kind);
                }
            }
            punctuation.sort((final SyntaxKind left, final SyntaxKind right) -> {
                final int lengthOrder = Integer.compare(
                        Objects.requireNonNull(right.fixedText()).length(),
                        Objects.requireNonNull(left.fixedText()).length());
                return lengthOrder != 0 ? lengthOrder : Integer.compare(left.id(), right.id());
            });

            final int capacity = keywordCapacity(keywordCount);
            final String[] keywordTexts = new String[capacity];
            final int[] keywordHashes = new int[capacity];
            final SyntaxKind[] keywordKinds = new SyntaxKind[capacity];
            for (final SyntaxKind kind : fixed) {
                if (kind.isKeyword()) {
                    insertKeyword(keywordTexts, keywordHashes, keywordKinds, kind);
                }
            }

            final int wordCount = (this.registry.size() + Long.SIZE - 1) >>> 6;
            final long[] openWords = new long[wordCount];
            final long[] closeWords = new long[wordCount];
            for (final BracketPair pair : this.brackets) {
                openWords[pair.open().id() >>> 6] |= 1L << pair.open().id();
                closeWords[pair.close().id() >>> 6] |= 1L << pair.close().id();
            }

            return new Vocabulary(
                    this.registry,
                    builtEof,
                    builtErrorToken,
                    builtErrorNode,
                    List.copyOf(this.brackets),
                    trim(openWords),
                    trim(closeWords),
                    keywordTexts,
                    keywordHashes,
                    keywordKinds,
                    keywordCount,
                    List.copyOf(punctuation),
                    builtFixedKinds,
                    this.explicitIncludes);
        }

        /**
         * Returns a bounded summary containing the current registry size.
         *
         * @return a summary in the form {@code Vocabulary.Builder[registry size=n]}
         */
        @NotNull
        @Override
        public String toString() {
            return "Vocabulary.Builder[registry size=" + this.registry.size() + "]";
        }

        /**
         * Snapshots every currently registered kind that has fixed text.
         *
         * @return a registry-bound immutable set in ascending id order
         */
        @NotNull
        private KindSet allFixedKinds() {
            final ArrayList<SyntaxKind> fixed = new ArrayList<>();
            for (final SyntaxKind kind : this.registry.kinds()) {
                if (kind.fixedText() != null) {
                    fixed.add(kind);
                }
            }
            return fixed.isEmpty() ? KindSet.empty(this.registry) : KindSet.copyOf(fixed);
        }

        /**
         * Rejects the first duplicate non-contextual fixed text in ascending id order.
         *
         * @param fixed kinds in ascending id order
         * @throws IllegalStateException if two non-contextual kinds have equal fixed text
         */
        private static void validateUniqueFixedText(@NotNull final List<SyntaxKind> fixed) {
            final Map<String, SyntaxKind> byText = new HashMap<>();
            for (final SyntaxKind kind : fixed) {
                if (kind.isContextual()) {
                    continue;
                }
                final String text = Objects.requireNonNull(kind.fixedText());
                final SyntaxKind previous = byText.putIfAbsent(text, kind);
                if (previous != null) {
                    throw new IllegalStateException(
                            "fixed text \"" + text + "\" is declared by both "
                                    + previous.qualifiedName() + " and " + kind.qualifiedName());
                }
            }
        }

        /**
         * Computes the smallest power-of-two keyword table at no more than half load.
         *
         * @param count the number of keywords to insert
         * @return a power of two at least two and at least twice {@code count}
         */
        @Contract(pure = true)
        private static int keywordCapacity(final int count) {
            final int required = Math.max(2, count * 2);
            int capacity = 2;
            while (capacity < required) {
                capacity <<= 1;
            }
            return capacity;
        }

        /**
         * Inserts one keyword into its deterministic linear-probing slot.
         *
         * @param texts mutable table texts
         * @param hashes mutable table hashes parallel to {@code texts}
         * @param kinds mutable table kinds parallel to {@code texts}
         * @param kind the keyword kind to insert
         */
        private static void insertKeyword(@NotNull final String[] texts, @NotNull final int[] hashes,
                                          @NotNull final SyntaxKind[] kinds, @NotNull final SyntaxKind kind) {
            final String text = Objects.requireNonNull(kind.fixedText());
            final int hash = text.hashCode();
            int slot = (hash ^ hash >>> 16) & (texts.length - 1);
            while (texts[slot] != null) {
                slot = slot + 1 & (texts.length - 1);
            }
            texts[slot] = text;
            hashes[slot] = hash;
            kinds[slot] = kind;
        }

        /**
         * Removes trailing zero words from exclusively owned bracket storage.
         *
         * @param words the bitset storage to canonicalize
         * @return {@code words} when already canonical, otherwise an exact-length copy
         */
        @NotNull
        private static long[] trim(@NotNull final long[] words) {
            int length = words.length;
            while (length > 0 && words[length - 1] == 0L) {
                length--;
            }
            return length == words.length ? words : Arrays.copyOf(words, length);
        }
    }
}
