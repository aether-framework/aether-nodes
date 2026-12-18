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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.jvmsig.internal.compile.CompileOutcome;
import de.splatgames.aether.nodes.kit.jvmsig.internal.compile.CompileSession;
import de.splatgames.aether.nodes.kit.jvmsig.internal.compile.CompilerSettings;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.MethodSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Compiles Java-like declaration text into JVM descriptors and generic signatures.
 *
 * <p>Methods, constructors, fields, standalone types, and class headers use the same deterministic name resolver. The
 * compiler searches the JDK platform, uses the built-in {@code java.lang} table, accepts source-only features, assumes
 * unresolved multi-segment class names with {@code AN1076}, limits input to 65,536 UTF-16 units, and limits type
 * nesting to 128.
 * Application classes are visible only through an explicitly configured {@link ClassOracle}.
 *
 * <h2>Embedded input</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureCompilerEmbedded :
 * final SourceMap map = SourceMap.create();
 * final SourceUnit unit = map.addRoot(SourceText.of("Example.java", "@Sig(\"List<String> value\")"));
 * final SignatureInput input = SignatureInput.of(map, unit, 6, 24);
 * final SignatureCompiler compiler = SignatureCompiler.builder()
 *         .imports(Imports.builder().onDemand("java.util").build())
 *         .build();
 * final SignatureResult<CompiledType> result = compiler.field(input, SignatureContext.none());
 * // result.valueOrThrow().descriptor() -> Ljava/util/List;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Diagnostics and failure</h2>
 * <p>Malformed signature text never throws. It produces a null result value and source-located diagnostics.
 * Configuration misuse throws {@link IllegalArgumentException}; an unavailable unit body may throw
 * {@link IllegalStateException}; a
 * user oracle exception propagates unchanged. Cancellation overloads propagate
 * {@link de.splatgames.aether.nodes.control.CancelledException}. A receiver parameter must be the first, non-array
 * parameter of a non-static method; other receiver positions produce {@code AN1094}.
 *
 * <h2>Thread safety and cost</h2>
 * <p>Instances are immutable and thread-safe. Every call owns a fresh compile session and oracle memo. Lexing and
 * parsing are linear in selected input length. Resolution is linear in syntax size times enclosing-level and import
 * count.
 * Input-shaped type traversal is iterative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaSignatures
 * @see CompiledClass
 * @see Builder
 */
public final class SignatureCompiler {

    /**
     * Shared compiler carrying documented defaults.
     */
    @NotNull
    private static final SignatureCompiler DEFAULTS = new Builder().build();

    /**
     * Immutable settings shared by per-call sessions.
     */
    @NotNull
    private final CompilerSettings settings;

    /**
     * Stores one validated immutable settings value.
     *
     * @param settings compiler settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    private SignatureCompiler(@NotNull final CompilerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the shared compiler carrying all documented defaults.
     *
     * @return the immutable shared compiler
     */
    @NotNull
    @Contract(pure = true)
    public static SignatureCompiler defaults() {
        return DEFAULTS;
    }

    /**
     * Starts a compiler builder with documented defaults.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Compiles standalone method text with an empty context and no cancellation.
     *
     * @param signature complete method signature
     * @return a value-or-diagnostics result
     * @throws NullPointerException if {@code signature} is {@code null}
     */
    @NotNull
    public SignatureResult<CompiledMethod> method(@NotNull final String signature) {
        return this.method(SignatureInput.of(Objects.requireNonNull(signature, "signature")),
                SignatureContext.none(), Cancellation.NONE);
    }

    /**
     * Compiles a method with no cancellation.
     *
     * @param input selected signature input
     * @param context declaring and enclosing context
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     */
    @NotNull
    public SignatureResult<CompiledMethod> method(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        return this.method(input, context, Cancellation.NONE);
    }

    /**
     * Compiles a method with cooperative cancellation.
     *
     * @param input selected signature input
     * @param context declaring and enclosing context
     * @param cancellation cancellation token checked during every input-proportional phase
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public SignatureResult<CompiledMethod> method(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        final CompileOutcome<MethodModel> outcome = this.session(input, context, cancellation).method();
        return methodResult(outcome);
    }

    /**
     * Compiles a constructor with no cancellation.
     *
     * @param input selected constructor input
     * @param context context containing a declaring class
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if no declaring class is set, an inner outer class cannot be determined, or a
     *         textual context level cannot be resolved
     */
    @NotNull
    public SignatureResult<CompiledMethod> constructor(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        return this.constructor(input, context, Cancellation.NONE);
    }

    /**
     * Compiles a constructor with cooperative cancellation.
     *
     * @param input selected constructor input
     * @param context context containing a declaring class
     * @param cancellation cancellation token checked during every input-proportional phase
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if no declaring class is set, an inner outer class cannot be determined, or a
     *         textual context level cannot be resolved
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public SignatureResult<CompiledMethod> constructor(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        final CompileOutcome<MethodModel> outcome = this.session(input, context, cancellation).constructor();
        return methodResult(outcome);
    }

    /**
     * Compiles standalone class-header text with an empty context and no cancellation.
     *
     * @param header Java-like class or interface header
     * @return a value-or-diagnostics result
     * @throws NullPointerException if {@code header} is {@code null}
     */
    @NotNull
    public SignatureResult<CompiledClass> classHeader(@NotNull final String header) {
        return this.classHeader(SignatureInput.of(Objects.requireNonNull(header, "header")),
                SignatureContext.none(), Cancellation.NONE);
    }

    /**
     * Compiles a class or interface header without cancellation.
     *
     * <p>The accepted grammar is optional modifiers and annotations, an optional {@code class} or {@code interface}
     * keyword, an optional name and formal type parameters, an optional superclass, interfaces, and semicolon. An
     * omitted keyword means class and an omitted superclass means {@code java.lang.Object}. Empty text therefore
     * describes an unnamed class extending Object.
     *
     * <p>{@link SignatureContext#declaringClass()} names the class being declared, not its enclosing class. Level zero
     * represents that class, and its configured type-parameter entry is ignored because the header declares those
     * parameters. Levels one and later represent enclosing classes. Without a declaring descriptor, the written name
     * and current package name the class; without either, the header is anonymous. A written name that differs from the
     * declaring binary simple name is retained without a diagnostic while self references use the descriptor.
     *
     * <p>Invalid direct supertypes report {@code AN1097}; class/interface placement mismatches report {@code AN1098};
     * erased duplicate interfaces report {@code AN1099}. Name and bound resolution can report {@code AN1075} through
     * {@code AN1089}. Cyclic inheritance and final or sealed superclass rules are not checked because
     * {@link ClassOracle} does not expose those properties.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=signatureCompilerClassHeader :
     * final SignatureCompiler compiler = SignatureCompiler.builder()
     *         .imports(Imports.builder().currentPackage("com.example").build())
     *         .build();
     * final CompiledClass box = compiler.classHeader(
     *         SignatureInput.of("class Box<T extends Comparable<T>> implements Comparable<Box<T>>"),
     *         SignatureContext.none()).valueOrThrow();
     * // box.signatureAttribute()
     * // -> <T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;Ljava/lang/Comparable<Lcom/example/Box<TT;>;>;
     * }
     * <!-- @formatter:on -->
     *
     * @param input selected header input
     * @param context class being declared and its enclosing scopes
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level at index one or later cannot be resolved
     */
    @NotNull
    public SignatureResult<CompiledClass> classHeader(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        return this.classHeader(input, context, Cancellation.NONE);
    }

    /**
     * Compiles a class or interface header with cooperative cancellation.
     *
     * <p>Work is linear in input and syntax size times enclosing-level and import count. Malformed text never throws;
     * user oracle failures propagate unchanged.
     *
     * @param input selected header input
     * @param context class being declared and its enclosing scopes
     * @param cancellation cancellation token checked during every input-proportional phase
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level at index one or later cannot be resolved
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public SignatureResult<CompiledClass> classHeader(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        final CompileOutcome<ClassHeaderModel> outcome = this.session(input, context, cancellation).classHeader();
        return classResult(outcome);
    }

    /**
     * Compiles standalone non-void type text with an empty context and no cancellation.
     *
     * @param type complete type text
     * @return a value-or-diagnostics result
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public SignatureResult<CompiledType> type(@NotNull final String type) {
        return this.type(SignatureInput.of(Objects.requireNonNull(type, "type")),
                SignatureContext.none(), Cancellation.NONE);
    }

    /**
     * Compiles a standalone type with no cancellation.
     *
     * @param input selected type input
     * @param context declaring and enclosing context
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     */
    @NotNull
    public SignatureResult<CompiledType> type(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        return this.type(input, context, Cancellation.NONE);
    }

    /**
     * Compiles a standalone type with cooperative cancellation.
     *
     * @param input selected type input
     * @param context declaring and enclosing context
     * @param cancellation cancellation token checked during every input-proportional phase
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public SignatureResult<CompiledType> type(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        final CompileOutcome<JvmType> outcome = this.session(input, context, cancellation).type();
        return typeResult(outcome);
    }

    /**
     * Compiles a field declaration with no cancellation.
     *
     * @param input selected field input
     * @param context declaring and enclosing context
     * @return a value-or-diagnostics result retaining the optional field name
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     */
    @NotNull
    public SignatureResult<CompiledType> field(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        return this.field(input, context, Cancellation.NONE);
    }

    /**
     * Compiles a field declaration with cooperative cancellation.
     *
     * @param input selected field input
     * @param context declaring and enclosing context
     * @param cancellation cancellation token checked during every input-proportional phase
     * @return a value-or-diagnostics result retaining the optional field name
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual context level cannot be resolved
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public SignatureResult<CompiledType> field(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        final CompileOutcome<JvmType> outcome = this.session(input, context, cancellation).field();
        return typeResult(outcome);
    }

    /**
     * Resolves caller-parsed method syntax without repeating parser diagnostics.
     *
     * <p>The caller-held syntax walk is linear in syntax size. Missing or invalid segments produce a failed result and,
     * when no prior diagnostic exists in the call, {@code AN1075}.
     *
     * @param syntax caller-parsed method syntax
     * @param input input whose offsets the syntax uses
     * @param context declaring and enclosing context
     * @return a value-or-diagnostics result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the syntax range lies outside the input or a textual context level fails
     */
    @ApiStatus.Experimental
    @NotNull
    public SignatureResult<CompiledMethod> resolve(@NotNull final MethodSyntax syntax,
            @NotNull final SignatureInput input,
            @NotNull final SignatureContext context) {
        final CompileOutcome<MethodModel> outcome = this.session(input, context, Cancellation.NONE)
                .resolve(Objects.requireNonNull(syntax, "syntax"));
        return methodResult(outcome);
    }

    /**
     * Returns the configured class metadata source.
     *
     * @return the immutable or thread-safe oracle
     */
    @NotNull
    public ClassOracle oracle() {
        return this.settings.oracle();
    }

    /**
     * Returns the configured source-style imports.
     *
     * @return the immutable import configuration
     */
    @NotNull
    public Imports imports() {
        return this.settings.imports();
    }

    /**
     * Returns the policy for unresolved class names.
     *
     * @return the configured policy
     */
    @NotNull
    public UnknownClassPolicy unknownClasses() {
        return this.settings.unknownClasses();
    }

    /**
     * Returns the policy for one optional source feature.
     *
     * @param feature feature to query
     * @return the configured policy
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @NotNull
    public FeaturePolicy feature(@NotNull final SignatureFeature feature) {
        return this.settings.feature(Objects.requireNonNull(feature, "feature"));
    }

    /**
     * Reports whether the built-in java.lang metadata table is enabled.
     *
     * @return the configured table flag
     */
    public boolean javaLangTable() {
        return this.settings.javaLangTable();
    }

    /**
     * Reports whether warnings are promoted to errors at emission time.
     *
     * @return the configured promotion flag
     */
    public boolean warningsAsErrors() {
        return this.settings.warningsAsErrors();
    }

    /**
     * Returns the maximum selected input length.
     *
     * @return a positive UTF-16 unit count
     */
    public int maxInputLength() {
        return this.settings.maxInputLength();
    }

    /**
     * Returns the parser type-nesting limit.
     *
     * @return a value from one through 1024
     */
    public int maxTypeNesting() {
        return this.settings.maxTypeNesting();
    }

    /**
     * Returns a bounded settings summary.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String raw = "SignatureCompiler[imports=" + this.imports()
                + ", unknown=" + this.unknownClasses()
                + ", javaLangTable=" + this.javaLangTable()
                + ", warningsAsErrors=" + this.warningsAsErrors()
                + ", maxInputLength=" + this.maxInputLength()
                + ", maxTypeNesting=" + this.maxTypeNesting() + "]";
        return raw.length() <= 256 ? raw : raw.substring(0, 255) + "…";
    }

    /**
     * Creates one null-checked per-call session.
     *
     * @param input signature input
     * @param context signature context
     * @param cancellation cancellation token
     * @return fresh session
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private CompileSession session(@NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        return new CompileSession(this.settings,
                Objects.requireNonNull(input, "input"),
                Objects.requireNonNull(context, "context"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Wraps an internal class-header model in the public compiled view.
     *
     * @param outcome internal outcome
     * @return public result
     */
    @NotNull
    private static SignatureResult<CompiledClass> classResult(@NotNull final CompileOutcome<ClassHeaderModel> outcome) {
        final CompiledClass value = outcome.model() == null ? null : new CompiledClass(outcome.model());
        return SignatureResult.of(value, outcome.diagnostics(), outcome.sourceMap());
    }

    /**
     * Wraps an internal method model in the public compiled view.
     *
     * @param outcome internal outcome
     * @return public result
     */
    @NotNull
    private static SignatureResult<CompiledMethod> methodResult(@NotNull final CompileOutcome<MethodModel> outcome) {
        final CompiledMethod value = outcome.model() == null ? null : new CompiledMethod(outcome.model());
        return SignatureResult.of(value, outcome.diagnostics(), outcome.sourceMap());
    }

    /**
     * Wraps an internal type model in the public compiled view.
     *
     * @param outcome internal outcome
     * @return public result
     */
    @NotNull
    private static SignatureResult<CompiledType> typeResult(@NotNull final CompileOutcome<JvmType> outcome) {
        final CompiledType value = outcome.model() == null ? null : new CompiledType(outcome.model(), outcome.name());
        return SignatureResult.of(value, outcome.diagnostics(), outcome.sourceMap());
    }

    /**
     * Accumulates immutable compiler settings.
     *
     * <p>A fresh builder uses {@link Imports#javaLang()}, {@link ClassOracle#platform()},
     * {@link UnknownClassPolicy#ASSUME_WITH_WARNING}, {@link FeaturePolicy#ACCEPT} for every feature, the java.lang
     * table, no warning promotion, an input limit of 65,536 UTF-16 units, and a nesting limit of 128. Scalar calls
     * replace prior values. Calling {@link #build()} repeatedly is supported.
     *
     * <h2>Thread safety</h2>
     * <p>A builder is mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SignatureCompiler#builder()
     */
    public static final class Builder {

        /**
         * Pending imports.
         */
        @NotNull
        private Imports imports = Imports.javaLang();

        /**
         * Pending class oracle.
         */
        @NotNull
        private ClassOracle oracle = ClassOracle.platform();

        /**
         * Pending unknown-class policy.
         */
        @NotNull
        private UnknownClassPolicy unknownClasses = UnknownClassPolicy.ASSUME_WITH_WARNING;

        /**
         * Pending feature policies indexed by enum ordinal.
         */
        @NotNull
        private final FeaturePolicy[] featurePolicies = new FeaturePolicy[SignatureFeature.values().length];

        /**
         * Pending built-in java.lang table flag.
         */
        private boolean javaLangTable = true;

        /**
         * Pending warning-promotion flag.
         */
        private boolean warningsAsErrors;

        /**
         * Pending input-length limit.
         */
        private int maxInputLength = 65_536;

        /**
         * Pending type-nesting limit.
         */
        private int maxTypeNesting = 128;

        /**
         * Creates a builder carrying documented defaults.
         */
        private Builder() {
            Arrays.fill(this.featurePolicies, FeaturePolicy.ACCEPT);
        }

        /**
         * Sets source-style imports.
         *
         * @param imports immutable import configuration
         * @return this builder
         * @throws NullPointerException if {@code imports} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder imports(@NotNull final Imports imports) {
            this.imports = Objects.requireNonNull(imports, "imports");
            return this;
        }

        /**
         * Sets the class metadata source.
         *
         * @param oracle deterministic thread-safe oracle
         * @return this builder
         * @throws NullPointerException if {@code oracle} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder oracle(@NotNull final ClassOracle oracle) {
            this.oracle = Objects.requireNonNull(oracle, "oracle");
            return this;
        }

        /**
         * Sets the unresolved class-name policy.
         *
         * @param policy policy to apply
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder unknownClasses(@NotNull final UnknownClassPolicy policy) {
            this.unknownClasses = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Sets the policy for one optional source feature.
         *
         * @param feature feature to configure
         * @param policy policy to apply
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @Contract("_, _ -> this")
        @NotNull
        @SuppressWarnings("EnumOrdinal")
        public Builder feature(@NotNull final SignatureFeature feature,
                @NotNull final FeaturePolicy policy) {
            this.featurePolicies[Objects.requireNonNull(feature, "feature").ordinal()]
                    = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Enables or disables the built-in java.lang metadata table.
         *
         * @param enabled whether the table is consulted before the oracle
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder javaLangTable(final boolean enabled) {
            this.javaLangTable = enabled;
            return this;
        }

        /**
         * Enables or disables warning promotion.
         *
         * @param enabled whether emitted warnings become errors
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder warningsAsErrors(final boolean enabled) {
            this.warningsAsErrors = enabled;
            return this;
        }

        /**
         * Sets the maximum selected input length.
         *
         * @param limit positive UTF-16 unit limit
         * @return this builder
         * @throws IllegalArgumentException if {@code limit < 1}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder maxInputLength(@Range(from = 1, to = Integer.MAX_VALUE) final int limit) {
            if (limit < 1) {
                throw new IllegalArgumentException("maxInputLength must be positive: " + limit);
            }
            this.maxInputLength = limit;
            return this;
        }

        /**
         * Sets the parser type-nesting limit.
         *
         * @param limit value from one through 1024
         * @return this builder
         * @throws IllegalArgumentException if {@code limit} is outside {@code [1, 1024]}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder maxTypeNesting(@Range(from = 1, to = 1024) final int limit) {
            if (limit < 1 || limit > 1024) {
                throw new IllegalArgumentException("maxTypeNesting must be in [1, 1024]: " + limit);
            }
            this.maxTypeNesting = limit;
            return this;
        }

        /**
         * Creates an immutable compiler snapshot.
         *
         * @return a new compiler independent of later builder changes
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public SignatureCompiler build() {
            return new SignatureCompiler(new CompilerSettings(
                    this.oracle,
                    this.imports,
                    this.unknownClasses,
                    this.featurePolicies,
                    this.javaLangTable,
                    this.warningsAsErrors,
                    this.maxInputLength,
                    this.maxTypeNesting));
        }
    }
}
