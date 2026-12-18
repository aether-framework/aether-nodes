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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Java declaration parsing, structural diagnostics, recovery, and bounded nesting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureParserTest {

    @Test
    @DisplayName("a complete method retains literal source ranges and names")
    void parsesMethodShape() {
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(
                source("void foo(String s, int[] a)"));
        final MethodSyntax method = Objects.requireNonNull(result.value());
        final ParamSyntax first = method.parameters().get(0);
        final ParamSyntax second = method.parameters().get(1);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(method.returnType()).isEqualTo(
                        new TypeSyntax.Primitive(PrimitiveType.VOID, 0, 4, 0)),
                () -> assertThat(method.name()).isEqualTo("foo"),
                () -> assertThat(method.nameStart()).isEqualTo(5),
                () -> assertThat(method.nameEnd()).isEqualTo(8),
                () -> assertThat(method.start()).isZero(),
                () -> assertThat(method.end()).isEqualTo(27),
                () -> assertThat(first.name()).isEqualTo("s"),
                () -> assertThat(first.type()).isEqualTo(new TypeSyntax.Named(
                        List.of(new SegmentSyntax("String", 9, 15, null, false)), 9, 15, 0)),
                () -> assertThat(second.name()).isEqualTo("a"),
                () -> assertThat(second.type()).isEqualTo(
                        new TypeSyntax.Primitive(PrimitiveType.INT, 19, 24, 1)),
                () -> assertThat(method.features()).extracting(FeatureUse::feature)
                        .containsExactly(SignatureFeature.METHOD_NAME,
                                SignatureFeature.PARAMETER_NAMES, SignatureFeature.PARAMETER_NAMES));
    }

    @Test
    @DisplayName("an empty method still returns a missing type value")
    void recoversEmptyMethod() {
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(source(""));
        final MethodSyntax method = Objects.requireNonNull(result.value());

        assertAll(
                () -> assertThat(method.returnType()).isEqualTo(new TypeSyntax.Missing(0, 0, 0)),
                () -> assertThat(method.name()).isNull(),
                () -> assertThat(method.parameters()).isEmpty(),
                () -> assertThat(codeIds(result)).contains("AN0200"),
                () -> assertThat(result.aborted()).isFalse());
    }

    @Test
    @DisplayName("a recovered malformed type parameter remains inside the method range")
    void enclosesMalformedReturnTypeRange() {
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(source("<T!"));
        final MethodSyntax method = Objects.requireNonNull(result.value());

        assertAll(
                () -> assertThat(method.start()).isZero(),
                () -> assertThat(method.end()).isEqualTo(3),
                () -> assertThat(method.returnType()).isEqualTo(new TypeSyntax.Missing(3, 3, 0)),
                () -> assertThat(method.returnType().start()).isBetween(method.start(), method.end()),
                () -> assertThat(method.returnType().end()).isBetween(method.returnType().start(), method.end()),
                () -> assertThat(result.aborted()).isFalse());
    }

    @Test
    @DisplayName("qualified generic arrays retain segment argument and dimension structure")
    void parsesNestedNamedType() {
        final String text = "java.util.Map.Entry<String, Integer>[][]";
        final ParseResult<TypeSyntax> result = SignatureParser.parseType(source(text));
        final TypeSyntax.Named type = (TypeSyntax.Named) Objects.requireNonNull(result.value());
        final SegmentSyntax entry = type.segments().getLast();

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(type.segments()).extracting(SegmentSyntax::name)
                        .containsExactly("java", "util", "Map", "Entry"),
                () -> assertThat(entry.arguments()).hasSize(2),
                () -> assertThat(type.start()).isZero(),
                () -> assertThat(type.end()).isEqualTo(text.length()),
                () -> assertThat(type.dimensions()).isEqualTo(2));
    }

    @Test
    @DisplayName("constructor field and class-header entry rules retain their distinct shapes")
    void parsesOtherEntryRules() {
        final ConstructorSyntax constructor = Objects.requireNonNull(SignatureParser.parseConstructor(
                source("public <T> Box(T value) throws Exception;")).value());
        final FieldSyntax field = Objects.requireNonNull(SignatureParser.parseField(
                source("private String value[];")).value());
        final ClassHeaderSyntax header = Objects.requireNonNull(SignatureParser.parseClassHeader(
                source("sealed class Box<T> extends Base implements A, B")).value());

        assertAll(
                () -> assertThat(constructor.modifiers()).containsExactly("public"),
                () -> assertThat(constructor.name()).isEqualTo("Box"),
                () -> assertThat(constructor.typeParameters()).extracting(TypeParamSyntax::name)
                        .containsExactly("T"),
                () -> assertThat(constructor.parameters()).extracting(ParamSyntax::name)
                        .containsExactly("value"),
                () -> assertThat(constructor.exceptions()).hasSize(1),
                () -> assertThat(field.modifiers()).containsExactly("private"),
                () -> assertThat(field.name()).isEqualTo("value"),
                () -> assertThat(field.trailingDimensions()).isEqualTo(1),
                () -> assertThat(header.modifiers()).containsExactly("sealed"),
                () -> assertThat(header.kind()).isEqualTo(ClassHeaderModel.Kind.CLASS),
                () -> assertThat(header.name()).isEqualTo("Box"),
                () -> assertThat(header.superclass()).isInstanceOf(TypeSyntax.Named.class),
                () -> assertThat(header.interfaces()).hasSize(2));
    }

    @Test
    @DisplayName("interface implements clauses remain trailing input while class clauses still parse")
    void rejectsInterfaceImplementsClause() {
        final ParseResult<ClassHeaderSyntax> invalid = SignatureParser.parseClassHeader(
                source("interface I implements Runnable"));
        final ParseResult<ClassHeaderSyntax> explicitClass = SignatureParser.parseClassHeader(
                source("class A implements B"));
        final ParseResult<ClassHeaderSyntax> implicitClass = SignatureParser.parseClassHeader(
                source("Box<T> implements X"));

        assertAll(
                () -> assertThat(codeSpans(invalid)).containsExactly("AN1071@12..31"),
                () -> assertThat(invalid.value()).isNotNull().satisfies(header ->
                        assertThat(header.interfaces()).isEmpty()),
                () -> assertThat(explicitClass.diagnostics()).isEmpty(),
                () -> assertThat(explicitClass.value()).isNotNull().satisfies(header ->
                        assertThat(header.interfaces()).hasSize(1)),
                () -> assertThat(implicitClass.diagnostics()).isEmpty(),
                () -> assertThat(implicitClass.value()).isNotNull().satisfies(header ->
                        assertThat(header.interfaces()).hasSize(1)));
    }

    @Test
    @DisplayName("void outside a plain method result reports AN1060 at the keyword")
    void reportsVoidPlacement() {
        final ParseResult<FieldSyntax> field = SignatureParser.parseField(source("void x"));
        final ParseResult<MethodSyntax> parameter = SignatureParser.parseMethod(source("void f(void x)"));
        final ParseResult<MethodSyntax> arrayResult = SignatureParser.parseMethod(source("void[] f()"));
        final ParseResult<TypeSyntax> argument = SignatureParser.parseType(source("List<void>"));

        assertAll(
                () -> assertThat(codeSpans(field)).containsExactly("AN1060@0..4"),
                () -> assertThat(codeSpans(parameter)).containsExactly("AN1060@7..11"),
                () -> assertThat(codeSpans(arrayResult)).containsExactly("AN1060@0..4"),
                () -> assertThat(codeSpans(argument)).containsExactly("AN1060@5..9"));
    }

    @Test
    @DisplayName("variable arity placement and brackets report once while array-before-ellipsis stays valid")
    void validatesVariableArityParameters() {
        final ParseResult<MethodSyntax> notLast = SignatureParser.parseMethod(
                source("void f(int... a, int b)"));
        final ParseResult<MethodSyntax> afterName = SignatureParser.parseMethod(
                source("void f(int... a[])"));
        final ParseResult<MethodSyntax> beforeName = SignatureParser.parseMethod(
                source("void f(int...[] a)"));
        final ParseResult<MethodSyntax> legal = SignatureParser.parseMethod(
                source("void f(int[]... a)"));

        assertAll(
                () -> assertThat(codeSpans(notLast)).containsExactly("AN1061@10..13"),
                () -> assertThat(codeSpans(afterName)).containsExactly("AN1062@15..17"),
                () -> assertThat(codeSpans(beforeName)).containsExactly("AN1062@13..15"),
                () -> assertThat(legal.diagnostics()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(legal.value()).parameters().getFirst().varargs()).isTrue());
    }

    @Test
    @DisplayName("primitive arguments diamond and misplaced wildcards retain values with structural diagnostics")
    void validatesTypeArgumentsAndWildcards() {
        final ParseResult<TypeSyntax> primitive = SignatureParser.parseType(source("List<int>"));
        final ParseResult<TypeSyntax> diamond = SignatureParser.parseType(source("List<>"));
        final ParseResult<TypeSyntax> truncated = SignatureParser.parseType(source("List<"));
        final ParseResult<TypeSyntax> wildcard = SignatureParser.parseType(source("? extends Number"));
        final SegmentSyntax diamondSegment = ((TypeSyntax.Named) Objects.requireNonNull(diamond.value()))
                .segments().getFirst();
        final SegmentSyntax truncatedSegment = ((TypeSyntax.Named) Objects.requireNonNull(truncated.value()))
                .segments().getFirst();

        assertAll(
                () -> assertThat(codeSpans(primitive)).containsExactly("AN1063@5..8"),
                () -> assertThat(codeSpans(diamond)).containsExactly("AN1064@4..6"),
                () -> assertThat(diamondSegment.arguments()).isEmpty(),
                () -> assertThat(diamondSegment.diamond()).isTrue(),
                () -> assertThat(codeIds(truncated)).doesNotContain("AN1064"),
                () -> assertThat(truncatedSegment.diamond()).isFalse(),
                () -> assertThat(codeSpans(wildcard)).containsExactly("AN1065@0..1"),
                () -> assertThat(wildcard.value()).isEqualTo(new TypeSyntax.Missing(0, 0, 0)));
    }

    @Test
    @DisplayName("keywords in every name representation report AN1066 and preserve their spelling")
    void reportsReservedNames() {
        final ParseResult<TypeSyntax> type = SignatureParser.parseType(source("java.lang.int"));
        final ParseResult<MethodSyntax> method = SignatureParser.parseMethod(source("void _()"));
        final ParseResult<MethodSyntax> contextual = SignatureParser.parseMethod(source("void non-sealed()"));
        final ParseResult<MethodSyntax> finallyMethod = SignatureParser.parseMethod(source("void finally()"));
        final TypeSyntax.Named named = (TypeSyntax.Named) Objects.requireNonNull(type.value());

        assertAll(
                () -> assertThat(codeSpans(type)).containsExactly("AN1066@10..13"),
                () -> assertThat(named.segments()).extracting(SegmentSyntax::name)
                        .containsExactly("java", "lang", "int"),
                () -> assertThat(codeSpans(method)).containsExactly("AN1066@5..6"),
                () -> assertThat(Objects.requireNonNull(method.value()).name()).isEqualTo("_"),
                () -> assertThat(codeSpans(contextual)).containsExactly("AN1066@5..15"),
                () -> assertThat(diagnosticMessages(contextual)).containsExactly(
                        "`non-sealed` cannot be used as a name"),
                () -> assertThat(Objects.requireNonNull(contextual.value()).name()).isEqualTo("non-sealed"),
                () -> assertThat(codeSpans(finallyMethod)).containsExactly("AN1066@5..12"),
                () -> assertThat(Objects.requireNonNull(finallyMethod.value()).name()).isEqualTo("finally"));
    }

    @Test
    @DisplayName("literal words in every name position report AN1066")
    void reportsLiteralWordsInEveryNamePosition() {
        final ParseResult<ClassHeaderSyntax> trueClass = SignatureParser.parseClassHeader(source("class true"));
        final ParseResult<ClassHeaderSyntax> falseClass = SignatureParser.parseClassHeader(source("class false"));
        final ParseResult<ClassHeaderSyntax> nullClass = SignatureParser.parseClassHeader(source("class null"));
        final ParseResult<MethodSyntax> trueTypeParameter = SignatureParser.parseMethod(source("<true> void f()"));
        final ParseResult<MethodSyntax> falseTypeParameter = SignatureParser.parseMethod(source("<false> void f()"));
        final ParseResult<MethodSyntax> nullTypeParameter = SignatureParser.parseMethod(source("<null> void f()"));
        final ParseResult<MethodSyntax> trueMethod = SignatureParser.parseMethod(source("void true()"));
        final ParseResult<MethodSyntax> falseMethod = SignatureParser.parseMethod(source("void false()"));
        final ParseResult<MethodSyntax> nullMethod = SignatureParser.parseMethod(source("void null()"));
        final ParseResult<MethodSyntax> trueParameter = SignatureParser.parseMethod(source("void f(String true)"));
        final ParseResult<MethodSyntax> falseParameter = SignatureParser.parseMethod(source("void f(String false)"));
        final ParseResult<MethodSyntax> nullParameter = SignatureParser.parseMethod(source("void f(String null)"));
        final ParseResult<TypeSyntax> trueSegment = SignatureParser.parseType(source("java.true.String"));
        final ParseResult<TypeSyntax> falseSegment = SignatureParser.parseType(source("java.false.String"));
        final ParseResult<TypeSyntax> nullSegment = SignatureParser.parseType(source("java.null.String"));
        final ParseResult<FieldSyntax> trueField = SignatureParser.parseField(source("int true"));
        final ParseResult<FieldSyntax> falseField = SignatureParser.parseField(source("int false"));
        final ParseResult<FieldSyntax> nullField = SignatureParser.parseField(source("int null"));
        final ParseResult<ConstructorSyntax> trueConstructor = SignatureParser.parseConstructor(source("true()"));
        final ParseResult<ConstructorSyntax> falseConstructor = SignatureParser.parseConstructor(source("false()"));
        final ParseResult<ConstructorSyntax> nullConstructor = SignatureParser.parseConstructor(source("null()"));
        final ParseResult<MethodSyntax> trueAnnotation = SignatureParser.parseMethod(source("@true void f()"));
        final ParseResult<MethodSyntax> falseAnnotation = SignatureParser.parseMethod(source("@false void f()"));
        final ParseResult<MethodSyntax> nullAnnotation = SignatureParser.parseMethod(source("@null void f()"));

        assertAll(
                () -> assertThat(codeSpans(trueClass)).containsExactly("AN1066@6..10"),
                () -> assertThat(codeSpans(falseClass)).containsExactly("AN1066@6..11"),
                () -> assertThat(codeSpans(nullClass)).containsExactly("AN1066@6..10"),
                () -> assertThat(codeSpans(trueTypeParameter)).containsExactly("AN1066@1..5"),
                () -> assertThat(codeSpans(falseTypeParameter)).containsExactly("AN1066@1..6"),
                () -> assertThat(codeSpans(nullTypeParameter)).containsExactly("AN1066@1..5"),
                () -> assertThat(codeSpans(trueMethod)).containsExactly("AN1066@5..9"),
                () -> assertThat(codeSpans(falseMethod)).containsExactly("AN1066@5..10"),
                () -> assertThat(codeSpans(nullMethod)).containsExactly("AN1066@5..9"),
                () -> assertThat(codeSpans(trueParameter)).containsExactly("AN1066@14..18"),
                () -> assertThat(codeSpans(falseParameter)).containsExactly("AN1066@14..19"),
                () -> assertThat(codeSpans(nullParameter)).containsExactly("AN1066@14..18"),
                () -> assertThat(codeSpans(trueSegment)).containsExactly("AN1066@5..9"),
                () -> assertThat(codeSpans(falseSegment)).containsExactly("AN1066@5..10"),
                () -> assertThat(codeSpans(nullSegment)).containsExactly("AN1066@5..9"),
                () -> assertThat(codeSpans(trueField)).containsExactly("AN1066@4..8"),
                () -> assertThat(codeSpans(falseField)).containsExactly("AN1066@4..9"),
                () -> assertThat(codeSpans(nullField)).containsExactly("AN1066@4..8"),
                () -> assertThat(codeSpans(trueConstructor)).containsExactly("AN1066@0..4"),
                () -> assertThat(codeSpans(falseConstructor)).containsExactly("AN1066@0..5"),
                () -> assertThat(codeSpans(nullConstructor)).containsExactly("AN1066@0..4"),
                () -> assertThat(codeSpans(trueAnnotation)).containsExactly("AN1066@1..5"),
                () -> assertThat(codeSpans(falseAnnotation)).containsExactly("AN1066@1..6"),
                () -> assertThat(codeSpans(nullAnnotation)).containsExactly("AN1066@1..5"),
                () -> assertThat(diagnosticMessages(trueMethod)).containsExactly(
                        "`true` cannot be used as a name"));
    }

    @Test
    @DisplayName("literal words inside annotation argument groups are skipped")
    void skipsLiteralWordsInsideAnnotationArguments() {
        final ParseResult<MethodSyntax> trueArgument = SignatureParser.parseMethod(
                source("@Deprecated(forRemoval = true) void f()"));
        final ParseResult<MethodSyntax> falseArgument = SignatureParser.parseMethod(
                source("@A(value = false) void f()"));
        final ParseResult<MethodSyntax> nullArgument = SignatureParser.parseMethod(
                source("@A(value = null) void f()"));

        assertAll(
                () -> assertThat(trueArgument.diagnostics()).isEmpty(),
                () -> assertThat(falseArgument.diagnostics()).isEmpty(),
                () -> assertThat(nullArgument.diagnostics()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(trueArgument.value()).name()).isEqualTo("f"),
                () -> assertThat(Objects.requireNonNull(falseArgument.value()).name()).isEqualTo("f"),
                () -> assertThat(Objects.requireNonNull(nullArgument.value()).name()).isEqualTo("f"));
    }

    @Test
    @DisplayName("array rank accepts 255 and reports the first excess pair at 256")
    void enforcesArrayRank() {
        final ParseResult<TypeSyntax> atLimit = SignatureParser.parseType(source("int" + "[]".repeat(255)));
        final ParseResult<TypeSyntax> overLimit = SignatureParser.parseType(source("int" + "[]".repeat(256)));
        final ParseResult<TypeSyntax> farOverLimit = SignatureParser.parseType(source("int" + "[]".repeat(300)));
        final TypeSyntax.Primitive atLimitType = (TypeSyntax.Primitive) Objects.requireNonNull(atLimit.value());
        final TypeSyntax.Primitive overLimitType = (TypeSyntax.Primitive) Objects.requireNonNull(overLimit.value());

        assertAll(
                () -> assertThat(atLimit.diagnostics()).isEmpty(),
                () -> assertThat(atLimitType.dimensions()).isEqualTo(255),
                () -> assertThat(codeSpans(overLimit)).containsExactly("AN1069@513..515"),
                () -> assertThat(overLimitType.dimensions()).isEqualTo(255),
                () -> assertThat(diagnosticMessages(farOverLimit)).containsExactly(
                        "array type has 300 dimensions, but at most 255 are allowed"));
    }

    @Test
    @DisplayName("combined direct trailing and variable-arity dimensions report AN1069 only once")
    void enforcesCombinedArrayRank() {
        final String text = "void f(int" + "[]".repeat(255) + "... a)";
        final String splitText = "void f(int..." + "[]".repeat(255) + " a" + "[]".repeat(255) + ")";
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(source(text));
        final ParseResult<MethodSyntax> splitResult = SignatureParser.parseMethod(source(splitText));

        assertAll(
                () -> assertThat(codeIds(result)).containsExactly("AN1069"),
                () -> assertThat(diagnosticMessages(splitResult)).contains(
                        "array type has 511 dimensions, but at most 255 are allowed"));
    }

    @Test
    @DisplayName("one optional semicolon is accepted and later significant input reports AN1071")
    void reportsTrailingInput() {
        final ParseResult<MethodSyntax> one = SignatureParser.parseMethod(source("void f();"));
        final ParseResult<MethodSyntax> two = SignatureParser.parseMethod(source("void f();;"));
        final ParseResult<MethodSyntax> body = SignatureParser.parseMethod(source("void f() {"));

        assertAll(
                () -> assertThat(one.diagnostics()).isEmpty(),
                () -> assertThat(codeSpans(two)).containsExactly("AN1071@9..10"),
                () -> assertThat(codeSpans(body)).containsExactly("AN1071@9..10"));
    }

    @Test
    @DisplayName("plain and qualified receiver parameters retain their prescribed name sentinels")
    void parsesReceiverParameters() {
        final MethodSyntax plainMethod = Objects.requireNonNull(SignatureParser.parseMethod(
                source("void m(Foo this, int x)")).value());
        final MethodSyntax qualifiedMethod = Objects.requireNonNull(SignatureParser.parseMethod(
                source("void m(Outer.this)")).value());
        final ParamSyntax plain = plainMethod.parameters().getFirst();
        final ParamSyntax qualified = qualifiedMethod.parameters().getFirst();

        assertAll(
                () -> assertThat(plain.receiver()).isTrue(),
                () -> assertThat(plain.name()).isNull(),
                () -> assertThat(plain.nameStart()).isEqualTo(-1),
                () -> assertThat(plain.nameEnd()).isEqualTo(-1),
                () -> assertThat(qualified.receiver()).isTrue(),
                () -> assertThat(qualified.name()).isEqualTo("Outer"),
                () -> assertThat(qualified.nameStart()).isEqualTo(7),
                () -> assertThat(qualified.nameEnd()).isEqualTo(12),
                () -> assertThat(((TypeSyntax.Named) qualified.type()).segments())
                        .extracting(SegmentSyntax::name).containsExactly("Outer"));
    }

    @Test
    @DisplayName("modifiers annotations names brackets receivers and throws uses are source ordered")
    void ordersFeatureUses() {
        final String text = "@A public <T> void f(final T t[]) throws E";
        final MethodSyntax method = Objects.requireNonNull(SignatureParser.parseMethod(source(text)).value());

        assertAll(
                () -> assertThat(method.modifiers()).containsExactly("public"),
                () -> assertThat(method.features()).extracting(FeatureUse::feature).containsExactly(
                        SignatureFeature.ANNOTATIONS,
                        SignatureFeature.MODIFIERS,
                        SignatureFeature.METHOD_NAME,
                        SignatureFeature.MODIFIERS,
                        SignatureFeature.PARAMETER_NAMES,
                        SignatureFeature.C_STYLE_ARRAYS,
                        SignatureFeature.THROWS),
                () -> assertThat(method.features()).extracting(FeatureUse::start).isSorted());
    }

    @Test
    @DisplayName("annotations in segment dimension and variable-arity positions are accepted")
    void acceptsJavaAnnotationPositions() {
        final ParseResult<FieldSyntax> dimension = SignatureParser.parseField(
                source("String @NonNull [] a"));
        final ParseResult<FieldSyntax> segment = SignatureParser.parseField(
                source("java.util.@NonNull List<String> l"));
        final ParseResult<MethodSyntax> varargs = SignatureParser.parseMethod(
                source("void f(String @A ... xs)"));

        assertAll(
                () -> assertThat(dimension.diagnostics()).isEmpty(),
                () -> assertThat(segment.diagnostics()).isEmpty(),
                () -> assertThat(varargs.diagnostics()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(varargs.value()).parameters().getFirst().varargs()).isTrue());
    }

    @Test
    @DisplayName("sealed is a modifier only for class headers")
    void limitsSealedModifierContext() {
        final ClassHeaderSyntax header = Objects.requireNonNull(SignatureParser.parseClassHeader(
                source("sealed class Foo")).value());
        final FieldSyntax field = Objects.requireNonNull(SignatureParser.parseField(
                source("sealed foo")).value());

        assertAll(
                () -> assertThat(header.modifiers()).containsExactly("sealed"),
                () -> assertThat(field.modifiers()).isEmpty(),
                () -> assertThat(((TypeSyntax.Named) field.type()).segments().getFirst().name())
                        .isEqualTo("sealed"),
                () -> assertThat(field.name()).isEqualTo("foo"));
    }

    @Test
    @DisplayName("the 129th nested type-argument group reports AN0202 once and yields a missing type")
    void boundsGenericNesting() {
        final String text = "List<".repeat(129) + "String" + ">".repeat(129);
        final ParseResult<TypeSyntax> result = SignatureParser.parseType(source(text));

        assertAll(
                () -> assertThat(codeIds(result)).containsExactly("AN0202"),
                () -> assertThat(result.value()).isInstanceOf(TypeSyntax.Missing.class),
                () -> assertThat(result.aborted()).isFalse());
    }

    @Test
    @DisplayName("a truncated nested type-argument sequence retains a non-aborted syntax value")
    void recoversTruncatedNestedTypeArguments() {
        final String text = "List<".repeat(26) + "String";
        final String overflowText = "List<".repeat(129) + "String";
        final ParseResult<TypeSyntax> result = SignatureParser.parseType(source(text));
        final ParseResult<TypeSyntax> overflowResult = SignatureParser.parseType(source(overflowText));

        assertAll(
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.aborted()).isFalse(),
                () -> assertThat(codeIds(result)).doesNotContain("AN0293"),
                () -> assertThat(overflowResult.value()).isNotNull(),
                () -> assertThat(overflowResult.aborted()).isFalse(),
                () -> assertThat(codeIds(overflowResult)).contains("AN0202"),
                () -> assertThat(codeIds(overflowResult)).doesNotContain("AN0293"));
    }

    @Test
    @DisplayName("more than fifty non-final variable-arity parameters retain a non-aborted syntax value")
    void recoversManyNonFinalVariableArityParameters() {
        final List<String> parameters = new ArrayList<>();
        for (int index = 0; index < 52; index++) {
            parameters.add("int... a" + index);
        }
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(
                source("void f(" + String.join(", ", parameters) + ")"));

        assertAll(
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.aborted()).isFalse(),
                () -> assertThat(codeIds(result)).containsOnly("AN1061"),
                () -> assertThat(result.diagnostics()).hasSize(51));
    }

    @Test
    @DisplayName("a surplus angle bracket terminates recovery and becomes trailing input")
    void terminatesAtSurplusCloser() {
        final ParseResult<TypeSyntax> result = SignatureParser.parseType(source("Map<String>>"));

        assertAll(
                () -> assertThat(codeIds(result)).containsExactly("AN1071"),
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.aborted()).isFalse());
    }

    @Test
    @DisplayName("structural diagnostics occur once per source occurrence in source order")
    void ordersStructuralDiagnostics() {
        final ParseResult<TypeSyntax> arguments = SignatureParser.parseType(source("List<int, int>"));
        final ParseResult<MethodSyntax> parameters = SignatureParser.parseMethod(
                source("void f(void a, int... b, int c)"));
        final ParseResult<MethodSyntax> earlierVarargs = SignatureParser.parseMethod(
                source("void f(int... a, void b)"));

        assertAll(
                () -> assertThat(codeIds(arguments)).containsExactly("AN1063", "AN1063"),
                () -> assertThat(codeIds(parameters)).containsExactly("AN1060", "AN1061"),
                () -> assertThat(codeSpans(earlierVarargs)).containsExactly("AN1061@10..13", "AN1060@17..21"));
    }

    @Test
    @DisplayName("nested child ranges remain enclosed by their declaration ranges")
    void enclosesNestedRanges() {
        final String text = "<T extends Comparable<? super T>> void sort(List<T> list, String... rest) throws E";
        final MethodSyntax method = Objects.requireNonNull(SignatureParser.parseMethod(source(text)).value());
        final List<int[]> ranges = new ArrayList<>();
        ranges.add(new int[]{method.returnType().start(), method.returnType().end()});
        for (final TypeParamSyntax parameter : method.typeParameters()) {
            ranges.add(new int[]{parameter.start(), parameter.end()});
            for (final TypeSyntax bound : parameter.bounds()) {
                ranges.add(new int[]{bound.start(), bound.end()});
            }
        }
        for (final ParamSyntax parameter : method.parameters()) {
            ranges.add(new int[]{parameter.start(), parameter.end()});
            ranges.add(new int[]{parameter.type().start(), parameter.type().end()});
        }
        for (final TypeSyntax exception : method.exceptions()) {
            ranges.add(new int[]{exception.start(), exception.end()});
        }

        for (final int[] range : ranges) {
            assertThat(range[0]).isBetween(method.start(), method.end());
            assertThat(range[1]).isBetween(range[0], method.end());
        }
    }

    @Test
    @DisplayName("type-only parsing exposes sorted feature occurrences on the grammar instance")
    void exposesTypeOnlyFeatureUses() {
        final TokenBuffer tokens = SignatureLexer.tokenize(source("@A List<@B String>"));
        final Parser parser = Parser.create(tokens, SignatureParser.options(), Diagnostics.create());
        final SignatureParser grammar = new SignatureParser(parser);

        assertThat(grammar.featureUses()).isEmpty();
        grammar.typeOnly();

        assertThat(grammar.featureUses()).containsExactly(
                new FeatureUse(SignatureFeature.ANNOTATIONS, 0, 2),
                new FeatureUse(SignatureFeature.ANNOTATIONS, 8, 10));
        assertThat(grammar.featureUses()).isUnmodifiable();
    }

    @Test
    @DisplayName("convenience methods share a nesting option and reject null text")
    void exposesOptionsAndRejectsNull() {
        assertAll(
                () -> assertThat(SignatureParser.options().maxNesting()).isEqualTo(128),
                () -> assertThat(SignatureParser.options()).isSameAs(SignatureParser.options()),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureParser.parseMethod(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureParser.parseConstructor(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureParser.parseField(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureParser.parseType(null))
                        .withMessageContaining("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureParser.parseClassHeader(null))
                        .withMessageContaining("text"));
    }

    @Test
    @DisplayName("the parser constructor rejects null and a foreign kind registry")
    void validatesParserBinding() {
        assertThatNullPointerException().isThrownBy(() -> new SignatureParser(null))
                .withMessageContaining("parser");

        final EnumKinds<SignatureKind> foreignKinds = KindRegistry.create()
                .register("foreign", SignatureKind.class);
        final Lexer foreignLexer = Lexer.of(foreignKinds, context -> {
            context.advanceCodePoint();
            return SignatureKind.IDENT;
        });
        final TokenBuffer tokens = Tokenizer.tokenize(source(""), foreignKinds.vocabulary(), foreignLexer);
        final Parser parser = Parser.create(tokens, ParseOptions.defaults(), Diagnostics.create());

        assertThatIllegalArgumentException().isThrownBy(() -> new SignatureParser(parser))
                .withMessageContaining("foreign registry");
    }

    /**
     * Creates named immutable signature text.
     *
     * @param text the fixture contents
     * @return a new source text
     */
    @NotNull
    private static SourceText source(@NotNull final String text) {
        return SourceText.of("<signature>", text);
    }

    /**
     * Extracts submitted diagnostic identifiers in order.
     *
     * @param result the parse result to inspect
     * @return a new mutable list of non-null code ids
     */
    @NotNull
    private static List<String> codeIds(@NotNull final ParseResult<?> result) {
        final List<String> ids = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            ids.add(Objects.requireNonNull(diagnostic.code(), "diagnostic code").id());
        }
        return ids;
    }

    /**
     * Extracts rendered diagnostic messages in submission order.
     *
     * @param result the parse result to inspect
     * @return a new mutable list of rendered messages
     */
    @NotNull
    private static List<String> diagnosticMessages(@NotNull final ParseResult<?> result) {
        final List<String> messages = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            messages.add(diagnostic.message().toPlainString());
        }
        return messages;
    }

    /**
     * Extracts submitted diagnostic identifiers and primary ranges in order.
     *
     * @param result the parse result to inspect
     * @return a new mutable list in {@code CODE@start..end} form
     */
    @NotNull
    private static List<String> codeSpans(@NotNull final ParseResult<?> result) {
        final List<String> spans = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            final Span span = diagnostic.labels().getFirst().span();
            spans.add(Objects.requireNonNull(diagnostic.code(), "diagnostic code").id()
                    + "@" + span.start() + ".." + span.end());
        }
        return spans;
    }
}
