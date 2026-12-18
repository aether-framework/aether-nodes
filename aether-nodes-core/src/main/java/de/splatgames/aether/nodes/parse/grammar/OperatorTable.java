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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Defines immutable prefix, infix, postfix, delimited and ternary operators for {@link Pratt}.
 *
 * <h2>Usage</h2>
 * A builder validates one registry and one role per operator token. The enum builder maps declaration constants through
 * an {@link EnumKinds} binding and otherwise has the same contract. {@link #without(SyntaxKind, SyntaxKind...)} derives
 * a context-restricted table without changing the receiver.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=operatorTable :
 * final OperatorTable arithmetic = OperatorTable.builder(PrattKind.KINDS)
 *         .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
 *         .infixLeft(2, PrattKind.BINARY, PrattKind.STAR)
 *         .prefix(3, PrattKind.PREFIX, PrattKind.MINUS)
 *         .build();
 * final OperatorTable multiplicative = arithmetic.without(kind(PrattKind.PLUS));
 * return arithmetic.prefixOperators().contains(kind(PrattKind.MINUS))
 *         && parseEnd(multiplicative, "1+2") == 1;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Precedence</h2>
 * Levels range from 1 through 1000 and higher levels bind tighter. Left and non-associative infix operators at level
 * {@code L} use left and right binding powers {@code 2L} and {@code 2L + 1}; right-associative operators reverse that
 * shape. Prefix operators use right power {@code 2L + 1}, postfix operators use left power {@code 2L}, and ternary
 * operators use {@code 2L + 1} and {@code 2L}. An operator applies when its left power is greater than or equal to the
 * pending right power. This means operators at an equal boundary bind into the right operand.
 *
 * <p>Left- and non-associative operators at one level reduce left to right. Right-associative operators reduce right to
 * left. A level cannot mix the left and right infix shapes. Prefix, postfix, delimited and ternary operators may share
 * a level with either shape. A non-associative chain still produces a left-associated tree and reports {@code AN0204}.
 * Parentheses parsed by the atom start a new expression and therefore separate chains.
 *
 * <p>A postfix at the same level as a prefix does not enter the prefix operand: {@code -a!} becomes {@code (-a)!}.
 * A right-associative infix at the same level as a prefix does enter its operand. Assign different levels when a
 * language needs the opposite relation.
 *
 * <h2>Glued operators</h2>
 * A glued registration recognizes two through eight adjacent significant tokens only when every pair is source-joint.
 * Candidates sharing a first component are tested longest first, with registration order breaking equal-length ties.
 * A matching glued operator takes priority over a plain operator on the same first component.
 *
 * <h2>Thread safety</h2>
 * Built tables and returned kind sets are immutable and thread-safe. Builders are mutable, single-use objects confined
 * to one thread. Table construction records rules but never invokes user code.
 *
 * <h2>Performance</h2>
 * Building takes time proportional to registrations plus the largest registered kind id. Parsing performs one indexed
 * ordinary lookup per token position plus one bounded probe per glued candidate at that position. Derivation through
 * {@code without} scans the registrations once. String conversion is bounded and never enumerates registrations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pratt
 * @see PrattValues
 */
public final class OperatorTable {

    /**
     * Lowest accepted user-facing precedence level.
     */
    private static final int MIN_LEVEL = 1;

    /**
     * Highest accepted user-facing precedence level.
     */
    private static final int MAX_LEVEL = 1000;

    /**
     * No infix associativity shape has been assigned at a level.
     */
    private static final int SHAPE_NONE = 0;

    /**
     * Left or non-associative infix shape assigned at a level.
     */
    private static final int SHAPE_LEFT = 1;

    /**
     * Right-associative infix shape assigned at a level.
     */
    private static final int SHAPE_RIGHT = 2;

    /**
     * Registry against which all lookup ids are interpreted.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Registrations in builder call order.
     */
    @NotNull
    private final Operator[] entries;

    /**
     * Plain left-denotation entries indexed by operator-token id.
     */
    @NotNull
    private final Operator[] led;

    /**
     * Prefix entries indexed by operator-token id.
     */
    @NotNull
    private final Operator[] nud;

    /**
     * Glued candidates indexed by first-component id.
     */
    @NotNull
    private final Operator[][] glued;

    /**
     * Cached immutable FIRST-set contribution of prefix operators.
     */
    @NotNull
    private final KindSet prefixOperators;

    /**
     * Cached immutable set of every operator token and component.
     */
    @NotNull
    private final KindSet operatorTokens;

    /**
     * Optional diagnostic label used while the Pratt driver awaits an operand.
     */
    @Nullable
    private final String operandLabel;

    /**
     * Takes ownership of immutable lookup arrays assembled by a builder or derivation.
     *
     * @param registry the registry governing every id
     * @param entries registrations in stable call order
     * @param led plain left-denotation lookup
     * @param nud prefix lookup
     * @param glued glued-candidate lookup
     * @param prefixOperators cached immutable prefix set
     * @param operatorTokens cached immutable operator-token set
     * @param operandLabel the optional operand expectation label
     */
    private OperatorTable(@NotNull final KindRegistry registry, @NotNull final Operator[] entries,
                          @NotNull final Operator[] led, @NotNull final Operator[] nud,
                          @NotNull final Operator[][] glued, @NotNull final KindSet prefixOperators,
                          @NotNull final KindSet operatorTokens, @Nullable final String operandLabel) {
        this.registry = registry;
        this.entries = entries;
        this.led = led;
        this.nud = nud;
        this.glued = glued;
        this.prefixOperators = prefixOperators;
        this.operatorTokens = operatorTokens;
        this.operandLabel = operandLabel;
    }

    /**
     * Creates an unbound syntax-kind builder.
     *
     * <p>The first kind of the first successful registration establishes the registry.
     *
     * @return a new empty single-use builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder(null);
    }

    /**
     * Creates an enum-facing builder bound to one declaration mapping.
     *
     * @param <E> the declaration enum type
     * @param kinds the mapping used for every enum argument
     * @return a new empty single-use enum builder
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <E extends Enum<E> & KindDeclaration> EnumBuilder<E> builder(@NotNull final EnumKinds<E> kinds) {
        return new EnumBuilder<>(Objects.requireNonNull(kinds, "kinds"));
    }

    /**
     * Derives a table without registrations named by the supplied kinds.
     *
     * <p>Ordinary prefix, infix and postfix registrations are named by their operator token. A glued registration is
     * named by its synthetic glued kind, a delimited postfix by its opening token and a ternary operator by its
     * question
     * token. Unknown kinds are ignored. Removing every registration is permitted; the result retains the registry and
     * returns a registry-bound empty prefix set. The receiver is unchanged.
     *
     * @param first the first operator name to remove
     * @param rest additional operator names to remove
     * @return a distinct immutable derived table
     * @throws NullPointerException if {@code first}, {@code rest} or an element is {@code null}
     * @throws IllegalArgumentException if a supplied kind belongs to another registry
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public OperatorTable without(@NotNull final SyntaxKind first, @NotNull final SyntaxKind... rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(rest, "rest");
        requireRegistry(this.registry, first);
        for (int index = 0; index < rest.length; index++) {
            final SyntaxKind kind = Objects.requireNonNull(rest[index], "rest[" + index + "]");
            requireRegistry(this.registry, kind);
        }
        final KindSet removed = KindSet.of(first, rest);
        final List<Operator> kept = new ArrayList<>(this.entries.length);
        for (final Operator entry : this.entries) {
            if (!removed.containsId(entry.operator.id())) {
                kept.add(entry);
            }
        }
        return assemble(this.registry, kept.toArray(Operator[]::new), this.operandLabel);
    }

    /**
     * Returns the immutable set of tokens registered as prefix operators.
     *
     * <p>The same cached instance is returned on every call. An empty set remains bound to the table's registry.
     *
     * @return the cached registry-bound prefix set
     */
    @NotNull
    @Contract(pure = true)
    public KindSet prefixOperators() {
        return this.prefixOperators;
    }

    /**
     * Returns every token kind the table registers as an operator or operator component.
     *
     * <p>The set contains ordinary prefix, infix and postfix tokens; delimited openers and closers; ternary question
     * and separator tokens; and both the synthetic kind and every raw component of each glued operator. It therefore
     * forms
     * a safe recovery-set superset of the tokens that can continue an expression after an operand, including prefix
     * operators that are relevant only while another operand is awaited.
     *
     * <p>The same cached instance is returned on every call. An empty set remains bound to the table's registry. A
     * table derived with {@link #without(SyntaxKind, SyntaxKind...)} omits a removed registration while retaining
     * component
     * kinds that another registration still uses.
     *
     * @return the cached registry-bound set of operator tokens and components
     */
    @NotNull
    @Contract(pure = true)
    public KindSet operatorTokens() {
        return this.operatorTokens;
    }

    /**
     * Returns the label the Pratt driver records where it awaits an operand.
     *
     * <p>When no label is declared, the driver records {@code expression} and retains every expectation recorded by the
     * atom callback.
     *
     * @return the non-blank operand label, or {@code null} when the table declares none
     */
    @Nullable
    @Contract(pure = true)
    public String operandLabel() {
        return this.operandLabel;
    }

    /**
     * Returns a bounded registration, level-range and registry summary.
     *
     * @return a single-line summary that never enumerates operators
     */
    @NotNull
    @Override
    public String toString() {
        if (this.entries.length == 0) {
            return "OperatorTable[operators=0, levels=empty, registry=" + this.registry + "]";
        }
        int minimum = MAX_LEVEL;
        int maximum = MIN_LEVEL;
        for (final Operator entry : this.entries) {
            minimum = Math.min(minimum, entry.level);
            maximum = Math.max(maximum, entry.level);
        }
        return "OperatorTable[operators=" + this.entries.length + ", levels=" + minimum + ".." + maximum
                + ", registry=" + this.registry + "]";
    }

    /**
     * Looks up a plain left-denotation operator by registry-local kind id.
     *
     * @param kindId the current token id
     * @return the registered operator, or {@code null} when absent or beyond the built table
     */
    @Nullable
    @Contract(pure = true)
    Operator led(final int kindId) {
        return kindId >= 0 && kindId < this.led.length ? this.led[kindId] : null;
    }

    /**
     * Looks up a prefix operator by registry-local kind id.
     *
     * @param kindId the current token id
     * @return the registered operator, or {@code null} when absent or beyond the built table
     */
    @Nullable
    @Contract(pure = true)
    Operator nud(final int kindId) {
        return kindId >= 0 && kindId < this.nud.length ? this.nud[kindId] : null;
    }

    /**
     * Returns glued candidates beginning with a registry-local kind id.
     *
     * @param kindId the current raw component id
     * @return the internal immutable candidate array, or {@code null} when none exists
     */
    @Nullable
    @Contract(pure = true)
    Operator[] glued(final int kindId) {
        return kindId >= 0 && kindId < this.glued.length ? this.glued[kindId] : null;
    }

    /**
     * Returns the registry shared by table entries and parser inputs.
     *
     * @return the registry established by the original builder
     */
    @NotNull
    @Contract(pure = true)
    KindRegistry registry() {
        return this.registry;
    }

    /**
     * Assembles immutable indexed lookups from parsing-ready entries.
     *
     * @param registry the registry governing the ids
     * @param entries entries in stable registration order
     * @param operandLabel the optional operand expectation label
     * @return a new immutable table
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static OperatorTable assemble(@NotNull final KindRegistry registry,
                                          @NotNull final Operator[] entries,
                                          @Nullable final String operandLabel) {
        int maximumId = -1;
        for (final Operator entry : entries) {
            final SyntaxKind indexed = entry.gluedCount == 0 ? entry.operator : entry.gluedFirst;
            maximumId = Math.max(maximumId, Objects.requireNonNull(indexed, "indexed").id());
        }
        final int lookupSize = maximumId + 1;
        final Operator[] led = new Operator[lookupSize];
        final Operator[] nud = new Operator[lookupSize];
        final List<Operator>[] buckets = (List<Operator>[]) new List<?>[lookupSize];
        final List<SyntaxKind> prefixes = new ArrayList<>();
        final List<SyntaxKind> operatorKinds = new ArrayList<>();
        for (final Operator entry : entries) {
            operatorKinds.add(entry.operator);
            if (entry.close != null) {
                operatorKinds.add(entry.close);
            }
            if (entry.colon != null) {
                operatorKinds.add(entry.colon);
            }
            if (entry.gluedFirst != null) {
                operatorKinds.add(entry.gluedFirst);
            }
            if (entry.gluedRest != null) {
                for (final SyntaxKind component : entry.gluedRest) {
                    operatorKinds.add(component);
                }
            }
            if (entry.role == Operator.Role.PREFIX) {
                nud[entry.operator.id()] = entry;
                prefixes.add(entry.operator);
            } else if (entry.gluedCount == 0) {
                led[entry.operator.id()] = entry;
            } else {
                final int firstId = Objects.requireNonNull(entry.gluedFirst, "gluedFirst").id();
                List<Operator> bucket = buckets[firstId];
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    buckets[firstId] = bucket;
                }
                bucket.add(entry);
            }
        }
        final Operator[][] glued = new Operator[lookupSize][];
        for (int index = 0; index < buckets.length; index++) {
            final List<Operator> bucket = buckets[index];
            if (bucket != null) {
                bucket.sort(Comparator.comparingInt((final Operator operator) -> operator.gluedCount).reversed());
                glued[index] = bucket.toArray(Operator[]::new);
            }
        }
        final KindSet prefixSet = prefixes.isEmpty()
                ? KindSet.empty(registry)
                : KindSet.copyOf(prefixes);
        final KindSet operatorSet = operatorKinds.isEmpty()
                ? KindSet.empty(registry)
                : KindSet.copyOf(operatorKinds);
        return new OperatorTable(registry, entries.clone(), led, nud, glued, prefixSet, operatorSet, operandLabel);
    }

    /**
     * Rejects one kind from a different registry with the standard kind diagnostic wording.
     *
     * @param registry the required registry
     * @param kind the kind to validate
     * @throws IllegalArgumentException if the kind is foreign
     */
    @SuppressWarnings("ReferenceEquality")
    private static void requireRegistry(@NotNull final KindRegistry registry, @NotNull final SyntaxKind kind) {
        if (kind.registry() != registry) {
            throw new IllegalArgumentException(
                    "kind " + kind.qualifiedName() + " belongs to a different registry");
        }
    }

    /**
     * Defines the grouping direction of an infix or glued infix operator.
     *
     * <p>The constant set is closed forever so exhaustive switches in language implementations remain compatible.
     * {@link #NONE} uses left-associative binding powers and additionally reports {@code AN0204} for an unparenthesized
     * chain reduced to the same level and node kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Associativity {

        /**
         * Reduces equal-level chains from left to right.
         */
        LEFT,

        /**
         * Reduces equal-level chains from right to left.
         */
        RIGHT,

        /**
         * Reduces left to right while diagnosing a repeated unparenthesized operator group.
         */
        NONE
    }

    /**
     * Collects syntax-kind operator registrations and builds one immutable table.
     *
     * <p>A builder is single use. Rejected registration calls make no state change and leave it usable. A successful
     * {@link #build()} permanently closes it; later mutations and builds throw {@link IllegalStateException}. On a
     * closed builder, that lifecycle failure takes precedence over all mutator argument and conflict validation. Every
     * registration belongs to one registry, uses node kinds for completed nodes, and uses non-trivia, non-EOF token
     * kinds for operator syntax.
     *
     * <h2>Thread safety</h2>
     * Instances are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Registry established by binding or the first successful registration.
         */
        @Nullable
        private KindRegistry registry;

        /**
         * Accepted registrations in call order.
         */
        @NotNull
        private final List<Registration> registrations = new ArrayList<>();

        /**
         * Infix associativity shape by level.
         */
        @NotNull
        private final int[] levelShapes = new int[MAX_LEVEL + 1];

        /**
         * Occupancy of plain left-denotation operator-token ids.
         */
        @NotNull
        private boolean[] plainOperators = new boolean[0];

        /**
         * Occupancy of prefix operator-token ids.
         */
        @NotNull
        private boolean[] prefixOperators = new boolean[0];

        /**
         * Complete glued component sequences accepted by this builder.
         */
        @NotNull
        private final Set<GluedSequence> gluedSequences = new HashSet<>();

        /**
         * Optional label used by the Pratt driver while awaiting operands.
         */
        @Nullable
        private String operandLabel;

        /**
         * Whether a successful build has closed the builder.
         */
        private boolean built;

        /**
         * Creates an unbound or enum-bound empty builder.
         *
         * @param registry the preselected registry, or {@code null} for first-registration binding
         */
        private Builder(@Nullable final KindRegistry registry) {
            this.registry = registry;
        }

        /**
         * Registers one or more left-associative infix token kinds.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for each reduction
         * @param op the first operator token
         * @param more additional operator tokens with the same role
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if a token role conflicts, the level has right associativity or the builder was
         *         already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder infixLeft(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                 @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                                 @NotNull final SyntaxKind... more) {
            return this.registerPlainInfix(level, Associativity.LEFT, node, op, more);
        }

        /**
         * Registers one or more right-associative infix token kinds.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for each reduction
         * @param op the first operator token
         * @param more additional operator tokens with the same role
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if a token role conflicts, the level has left associativity or the builder was
         *         already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder infixRight(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                  @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                                  @NotNull final SyntaxKind... more) {
            return this.registerPlainInfix(level, Associativity.RIGHT, node, op, more);
        }

        /**
         * Registers one or more non-associative infix token kinds.
         *
         * <p>They use the left-associative binding-power shape. Repeating the same level and node kind in one
         * unparenthesized chain reports {@code AN0204} while preserving a left-associated partial tree.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for each reduction
         * @param op the first operator token
         * @param more additional operator tokens with the same role
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if a token role conflicts, the level has right associativity or the builder was
         *         already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder infixNonAssociative(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                           @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                                           @NotNull final SyntaxKind... more) {
            return this.registerPlainInfix(level, Associativity.NONE, node, op, more);
        }

        /**
         * Registers an infix operator recognized from a joint sequence of two through eight raw token kinds.
         *
         * @param level the precedence from 1 through 1000
         * @param associativity the grouping shape
         * @param node the node kind completed for a reduction
         * @param glued the synthetic token kind recorded for a match and used to name the operator
         * @param first the first raw component
         * @param second the second raw component
         * @param more up to six additional raw components
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry, category or total arity is invalid
         * @throws IllegalStateException if the component sequence is duplicated, the level has an incompatible
         *         associativity shape or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _, _, _, _ -> this", mutates = "this")
        public Builder infixGlued(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                  @NotNull final Associativity associativity, @NotNull final SyntaxKind node,
                                  @NotNull final SyntaxKind glued, @NotNull final SyntaxKind first,
                                  @NotNull final SyntaxKind second, @NotNull final SyntaxKind... more) {
            this.requireOpen();
            Objects.requireNonNull(associativity, "associativity");
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(glued, "glued");
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
            requireElements(more, "more");
            requireLevel(level);
            final int count = more.length + 2;
            if (count > 8) {
                throw new IllegalArgumentException("glued operator arity must be in [2, 8]: " + count);
            }
            final SyntaxKind[] components = new SyntaxKind[count];
            components[0] = first;
            components[1] = second;
            System.arraycopy(more, 0, components, 2, more.length);
            final KindRegistry candidate = this.candidateRegistry(node);
            requireRegistry(candidate, node);
            requireRegistry(candidate, glued);
            for (final SyntaxKind component : components) {
                requireRegistry(candidate, component);
            }
            requireNode(node);
            requireOperatorToken(glued);
            for (final SyntaxKind component : components) {
                requireOperatorToken(component);
            }
            final GluedSequence sequence = new GluedSequence(components);
            this.requireNoGluedConflict(sequence, glued);
            this.requireAssociativity(level, associativity);
            this.registry = candidate;
            this.levelShapes[level] = shape(associativity);
            this.registrations.add(new Registration(Operator.Role.INFIX, associativity, node, glued, level,
                    null, null, null, components));
            this.gluedSequences.add(sequence);
            return this;
        }

        /**
         * Registers one or more prefix operator token kinds.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for each reduction
         * @param op the first prefix token
         * @param more additional prefix tokens with the same role
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if a prefix role is duplicated or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder prefix(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                              @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                              @NotNull final SyntaxKind... more) {
            return this.registerMany(Operator.Role.PREFIX, level, node, op, more);
        }

        /**
         * Registers one or more postfix operator token kinds.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for each reduction
         * @param op the first postfix token
         * @param more additional postfix tokens with the same role
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if a left-denotation role is duplicated or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder postfix(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                               @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                               @NotNull final SyntaxKind... more) {
            return this.registerMany(Operator.Role.POSTFIX, level, node, op, more);
        }

        /**
         * Registers a postfix whose opening token contains an independently parsed delimited part.
         *
         * <p>The inner rule may consume no token. It is retained without invocation during construction and runs after
         * the opening token is consumed and before the closing token is expected.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for the reduction
         * @param open the opening operator token and registration name
         * @param close the required closing token
         * @param inner the grammar invoked between the delimiters
         * @return this builder
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if the opening token already has a left-denotation role or the builder was
         *         built
         */
        @NotNull
        @Contract(value = "_, _, _, _, _ -> this", mutates = "this")
        public Builder postfixDelimited(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                        @NotNull final SyntaxKind node, @NotNull final SyntaxKind open,
                                        @NotNull final SyntaxKind close, @NotNull final Rule inner) {
            this.requireOpen();
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(open, "open");
            Objects.requireNonNull(close, "close");
            Objects.requireNonNull(inner, "inner");
            requireLevel(level);
            final KindRegistry candidate = this.candidateRegistry(node);
            requireRegistry(candidate, node);
            requireRegistry(candidate, open);
            requireRegistry(candidate, close);
            requireNode(node);
            requireOperatorToken(open);
            requireOperatorToken(close);
            this.requireNoPlainConflict(open);
            this.registry = candidate;
            this.registrations.add(new Registration(Operator.Role.DELIMITED, null, node, open, level,
                    close, inner, null, null));
            this.markPlainOperator(open);
            return this;
        }

        /**
         * Registers a right-associative conditional operator with a required middle separator.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node kind completed for the reduction
         * @param question the leading operator token and registration name
         * @param colon the required separator before the right operand
         * @return this builder
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if the level, registry or kind category is invalid
         * @throws IllegalStateException if the question token already has a left-denotation role or the builder was
         *         built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder ternary(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                               @NotNull final SyntaxKind node, @NotNull final SyntaxKind question,
                               @NotNull final SyntaxKind colon) {
            this.requireOpen();
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(question, "question");
            Objects.requireNonNull(colon, "colon");
            requireLevel(level);
            final KindRegistry candidate = this.candidateRegistry(node);
            requireRegistry(candidate, node);
            requireRegistry(candidate, question);
            requireRegistry(candidate, colon);
            requireNode(node);
            requireOperatorToken(question);
            requireOperatorToken(colon);
            this.requireNoPlainConflict(question);
            this.registry = candidate;
            this.registrations.add(new Registration(Operator.Role.TERNARY, null, node, question, level,
                    null, null, colon, null));
            this.markPlainOperator(question);
            return this;
        }

        /**
         * Names operands in expected-token diagnostics produced by the Pratt driver.
         *
         * <p>Where the driver awaits an operand it opens
         * {@link de.splatgames.aether.nodes.parse.Parser#expecting(String)} around the atom call, so the atom's probes,
         * such as {@code at(NUMBER)}, do not appear in the message. For example, {@code 1 + * 2} reports
         * {@code expected expression, found `*`} for the label {@code expression} instead of listing every kind
         * tested by
         * the atom. Probes after the atom consumes a token are unaffected. Without a label, the driver records
         * {@code expression} and keeps the atom's probes. A later call replaces the label.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=operandLabel :
         * final OperatorTable labelled = OperatorTable.builder(PrattKind.KINDS)
         *         .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
         *         .operandLabel("expression")
         *         .build();
         * return evaluateMessage(labelled, "1 + * 2");
         * }
         * <!-- @formatter:on -->
         *
         * @param label the non-blank operand display label
         * @return this builder
         * @throws NullPointerException if {@code label} is {@code null}
         * @throws IllegalArgumentException if {@code label} is blank
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder operandLabel(@NotNull final String label) {
            this.requireOpen();
            Objects.requireNonNull(label, "label");
            if (label.isBlank()) {
                throw new IllegalArgumentException("operand label must not be blank");
            }
            this.operandLabel = label;
            return this;
        }

        /**
         * Validates and closes the builder, then creates one immutable table.
         *
         * @return a new immutable table containing registrations in call order
         * @throws IllegalStateException if no operator was registered or the builder was already built
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", mutates = "this")
        public OperatorTable build() {
            this.requireOpen();
            if (this.registrations.isEmpty()) {
                throw new IllegalStateException("an operator table needs at least one operator");
            }
            final Operator[] operators = new Operator[this.registrations.size()];
            for (int index = 0; index < this.registrations.size(); index++) {
                operators[index] = this.registrations.get(index).toOperator();
            }
            this.built = true;
            return assemble(Objects.requireNonNull(this.registry, "registry"), operators, this.operandLabel);
        }

        /**
         * Registers ordinary infix tokens with one associativity shape.
         *
         * @param level the validated user level
         * @param associativity the infix shape
         * @param node the completed node kind
         * @param op the first token
         * @param more additional tokens
         * @return this builder
         * @throws NullPointerException if {@code associativity} is {@code null}
         */
        @NotNull
        private Builder registerPlainInfix(final int level, @NotNull final Associativity associativity,
                                           @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                                           @NotNull final SyntaxKind[] more) {
            this.requireOpen();
            Objects.requireNonNull(associativity, "associativity");
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(op, "op");
            requireElements(more, "more");
            requireLevel(level);
            final SyntaxKind[] tokens = prepend(op, more);
            final KindRegistry candidate = this.candidateRegistry(node);
            requireRegistry(candidate, node);
            for (final SyntaxKind token : tokens) {
                requireRegistry(candidate, token);
            }
            requireNode(node);
            for (final SyntaxKind token : tokens) {
                requireOperatorToken(token);
            }
            this.requireNoPlainConflicts(tokens);
            this.requireAssociativity(level, associativity);
            this.registry = candidate;
            this.levelShapes[level] = shape(associativity);
            for (final SyntaxKind token : tokens) {
                this.registrations.add(new Registration(Operator.Role.INFIX, associativity, node, token, level,
                        null, null, null, null));
                this.markPlainOperator(token);
            }
            return this;
        }

        /**
         * Registers a batch of prefix or ordinary postfix tokens atomically.
         *
         * @param role the prefix or postfix role
         * @param level the validated user level
         * @param node the completed node kind
         * @param op the first token
         * @param more additional tokens
         * @return this builder
         * @throws NullPointerException if {@code role} is {@code null}
         */
        @NotNull
        private Builder registerMany(@NotNull final Operator.Role role, final int level,
                                     @NotNull final SyntaxKind node, @NotNull final SyntaxKind op,
                                     @NotNull final SyntaxKind[] more) {
            this.requireOpen();
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(op, "op");
            requireElements(more, "more");
            requireLevel(level);
            final SyntaxKind[] tokens = prepend(op, more);
            final KindRegistry candidate = this.candidateRegistry(node);
            requireRegistry(candidate, node);
            for (final SyntaxKind token : tokens) {
                requireRegistry(candidate, token);
            }
            requireNode(node);
            for (final SyntaxKind token : tokens) {
                requireOperatorToken(token);
            }
            if (role == Operator.Role.PREFIX) {
                this.requireNoPrefixConflicts(tokens);
            } else {
                this.requireNoPlainConflicts(tokens);
            }
            this.registry = candidate;
            for (final SyntaxKind token : tokens) {
                this.registrations.add(new Registration(role, null, node, token, level,
                        null, null, null, null));
                if (role == Operator.Role.PREFIX) {
                    this.markPrefixOperator(token);
                } else {
                    this.markPlainOperator(token);
                }
            }
            return this;
        }

        /**
         * Returns the already established registry or the first method kind's registry without mutating state.
         *
         * @param first the first declaration kind
         * @return the registry against which the whole call is validated
         */
        @NotNull
        private KindRegistry candidateRegistry(@NotNull final SyntaxKind first) {
            return this.registry == null ? first.registry() : this.registry;
        }

        /**
         * Rejects an already closed builder.
         *
         * @throws IllegalStateException if a prior build succeeded
         */
        private void requireOpen() {
            if (this.built) {
                throw new IllegalStateException("operator table builder was already built");
            }
        }

        /**
         * Rejects a plain left-denotation token already held by the table.
         *
         * @param token the candidate token
         * @throws IllegalStateException if the role is occupied
         */
        private void requireNoPlainConflict(@NotNull final SyntaxKind token) {
            if (this.isPlainOperator(token.id())) {
                throw new IllegalStateException(
                        "token " + token.qualifiedName()
                                + " is already registered as an infix, postfix or ternary operator");
            }
        }

        /**
         * Rejects existing and within-call duplicate plain left-denotation tokens.
         *
         * @param tokens the complete atomic registration batch
         * @throws IllegalStateException if a role is occupied or duplicated
         */
        private void requireNoPlainConflicts(@NotNull final SyntaxKind[] tokens) {
            final Set<Integer> seen = new HashSet<>();
            for (final SyntaxKind token : tokens) {
                this.requireNoPlainConflict(token);
                if (!seen.add(token.id())) {
                    throw new IllegalStateException(
                            "token " + token.qualifiedName()
                                    + " is already registered as an infix, postfix or ternary operator");
                }
            }
        }

        /**
         * Rejects existing and within-call duplicate prefix tokens.
         *
         * @param tokens the complete atomic registration batch
         * @throws IllegalStateException if a prefix role is occupied or duplicated
         */
        private void requireNoPrefixConflicts(@NotNull final SyntaxKind[] tokens) {
            final Set<Integer> seen = new HashSet<>();
            for (final SyntaxKind token : tokens) {
                if (this.isPrefixOperator(token.id())) {
                    throw new IllegalStateException(
                            "token " + token.qualifiedName() + " is already registered as a prefix operator");
                }
                if (!seen.add(token.id())) {
                    throw new IllegalStateException(
                            "token " + token.qualifiedName() + " is already registered as a prefix operator");
                }
            }
        }

        /**
         * Rejects a duplicate complete glued component sequence.
         *
         * @param sequence the candidate component ids
         * @param glued the candidate synthetic kind used in the message
         * @throws IllegalStateException if the same sequence is already registered
         */
        private void requireNoGluedConflict(@NotNull final GluedSequence sequence,
                                            @NotNull final SyntaxKind glued) {
            if (this.gluedSequences.contains(sequence)) {
                throw new IllegalStateException(
                        "glued operator " + glued.qualifiedName() + " is already registered");
            }
        }

        /**
         * Records one accepted plain left-denotation registration.
         *
         * @param token the registered token
         */
        private void markPlainOperator(@NotNull final SyntaxKind token) {
            this.ensureRoleCapacity(token.id() + 1);
            this.plainOperators[token.id()] = true;
        }

        /**
         * Records one accepted prefix registration.
         *
         * @param token the registered token
         */
        private void markPrefixOperator(@NotNull final SyntaxKind token) {
            this.ensureRoleCapacity(token.id() + 1);
            this.prefixOperators[token.id()] = true;
        }

        /**
         * Reports whether a plain left-denotation registration occupies an id.
         *
         * @param kindId the registry-local kind id
         * @return {@code true} if an accepted registration occupies the id
         */
        private boolean isPlainOperator(final int kindId) {
            return kindId < this.plainOperators.length && this.plainOperators[kindId];
        }

        /**
         * Reports whether a prefix registration occupies an id.
         *
         * @param kindId the registry-local kind id
         * @return {@code true} if an accepted registration occupies the id
         */
        private boolean isPrefixOperator(final int kindId) {
            return kindId < this.prefixOperators.length && this.prefixOperators[kindId];
        }

        /**
         * Grows both role-indexed conflict arrays geometrically when an accepted registration needs a new id.
         *
         * @param requiredLength the exclusive upper bound required by the registration
         */
        private void ensureRoleCapacity(final int requiredLength) {
            if (requiredLength <= this.plainOperators.length) {
                return;
            }
            final int doubled = this.plainOperators.length == 0 ? 1 : this.plainOperators.length * 2;
            final int length = Math.max(requiredLength, doubled);
            this.plainOperators = Arrays.copyOf(this.plainOperators, length);
            this.prefixOperators = Arrays.copyOf(this.prefixOperators, length);
        }

        /**
         * Rejects a left/right infix-shape conflict at one precedence level.
         *
         * @param level the candidate level
         * @param associativity the candidate shape
         * @throws IllegalStateException if the opposite shape already occupies the level
         */
        private void requireAssociativity(final int level, @NotNull final Associativity associativity) {
            final int existing = this.levelShapes[level];
            final int candidate = shape(associativity);
            if (existing == SHAPE_NONE || existing == candidate) {
                return;
            }
            final String held = existing == SHAPE_LEFT ? "left-associative" : "right-associative";
            throw new IllegalStateException(
                    "level " + level + " already holds " + held + " infix operators");
        }
    }

    /**
     * Maps declaration enums into the syntax-kind {@link Builder} API.
     *
     * <p>Mapping occurs once per registration and every validation rule, conflict and lifecycle failure of the delegate
     * applies unchanged. On a closed builder, the lifecycle failure takes precedence over argument validation. A
     * builder is mutable, single-use and confined to one thread.
     *
     * @param <E> the declaration enum type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EnumBuilder<E extends Enum<E> & KindDeclaration> {

        /**
         * Enum-to-kind mapping retained for every registration.
         */
        @NotNull
        private final EnumKinds<E> kinds;

        /**
         * Registry-bound syntax-kind builder implementing validation and assembly.
         */
        @NotNull
        private final Builder delegate;

        /**
         * Creates one registry-bound enum builder.
         *
         * @param kinds the non-null mapping used by every method
         */
        private EnumBuilder(@NotNull final EnumKinds<E> kinds) {
            this.kinds = kinds;
            this.delegate = new Builder(kinds.registry());
        }

        /**
         * Registers one or more left-associative infix constants.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node declaration
         * @param op the first operator declaration
         * @param more additional operator declarations
         * @return this builder
         * @throws NullPointerException if a declaration or varargs element is {@code null}
         * @throws IllegalArgumentException if the level or kind category is invalid
         * @throws IllegalStateException if a role or level conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> infixLeft(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                              @NotNull final E node, @NotNull final E op,
                                              @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.infixLeft(level, this.kind(node, "node"), this.kind(op, "op"), this.more(more));
            return this;
        }

        /**
         * Registers one or more right-associative infix constants.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node declaration
         * @param op the first operator declaration
         * @param more additional operator declarations
         * @return this builder
         * @throws NullPointerException if a declaration or varargs element is {@code null}
         * @throws IllegalArgumentException if the level or kind category is invalid
         * @throws IllegalStateException if a role or level conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> infixRight(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                               @NotNull final E node, @NotNull final E op,
                                               @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.infixRight(level, this.kind(node, "node"), this.kind(op, "op"), this.more(more));
            return this;
        }

        /**
         * Registers one or more non-associative infix constants.
         *
         * @param level the precedence from 1 through 1000
         * @param node the node declaration
         * @param op the first operator declaration
         * @param more additional operator declarations
         * @return this builder
         * @throws NullPointerException if a declaration or varargs element is {@code null}
         * @throws IllegalArgumentException if the level or kind category is invalid
         * @throws IllegalStateException if a role or level conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> infixNonAssociative(
                @Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                @NotNull final E node, @NotNull final E op, @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.infixNonAssociative(
                    level, this.kind(node, "node"), this.kind(op, "op"), this.more(more));
            return this;
        }

        /**
         * Registers one glued infix declaration and its raw component declarations.
         *
         * @param level the precedence from 1 through 1000
         * @param associativity the grouping shape
         * @param node the completed node declaration
         * @param glued the synthetic operator declaration
         * @param first the first raw component declaration
         * @param second the second raw component declaration
         * @param more up to six additional raw components
         * @return this builder
         * @throws NullPointerException if a reference argument or varargs element is {@code null}
         * @throws IllegalArgumentException if the level, category or total arity is invalid
         * @throws IllegalStateException if a sequence or level conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> infixGlued(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                               @NotNull final Associativity associativity,
                                               @NotNull final E node, @NotNull final E glued,
                                               @NotNull final E first, @NotNull final E second,
                                               @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.infixGlued(level, Objects.requireNonNull(associativity, "associativity"),
                    this.kind(node, "node"), this.kind(glued, "glued"), this.kind(first, "first"),
                    this.kind(second, "second"), this.more(more));
            return this;
        }

        /**
         * Registers one or more prefix declarations.
         *
         * @param level the precedence from 1 through 1000
         * @param node the completed node declaration
         * @param op the first operator declaration
         * @param more additional operator declarations
         * @return this builder
         * @throws NullPointerException if a declaration or varargs element is {@code null}
         * @throws IllegalArgumentException if the level or category is invalid
         * @throws IllegalStateException if a role conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> prefix(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                           @NotNull final E node, @NotNull final E op,
                                           @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.prefix(level, this.kind(node, "node"), this.kind(op, "op"), this.more(more));
            return this;
        }

        /**
         * Registers one or more postfix declarations.
         *
         * @param level the precedence from 1 through 1000
         * @param node the completed node declaration
         * @param op the first operator declaration
         * @param more additional operator declarations
         * @return this builder
         * @throws NullPointerException if a declaration or varargs element is {@code null}
         * @throws IllegalArgumentException if the level or category is invalid
         * @throws IllegalStateException if a role conflicts or the builder was already built
         */
        @SafeVarargs
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public final EnumBuilder<E> postfix(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                            @NotNull final E node, @NotNull final E op,
                                            @NotNull final E... more) {
            this.delegate.requireOpen();
            this.delegate.postfix(level, this.kind(node, "node"), this.kind(op, "op"), this.more(more));
            return this;
        }

        /**
         * Registers a delimited postfix declaration.
         *
         * @param level the precedence from 1 through 1000
         * @param node the completed node declaration
         * @param open the opening operator declaration
         * @param close the closing declaration
         * @param inner the grammar run between delimiters
         * @return this builder
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if the level or category is invalid
         * @throws IllegalStateException if a role conflicts or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _, _ -> this", mutates = "this")
        public EnumBuilder<E> postfixDelimited(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                               @NotNull final E node, @NotNull final E open,
                                               @NotNull final E close, @NotNull final Rule inner) {
            this.delegate.requireOpen();
            this.delegate.postfixDelimited(level, this.kind(node, "node"), this.kind(open, "open"),
                    this.kind(close, "close"), Objects.requireNonNull(inner, "inner"));
            return this;
        }

        /**
         * Registers a ternary declaration.
         *
         * @param level the precedence from 1 through 1000
         * @param node the completed node declaration
         * @param question the leading operator declaration
         * @param colon the middle separator declaration
         * @return this builder
         * @throws NullPointerException if a declaration is {@code null}
         * @throws IllegalArgumentException if the level or category is invalid
         * @throws IllegalStateException if a role conflicts or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public EnumBuilder<E> ternary(@Range(from = MIN_LEVEL, to = MAX_LEVEL) final int level,
                                      @NotNull final E node, @NotNull final E question,
                                      @NotNull final E colon) {
            this.delegate.requireOpen();
            this.delegate.ternary(level, this.kind(node, "node"), this.kind(question, "question"),
                    this.kind(colon, "colon"));
            return this;
        }

        /**
         * Names operands in expected-token diagnostics produced by the Pratt driver.
         *
         * @param label the non-blank operand display label
         * @return this builder
         * @throws NullPointerException if {@code label} is {@code null}
         * @throws IllegalArgumentException if {@code label} is blank
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public EnumBuilder<E> operandLabel(@NotNull final String label) {
            this.delegate.requireOpen();
            this.delegate.operandLabel(Objects.requireNonNull(label, "label"));
            return this;
        }

        /**
         * Builds the immutable delegated table and closes the builder.
         *
         * @return a new immutable operator table
         * @throws IllegalStateException if no operator was registered or the builder was already built
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", mutates = "this")
        public OperatorTable build() {
            return this.delegate.build();
        }

        /**
         * Validates and maps one named enum parameter.
         *
         * @param constant the declaration constant
         * @param name the parameter name used by null rejection
         * @return the mapped syntax kind
         * @throws NullPointerException if {@code constant} is {@code null}
         */
        @NotNull
        private SyntaxKind kind(@NotNull final E constant, @NotNull final String name) {
            return this.kinds.kind(Objects.requireNonNull(constant, name));
        }

        /**
         * Validates and maps one variadic enum tail while retaining element indices in null messages.
         *
         * @param more the variadic declaration constants
         * @return a newly allocated mapped syntax-kind array
         * @throws NullPointerException if {@code more} or an element is {@code null}
         */
        @NotNull
        private SyntaxKind[] more(@NotNull final E[] more) {
            Objects.requireNonNull(more, "more");
            final SyntaxKind[] mapped = new SyntaxKind[more.length];
            for (int index = 0; index < more.length; index++) {
                mapped[index] = this.kinds.kind(Objects.requireNonNull(more[index], "more[" + index + "]"));
            }
            return mapped;
        }
    }

    /**
     * Retains one validated builder registration until binding powers and glued tails are materialized.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Registration {

        /**
         * Driver reduction category.
         */
        @NotNull
        private final Operator.Role role;

        /**
         * Infix grouping shape, absent for all other roles.
         */
        @Nullable
        private final Associativity associativity;

        /**
         * Completed node kind.
         */
        @NotNull
        private final SyntaxKind node;

        /**
         * Operator token or synthetic glued kind.
         */
        @NotNull
        private final SyntaxKind operator;

        /**
         * User-facing precedence level.
         */
        private final int level;

        /**
         * Closing delimiter, present only for delimited postfix entries.
         */
        @Nullable
        private final SyntaxKind close;

        /**
         * Inner grammar, present only for delimited postfix entries.
         */
        @Nullable
        private final Rule inner;

        /**
         * Ternary separator, present only for ternary entries.
         */
        @Nullable
        private final SyntaxKind colon;

        /**
         * Complete glued source sequence, absent for ordinary operators.
         */
        @Nullable
        private final SyntaxKind[] gluedComponents;

        /**
         * Creates one validated registration snapshot.
         *
         * @param role the driver reduction category
         * @param associativity the optional infix shape
         * @param node the completed node kind
         * @param operator the ordinary or synthetic operator token
         * @param level the validated precedence level
         * @param close the optional closing delimiter
         * @param inner the optional inner grammar
         * @param colon the optional ternary separator
         * @param gluedComponents the optional complete glued sequence
         */
        private Registration(@NotNull final Operator.Role role, @Nullable final Associativity associativity,
                             @NotNull final SyntaxKind node, @NotNull final SyntaxKind operator, final int level,
                             @Nullable final SyntaxKind close, @Nullable final Rule inner,
                             @Nullable final SyntaxKind colon, @Nullable final SyntaxKind[] gluedComponents) {
            this.role = role;
            this.associativity = associativity;
            this.node = node;
            this.operator = operator;
            this.level = level;
            this.close = close;
            this.inner = inner;
            this.colon = colon;
            this.gluedComponents = gluedComponents;
        }

        /**
         * Computes binding powers and creates the immutable parsing-ready entry.
         *
         * @return a new immutable operator entry
         */
        @NotNull
        private Operator toOperator() {
            final int doubled = 2 * this.level;
            final int lbp;
            final int rbp;
            final boolean nonAssociative;
            switch (this.role) {
                case INFIX -> {
                    final Associativity infixAssociativity = Objects.requireNonNull(
                            this.associativity, "associativity");
                    if (infixAssociativity == Associativity.RIGHT) {
                        lbp = doubled + 1;
                        rbp = doubled;
                    } else {
                        lbp = doubled;
                        rbp = doubled + 1;
                    }
                    nonAssociative = infixAssociativity == Associativity.NONE;
                }
                case PREFIX -> {
                    lbp = 0;
                    rbp = doubled + 1;
                    nonAssociative = false;
                }
                case POSTFIX, DELIMITED -> {
                    lbp = doubled;
                    rbp = 0;
                    nonAssociative = false;
                }
                case TERNARY -> {
                    lbp = doubled + 1;
                    rbp = doubled;
                    nonAssociative = false;
                }
                default -> throw new AssertionError("unknown operator role " + this.role);
            }
            final SyntaxKind first;
            final SyntaxKind[] rest;
            final int count;
            if (this.gluedComponents == null) {
                first = null;
                rest = null;
                count = 0;
            } else {
                first = this.gluedComponents[0];
                rest = Arrays.copyOfRange(this.gluedComponents, 1, this.gluedComponents.length);
                count = this.gluedComponents.length;
            }
            return new Operator(this.role, this.operator, this.node, this.level, lbp, rbp, nonAssociative,
                    this.close, this.inner, this.colon, first, rest, count);
        }
    }

    /**
     * Validates a precedence level.
     *
     * @param level the candidate user-facing level
     * @throws IllegalArgumentException if the level is outside 1 through 1000
     */
    private static void requireLevel(final int level) {
        if (level < MIN_LEVEL || level > MAX_LEVEL) {
            throw new IllegalArgumentException(
                    "operator level must be in [1, 1000]: " + level);
        }
    }

    /**
     * Validates every element of a variadic reference array.
     *
     * @param values the array to inspect
     * @param name the parameter name used in messages
     * @throws NullPointerException if the array or an element is {@code null}
     */
    private static void requireElements(@NotNull final SyntaxKind[] values, @NotNull final String name) {
        Objects.requireNonNull(values, name);
        for (int index = 0; index < values.length; index++) {
            Objects.requireNonNull(values[index], name + "[" + index + "]");
        }
    }

    /**
     * Prepends the required first token to a validated variadic tail.
     *
     * @param first the first token
     * @param rest the additional tokens
     * @return a newly allocated complete token array
     */
    @NotNull
    private static SyntaxKind[] prepend(@NotNull final SyntaxKind first, @NotNull final SyntaxKind[] rest) {
        final SyntaxKind[] tokens = new SyntaxKind[rest.length + 1];
        tokens[0] = first;
        System.arraycopy(rest, 0, tokens, 1, rest.length);
        return tokens;
    }

    /**
     * Validates one completed-node kind.
     *
     * @param node the candidate node kind
     * @throws IllegalArgumentException if the kind is not a node
     */
    private static void requireNode(@NotNull final SyntaxKind node) {
        if (!node.isNode()) {
            throw new IllegalArgumentException("kind " + node.qualifiedName() + " is not a node kind");
        }
    }

    /**
     * Validates one usable operator or delimiter token.
     *
     * @param token the candidate token kind
     * @throws IllegalArgumentException if the kind is EOF, trivia or not a token
     */
    private static void requireOperatorToken(@NotNull final SyntaxKind token) {
        if (token.isEof()) {
            throw new IllegalArgumentException(
                    "kind " + token.qualifiedName() + " is the end-of-input kind");
        }
        if (!token.isToken() || token.isTrivia()) {
            throw new IllegalArgumentException(
                    "kind " + token.qualifiedName() + " is not usable as an operator token");
        }
    }

    /**
     * Converts associativity into the level-conflict shape.
     *
     * @param associativity the grouping declaration
     * @return the left shape for {@code LEFT}/{@code NONE}, otherwise the right shape
     */
    private static int shape(@NotNull final Associativity associativity) {
        return associativity == Associativity.RIGHT ? SHAPE_RIGHT : SHAPE_LEFT;
    }

    /**
     * Stores one immutable sequence of registry-local component ids for duplicate glued-operator detection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GluedSequence {

        /**
         * Registry-local component ids in source order.
         */
        @NotNull
        private final int[] ids;

        /**
         * Cached array hash for set lookup.
         */
        private final int hash;

        /**
         * Copies the ids of one validated glued-component sequence.
         *
         * @param components the sequence to snapshot
         */
        private GluedSequence(@NotNull final SyntaxKind[] components) {
            this.ids = new int[components.length];
            for (int index = 0; index < components.length; index++) {
                this.ids[index] = components[index].id();
            }
            this.hash = Arrays.hashCode(this.ids);
        }

        /**
         * Compares this sequence with another sequence by component ids.
         *
         * @param other the potential equal sequence
         * @return {@code true} when both sequences contain the same ids in the same order
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof GluedSequence sequence && Arrays.equals(this.ids, sequence.ids));
        }

        /**
         * Returns the cached content hash.
         *
         * @return the sequence hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
    }
}
