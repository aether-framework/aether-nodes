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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced while reading and compiling Java-like JVM signatures.
 *
 * <p>Syntax diagnostics identify declaration shapes that cannot be represented by JVM descriptors or generic
 * signatures. Policy-dependent diagnostics are declared here as well so every front-end layer shares one stable code
 * space.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureDiagnostic :
 * final String message = KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT.template()
 *         .bind(Arg.type("type", "int"))
 *         .toPlainString();
 * // message -> primitive type `int` cannot be a type argument
 * }
 * <!-- @formatter:on -->
 *
 * <p>Constants are immutable and thread-safe. Additional codes may be added in later releases, so source-compatible
 * switches require a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum KitJvmsigCodes implements DiagnosticCode {

    /**
     * Reports {@code void} where only a value or reference type is permitted.
     */
    VOID_NOT_RETURN_TYPE(
            "AN1060", Severity.ERROR, "void outside the return position",
            "{keyword} is only allowed as a return type"),

    /**
     * Reports a variable-arity parameter before another parameter.
     */
    VARARGS_NOT_LAST(
            "AN1061", Severity.ERROR, "variable arity parameter is not last",
            "variable arity parameter must be the last parameter"),

    /**
     * Reports array brackets after a variable-arity declarator.
     */
    VARARGS_WITH_BRACKETS(
            "AN1062", Severity.ERROR, "array brackets after a variable arity parameter",
            "array brackets after a variable arity parameter are not allowed"),

    /**
     * Reports a primitive type in a generic type-argument position.
     */
    PRIMITIVE_TYPE_ARGUMENT(
            "AN1063", Severity.ERROR, "primitive type used as a type argument",
            "primitive type {type} cannot be a type argument"),

    /**
     * Reports the diamond operator in a declaration signature.
     */
    DIAMOND_NOT_ALLOWED(
            "AN1064", Severity.ERROR, "diamond in a signature",
            "diamond {diamond} is not allowed in a signature"),

    /**
     * Reports a wildcard outside a generic type-argument position.
     */
    WILDCARD_NOT_TYPE_ARGUMENT(
            "AN1065", Severity.ERROR, "wildcard outside a type argument",
            "wildcard {wildcard} is only allowed as a type argument"),

    /**
     * Reports a Java word that cannot serve as a declaration name.
     */
    RESERVED_KEYWORD_NAME(
            "AN1066", Severity.ERROR, "word cannot be used as a name",
            "{word} cannot be used as a name"),

    /**
     * Reports a source-level feature rejected by the configured signature policy.
     */
    FEATURE_NOT_ALLOWED(
            "AN1067", Severity.ERROR, "signature feature rejected by policy",
            "{feature} is not allowed in this signature"),

    /**
     * Reports an array type whose total rank exceeds the JVM limit.
     */
    TOO_MANY_DIMENSIONS(
            "AN1069", Severity.ERROR, "too many array dimensions",
            "array type has {count} dimensions, but at most 255 are allowed"),

    /**
     * Reports a method descriptor whose parameters exceed the JVM slot limit.
     */
    TOO_MANY_PARAMETER_SLOTS(
            "AN1070", Severity.ERROR, "too many parameter slots",
            "parameters need {slots} slots, but at most 255 are allowed"),

    /**
     * Reports significant input after a complete declaration signature.
     */
    TRAILING_INPUT(
            "AN1071", Severity.ERROR, "trailing input after the signature",
            "unexpected input after the signature"),

    /**
     * Reports signature source text longer than the configured compiler limit.
     */
    SIGNATURE_TOO_LONG(
            "AN1072", Severity.ERROR, "signature text is too long",
            "signature text is longer than {limit} characters"),

    /**
     * Reports a type name that cannot be resolved.
     */
    UNRESOLVED_TYPE(
            "AN1075", Severity.ERROR, "type name cannot be resolved",
            "cannot resolve type {name}"),

    /**
     * Reports a binary class name inferred without oracle confirmation.
     */
    ASSUMED_CLASS(
            "AN1076", Severity.WARNING, "class assumed without oracle confirmation",
            "{name} is not known to the class oracle; assuming the class {binary}"),

    /**
     * Reports a simple name matched by more than one on-demand import.
     */
    AMBIGUOUS_TYPE(
            "AN1077", Severity.ERROR, "simple type name is ambiguous",
            "{name} is ambiguous: it matches {candidates}"),

    /**
     * Reports a known class segment used with the wrong number of type arguments.
     */
    TYPE_ARGUMENT_COUNT(
            "AN1078", Severity.ERROR, "wrong number of type arguments",
            "{type} takes {expected}, but {found} given"),

    /**
     * Reports arguments attached to a type-variable name.
     */
    TYPE_VARIABLE_WITH_ARGUMENTS(
            "AN1079", Severity.ERROR, "type variable with type arguments",
            "type variable {name} cannot have type arguments"),

    /**
     * Reports member selection from a type-variable name.
     */
    QUALIFIED_TYPE_VARIABLE(
            "AN1080", Severity.ERROR, "qualified type variable",
            "type variable {name} cannot be qualified"),

    /**
     * Reports a member type absent from a known enclosing class.
     */
    NOT_A_MEMBER_TYPE(
            "AN1081", Severity.ERROR, "member type does not exist",
            "{name} is not a member type of {outer}"),

    /**
     * Reports a static member selected through a parameterized enclosing type.
     */
    STATIC_MEMBER_OF_PARAMETERIZED_TYPE(
            "AN1082", Severity.ERROR, "static member selected from a parameterized type",
            "static member type {name} cannot be selected from the parameterized type {outer}"),

    /**
     * Reports a repeated formal type-parameter name.
     */
    DUPLICATE_TYPE_PARAMETER(
            "AN1083", Severity.ERROR, "duplicate type parameter",
            "duplicate type parameter {name}"),

    /**
     * Reports formal type parameters whose erasures form a cycle.
     */
    CYCLIC_TYPE_PARAMETER_BOUNDS(
            "AN1084", Severity.ERROR, "cyclic type parameter bounds",
            "type parameter {name} has cyclic bounds"),

    /**
     * Reports a class bound after the first declared bound.
     */
    CLASS_BOUND_NOT_FIRST(
            "AN1085", Severity.ERROR, "class bound after the first bound",
            "{type} is a class and must be the first bound"),

    /**
     * Reports a first bound whose class-or-interface kind is unknown.
     */
    UNKNOWN_BOUND_KIND(
            "AN1086", Severity.WARNING, "bound kind unknown",
            "cannot tell whether {type} is an interface; the generic signature assumes a class"),

    /**
     * Reports a type-variable bound followed by another bound.
     */
    TYPE_VARIABLE_BOUND_WITH_OTHERS(
            "AN1087", Severity.ERROR, "type variable bound followed by more bounds",
            "a type variable bound cannot be followed by further bounds"),

    /**
     * Reports a primitive or array type as a formal type-parameter bound.
     */
    INVALID_BOUND(
            "AN1088", Severity.ERROR, "array or primitive type used as a bound",
            "{type} cannot be a type parameter bound"),

    /**
     * Reports type arguments attached to a segment interpreted as a package.
     */
    PACKAGE_WITH_TYPE_ARGUMENTS(
            "AN1089", Severity.ERROR, "type arguments on a package name",
            "{name} is a package and cannot have type arguments"),

    /**
     * Reports a constructor whose synthetic parameter shape cannot be determined.
     */
    UNKNOWN_CONSTRUCTOR_SHAPE(
            "AN1090", Severity.WARNING, "constructor shape unknown",
            "cannot tell whether {class} is an inner class; the descriptor has no outer instance parameter"),

    /**
     * Reports a local or anonymous constructor whose descriptor cannot be derived.
     */
    LOCAL_CLASS_CONSTRUCTOR(
            "AN1091", Severity.ERROR, "local or anonymous class constructor",
            "the constructor descriptor of the local or anonymous class {class} cannot be derived"),

    /**
     * Reports a source constructor name that differs from its declaring class.
     */
    CONSTRUCTOR_NAME_MISMATCH(
            "AN1092", Severity.WARNING, "constructor name differs from the class",
            "constructor name {name} does not match the declaring class {class}"),

    /**
     * Reports a primitive, array, or parameterized type in a throws clause.
     */
    NOT_THROWABLE(
            "AN1093", Severity.ERROR, "type cannot be thrown",
            "{type} cannot be thrown"),

    /**
     * Reports a receiver parameter outside the declaration shape accepted by the JVM signature compiler.
     */
    INVALID_RECEIVER_PARAMETER(
            "AN1094", Severity.ERROR, "invalid receiver parameter",
            "receiver parameter must be the first non-array parameter of a non-static method"),

    /**
     * Reports malformed or unsupported JVM method-signature text.
     */
    MALFORMED_SIGNATURE(
            "AN1096", Severity.ERROR, "malformed JVM signature",
            "malformed signature {signature}"),

    /**
     * Reports a primitive, array, type-variable, or wildcard-bearing direct supertype.
     */
    INVALID_SUPERTYPE(
            "AN1097", Severity.ERROR, "type cannot be a supertype",
            "{type} cannot be used as a supertype"),

    /**
     * Reports a class in an interface position or an interface in the superclass position.
     */
    SUPERTYPE_KIND_MISMATCH(
            "AN1098", Severity.ERROR, "supertype of the wrong kind",
            "{type} is {actual}, but {required} is required here"),

    /**
     * Reports two direct superinterfaces with the same erased descriptor.
     */
    DUPLICATE_SUPERINTERFACE(
            "AN1099", Severity.ERROR, "superinterface listed twice",
            "duplicate superinterface {type}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default severity used by diagnostic conversion.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by the producer
     * @throws NullPointerException if an argument is {@code null}
     */
    KitJvmsigCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's stable {@code AN} identifier
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the reserved framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the default severity of the declaring diagnostic.
     *
     * @return the declaring constant's configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by the declaring diagnostic.
     *
     * @return the non-null reusable template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the stable wire representation.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
