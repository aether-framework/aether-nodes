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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Reportable;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reports a dependency cycle or a non-convergent circular attribute.
 *
 * <p>A direct or indirect dependency cycle carries {@link TreeCodes#ATTRIBUTE_CYCLE} and lists the repeated node as
 * both the first and last member of {@link #chain()}. A circular fixpoint that exhausts its configured cap carries
 * {@link TreeCodes#ATTRIBUTE_NOT_CONVERGED}, stores the driver node as its sole chain member and exposes the attempted
 * pass count through {@link #iterations()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=attributeCycleReport :
 * final Object node = new Object();
 * @SuppressWarnings({"rawtypes", "unchecked"})
 * final Attribute<Object, Integer>[] holder = new Attribute[1];
 * holder[0] = Attribute.of("depth", current -> holder[0].get(current));
 * try {
 *     holder[0].get(node);
 * } catch (final AttributeCycleException exception) {
 *     return exception.toDiagnostic().code().id();
 * }
 * throw new IllegalStateException("the cycle was not detected");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Diagnostics and rendering</h2>
 * {@link #toDiagnostic()} creates a locationless error whose structured message is the same text as
 * {@link #getMessage()}. Chain summaries use runtime class names and deterministic first-occurrence indices; they
 * never call a node's {@code toString} or expose identity hashes. At most the last 32 chain elements are rendered.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe after construction. The chain is an unmodifiable snapshot. Normal exception
 * stack traces and suppression semantics are retained because an attribute cycle is a language implementation error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Attribute
 */
public final class AttributeCycleException extends IllegalStateException implements Reportable {

    /**
     * Preserves the serialized scalar field form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Bounds diagnostic rendering while retaining the closing repetition.
     */
    private static final int MAX_RENDERED_CHAIN_ELEMENTS = 32;

    /**
     * Identifies the attribute whose evaluation failed.
     */
    @NotNull
    private final String attributeName;

    /**
     * Retains the dependency objects without requiring them to be serializable.
     */
    @NotNull
    private final transient List<Object> chain;

    /**
     * Retains deterministic bounded chain text for messages and serialization.
     */
    @NotNull
    private final String chainSummary;

    /**
     * Distinguishes exhausted fixpoint iteration from a dependency cycle.
     */
    private final boolean nonConvergent;

    /**
     * Stores the exhausted pass count, or zero for a dependency cycle.
     */
    private final int iterations;

    /**
     * Stores the serializable concrete diagnostic declaration.
     */
    @NotNull
    private final TreeCodes code;

    /**
     * Creates one immutable attribute failure from validated factory data.
     *
     * @param attributeName the non-blank attribute name
     * @param chain the unmodifiable dependency snapshot
     * @param chainSummary the bounded deterministic chain text
     * @param nonConvergent whether the fixpoint cap was exhausted
     * @param iterations the attempted pass count, or zero for a cycle
     * @param code the matching tree diagnostic code
     */
    private AttributeCycleException(@NotNull final String attributeName,
            @NotNull final List<Object> chain,
            @NotNull final String chainSummary,
            final boolean nonConvergent,
            final int iterations,
            @NotNull final TreeCodes code) {
        super(message(code, attributeName, chainSummary, iterations).toPlainString());
        this.attributeName = attributeName;
        this.chain = chain;
        this.chainSummary = chainSummary;
        this.nonConvergent = nonConvergent;
        this.iterations = iterations;
        this.code = code;
    }

    /**
     * Creates a repeated-dependency failure for an evaluation stack slice.
     *
     * @param attributeName the attribute name
     * @param chain the cycle beginning and ending with an equivalent node
     * @param identityKeyed whether first occurrences compare by identity
     * @return a new {@code AN0310} exception
     * @throws NullPointerException if an argument or chain element is {@code null}
     */
    @NotNull
    static AttributeCycleException cycle(@NotNull final String attributeName,
            @NotNull final List<?> chain,
            final boolean identityKeyed) {
        Objects.requireNonNull(attributeName, "attributeName");
        final List<Object> copy = copyChain(chain);
        final String summary = renderChain(copy, identityKeyed);
        return new AttributeCycleException(
                attributeName, copy, summary, false, 0, TreeCodes.ATTRIBUTE_CYCLE);
    }

    /**
     * Creates a fixpoint-cap failure for one driver node.
     *
     * @param attributeName the attribute name
     * @param driverNode the node whose access started iteration
     * @param iterations the exhausted configured cap
     * @return a new {@code AN0311} exception
     * @throws NullPointerException if {@code attributeName} or {@code driverNode} is {@code null}
     * @throws IllegalArgumentException if {@code iterations} is outside {@code 1..1000000}
     */
    @NotNull
    static AttributeCycleException notConverged(@NotNull final String attributeName,
            @NotNull final Object driverNode,
            final int iterations) {
        Objects.requireNonNull(attributeName, "attributeName");
        Objects.requireNonNull(driverNode, "driverNode");
        if (iterations < 1 || iterations > 1_000_000) {
            throw new IllegalArgumentException("iterations " + iterations + " is outside 1..1000000");
        }
        final List<Object> chain = List.of(driverNode);
        return new AttributeCycleException(
                attributeName,
                chain,
                renderChain(chain, true),
                true,
                iterations,
                TreeCodes.ATTRIBUTE_NOT_CONVERGED);
    }

    /**
     * Recreates the exception with an empty final chain after deserialization.
     *
     * <p>Node objects remain transient because they need not be serializable. Returning a newly constructed exception
     * preserves the scalar failure data while final-field publication keeps {@link #chain()} non-null for readers.
     *
     * @return the reconstructed failure with an empty dependency chain
     */
    @Serial
    @NotNull
    private Object readResolve() {
        final AttributeCycleException restored = new AttributeCycleException(
                this.attributeName,
                List.of(),
                this.chainSummary,
                this.nonConvergent,
                this.iterations,
                this.code);
        restored.setStackTrace(this.getStackTrace());
        final Throwable cause = this.getCause();
        if (cause != null) {
            restored.initCause(cause);
        }
        for (final Throwable suppressed : this.getSuppressed()) {
            restored.addSuppressed(suppressed);
        }
        return restored;
    }

    /**
     * Returns the attribute's caller-supplied name.
     *
     * @return the non-blank name used in the failure message
     */
    @NotNull
    @Contract(pure = true)
    public String attributeName() {
        return this.attributeName;
    }

    /**
     * Returns the dependency cycle or sole circular driver node.
     *
     * <p>A dependency cycle repeats its first key as the last element. A non-convergent failure has exactly one member.
     * After Java deserialization, this snapshot is empty because node references are deliberately not serialized.
     *
     * @return a non-null unmodifiable snapshot in evaluation order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Object> chain() {
        return this.chain;
    }

    /**
     * Reports whether circular fixpoint iteration exhausted its cap.
     *
     * @return {@code true} for {@code AN0311}; {@code false} for {@code AN0310}
     */
    @Contract(pure = true)
    public boolean nonConvergent() {
        return this.nonConvergent;
    }

    /**
     * Returns the number of circular iterations attempted.
     *
     * @return zero for a dependency cycle, otherwise the exhausted cap
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 1_000_000) int iterations() {
        return this.iterations;
    }

    /**
     * Returns the stable tree diagnostic code for the failure kind.
     *
     * @return {@link TreeCodes#ATTRIBUTE_CYCLE} or {@link TreeCodes#ATTRIBUTE_NOT_CONVERGED}
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticCode code() {
        return this.code;
    }

    /**
     * Converts the failure to a locationless error diagnostic.
     *
     * <p>The returned diagnostic has no labels and its plain message equals {@link #getMessage()}.
     *
     * @return a new immutable diagnostic carrying {@link #code()}
     */
    @NotNull
    @Contract(pure = true)
    @Override
    public Diagnostic toDiagnostic() {
        return Diagnostic.builder(this.code, message(
                this.code, this.attributeName, this.chainSummary, this.iterations)).build();
    }

    /**
     * Renders a bounded dependency chain without invoking node string conversion.
     *
     * <p>Each label contains the runtime simple class name and the index of its first equivalent occurrence. The last
     * 32 elements are retained when truncation is necessary, preserving the repeated closing node.
     *
     * @param chain the dependency sequence
     * @param identityKeyed whether occurrences compare by identity rather than value equality
     * @return bounded deterministic text
     * @throws NullPointerException if {@code chain} or an element is {@code null}
     */
    @NotNull
    static String renderChain(@NotNull final List<?> chain, final boolean identityKeyed) {
        final List<Object> copy = copyChain(chain);
        final int omitted = Math.max(0, copy.size() - MAX_RENDERED_CHAIN_ELEMENTS);
        final StringBuilder result = new StringBuilder();
        if (omitted > 0) {
            result.append("... (").append(omitted).append(" more) -> ");
        }
        for (int index = omitted; index < copy.size(); index++) {
            if (index > omitted) {
                result.append(" -> ");
            }
            final Object element = copy.get(index);
            final Class<?> type = element.getClass();
            final String simpleName = type.getSimpleName();
            result.append(simpleName.isEmpty() ? type.getName() : simpleName)
                    .append('#')
                    .append(firstOccurrence(copy, element, index, identityKeyed));
        }
        return result.toString();
    }

    /**
     * Copies a wildcard list and rejects null elements before it reaches exception state.
     *
     * @param chain the caller-provided chain
     * @return an unmodifiable object-typed snapshot
     * @throws NullPointerException if {@code chain} or an element is {@code null}
     */
    @NotNull
    private static List<Object> copyChain(@NotNull final List<?> chain) {
        Objects.requireNonNull(chain, "chain");
        final List<Object> copy = new ArrayList<>(chain.size());
        for (final Object element : chain) {
            copy.add(Objects.requireNonNull(element, "chain element"));
        }
        return List.copyOf(copy);
    }

    /**
     * Finds the first equivalent element without hashing or converting it to text.
     *
     * @param chain the validated chain snapshot
     * @param element the element whose label is being produced
     * @param end the inclusive latest index to inspect
     * @param identityKeyed whether equivalence is object identity
     * @return the first equivalent zero-based index
     */
    private static int firstOccurrence(@NotNull final List<Object> chain,
            @NotNull final Object element,
            final int end,
            final boolean identityKeyed) {
        for (int index = 0; index <= end; index++) {
            final Object candidate = chain.get(index);
            if (identityKeyed ? sameIdentity(candidate, element) : Objects.equals(candidate, element)) {
                return index;
            }
        }
        throw new AssertionError("chain element was not found in its own prefix");
    }

    /**
     * Compares two chain elements under the identity-keyed regime.
     *
     * @param first the earlier chain element
     * @param second the rendered chain element
     * @return {@code true} only for the same object
     */
    // Identity is the attribute's explicit key relation.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final Object first, @NotNull final Object second) {
        return first == second;
    }

    /**
     * Binds the stable code template from retained scalar fields.
     *
     * @param code the failure kind
     * @param attributeName the caller-supplied attribute name
     * @param chainSummary the bounded dependency chain rendering
     * @param iterations the attempted iteration count
     * @return a new structured message
     * @throws IllegalArgumentException if {@code code} is not an attribute failure code
     */
    @NotNull
    private static Message message(@NotNull final TreeCodes code,
            @NotNull final String attributeName,
            @NotNull final String chainSummary,
            final int iterations) {
        return switch (code) {
            case ATTRIBUTE_CYCLE -> code.template().bind(
                    Arg.symbol("attribute", attributeName),
                    Arg.text("chain", chainSummary));
            case ATTRIBUTE_NOT_CONVERGED -> code.template().bind(
                    Arg.symbol("attribute", attributeName),
                    Arg.number("iterations", iterations));
            default -> throw new IllegalArgumentException("unexpected attribute failure code: " + code);
        };
    }
}
