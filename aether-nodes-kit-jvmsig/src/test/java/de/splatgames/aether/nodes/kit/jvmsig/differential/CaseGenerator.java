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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Generates a deterministic mix of javac declarations and equivalent resolved models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseGenerator {

    /**
     * Default reproducible random seed.
     */
    static final long DEFAULT_SEED = 0x5EED_4A31L;

    /**
     * System property that overrides the default seed.
     */
    @NotNull
    private static final String SEED_PROPERTY = "aether.jvmsig.seed";

    /**
     * Prevents instantiation of the generator.
     */
    private CaseGenerator() {
    }

    /**
     * Returns the configured seed or the fixed default.
     *
     * @return the deterministic generator seed
     * @throws IllegalArgumentException if the configured property is not a signed or decoded long
     */
    @Contract(pure = true)
    static long seed() {
        final String configured = System.getProperty(SEED_PROPERTY);
        return configured == null ? DEFAULT_SEED : Long.decode(configured);
    }

    /**
     * Generates the requested number of cases with the fixed distribution used by the differential test.
     *
     * @param count the number of declarations to produce
     * @param seed the random seed
     * @return cases ordered by their stable index
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    static List<Case> generate(final int count, final long seed) {
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        final SplittableRandom random = new SplittableRandom(seed);
        final List<Case> cases = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int bucket = index % 20;
            if (bucket < 12) {
                cases.add(methodCase(index, random));
            } else if (bucket == 12) {
                cases.add(plainConstructorCase(index, random));
            } else if (bucket == 13) {
                cases.add(innerConstructorCase(index, random));
            } else if (bucket == 14) {
                cases.add(enumConstructorCase(index, random));
            } else if (bucket < 18) {
                cases.add(fieldCase(index, random));
            } else {
                cases.add(headerCase(index, random));
            }
        }
        return List.copyOf(cases);
    }

    /**
     * Builds one random host method declaration and its equivalent resolved model.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated host method case
     */
    @NotNull
    private static Case methodCase(final int index, @NotNull final SplittableRandom random) {
        final String name = "m" + index;
        final List<TypeParameter> typeParameters = new ArrayList<>();
        final List<TypeVariable> typeVariables = new ArrayList<>();
        final StringBuilder formalSource = new StringBuilder();
        final int formalCount = random.nextInt(4);
        final boolean thrownVariable = formalCount > 0 && random.nextInt(5) == 0;
        final boolean classThrownVariable = !thrownVariable && random.nextInt(5) == 0;
        for (int formalIndex = 0; formalIndex < formalCount; formalIndex++) {
            final String formalName = "T" + formalIndex;
            final TypeParameter formal;
            final TypeVariable variable;
            final String source;
            if (formalIndex > 0 && random.nextBoolean()) {
                final TypeVariable earlier = typeVariables.get(random.nextInt(formalIndex));
                formal = new TypeParameter(formalName, earlier, List.of());
                variable = new TypeVariable(formalName, earlier.erasure());
                source = formalName + " extends " + earlier.name();
            } else if (formalIndex == 0 && thrownVariable) {
                formal = new TypeParameter(formalName, classType(ConstantDescs.CD_Exception), List.of());
                variable = new TypeVariable(formalName, ConstantDescs.CD_Exception);
                source = formalName + " extends Exception";
            } else {
                final int boundKind = random.nextInt(6);
                if (boundKind == 0) {
                    formal = TypeParameter.unbounded(formalName);
                    variable = new TypeVariable(formalName, ConstantDescs.CD_Object);
                    source = formalName;
                } else if (boundKind == 1) {
                    final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
                    variable = new TypeVariable(formalName, comparable);
                    formal = new TypeParameter(
                            formalName,
                            null,
                            List.of(ClassType.parameterized(comparable, TypeArgument.exact(variable))));
                    source = formalName + " extends Comparable<" + formalName + ">";
                } else if (boundKind == 2) {
                    final int exceptionBound = random.nextInt(4);
                    final ClassDesc bound = switch (exceptionBound) {
                        case 0 -> ConstantDescs.CD_Number;
                        case 1 -> ConstantDescs.CD_Exception;
                        case 2 -> ClassDesc.of("java.io.IOException");
                        default -> ClassDesc.of("java.lang.RuntimeException");
                    };
                    final String boundSource = switch (exceptionBound) {
                        case 0 -> "Number";
                        case 1 -> "Exception";
                        case 2 -> "java.io.IOException";
                        default -> "RuntimeException";
                    };
                    formal = new TypeParameter(formalName, classType(bound), List.of());
                    variable = new TypeVariable(formalName, bound);
                    source = formalName + " extends " + boundSource;
                } else if (boundKind == 3) {
                    formal = new TypeParameter(
                            formalName,
                            classType(ConstantDescs.CD_Number),
                            List.of(classType(ClassDesc.of("java.lang.Runnable"))));
                    variable = new TypeVariable(formalName, ConstantDescs.CD_Number);
                    source = formalName + " extends Number & Runnable";
                } else if (boundKind == 4) {
                    formal = new TypeParameter(
                            formalName,
                            classType(ConstantDescs.CD_Object),
                            List.of(classType(ClassDesc.of("java.lang.Runnable"))));
                    variable = new TypeVariable(formalName, ConstantDescs.CD_Object);
                    source = formalName + " extends Object & Runnable";
                } else {
                    formal = new TypeParameter(
                            formalName,
                            null,
                            List.of(classType(ClassDesc.of("java.lang.Runnable")),
                                    classType(ClassDesc.of("java.io.Serializable"))));
                    variable = new TypeVariable(formalName, ClassDesc.of("java.lang.Runnable"));
                    source = formalName + " extends Runnable & java.io.Serializable";
                }
            }
            typeParameters.add(formal);
            typeVariables.add(variable);
            if (!formalSource.isEmpty()) {
                formalSource.append(", ");
            }
            formalSource.append(source);
        }
        final SourceType returnType = random.nextInt(5) == 0
                ? new SourceType(PrimitiveType.VOID, "void")
                : randomType(random, typeVariables);
        final int parameterCount = random.nextInt(7);
        final List<SourceType> parameters = new ArrayList<>(parameterCount);
        for (int parameterIndex = 0; parameterIndex < parameterCount; parameterIndex++) {
            parameters.add(randomType(random, typeVariables));
        }
        final boolean varargs = !parameters.isEmpty() && random.nextInt(5) == 0;
        if (varargs) {
            final int last = parameters.size() - 1;
            final SourceType component = randomReferenceType(random, typeVariables);
            parameters.set(last, new SourceType(ArrayType.of(component.type(), 1), component.source() + "[]"));
        }
        final MethodModel.Builder builder = MethodModel.builder(returnType.type()).name(name);
        for (final TypeParameter typeParameter : typeParameters) {
            builder.typeParameter(typeParameter);
        }
        for (int parameterIndex = 0; parameterIndex < parameters.size(); parameterIndex++) {
            builder.parameter(parameters.get(parameterIndex).type(), "p" + parameterIndex);
        }
        if (varargs) {
            builder.varargs(true);
        }
        final List<String> exceptionSource = new ArrayList<>();
        if (thrownVariable) {
            builder.exception(typeVariables.getFirst());
            exceptionSource.add(typeVariables.getFirst().name());
        }
        if (classThrownVariable) {
            builder.exception(new TypeVariable("H2", ConstantDescs.CD_Exception));
            exceptionSource.add("H2");
        }
        final int exceptionCount = random.nextInt(4 - exceptionSource.size());
        for (int exceptionIndex = 0; exceptionIndex < exceptionCount; exceptionIndex++) {
            final boolean io = random.nextBoolean();
            final ClassDesc exception = io
                    ? ClassDesc.of("java.io.IOException")
                    : ClassDesc.of("java.lang.RuntimeException");
            builder.exception(classType(exception));
            exceptionSource.add(io ? "java.io.IOException" : "RuntimeException");
        }
        final MethodModel model = builder.build();
        final StringBuilder declaration = new StringBuilder("public abstract ");
        if (!formalSource.isEmpty()) {
            declaration.append('<').append(formalSource).append("> ");
        }
        declaration.append(returnType.source()).append(' ').append(name).append('(');
        for (int parameterIndex = 0; parameterIndex < parameters.size(); parameterIndex++) {
            if (parameterIndex > 0) {
                declaration.append(", ");
            }
            final SourceType parameter = parameters.get(parameterIndex);
            final String parameterSource = varargs && parameterIndex == parameters.size() - 1
                    ? parameter.source().substring(0, parameter.source().length() - 2) + "..."
                    : parameter.source();
            declaration.append(parameterSource).append(" p").append(parameterIndex);
        }
        declaration.append(')');
        if (!exceptionSource.isEmpty()) {
            declaration.append(" throws ").append(String.join(", ", exceptionSource));
        }
        declaration.append(';');
        final String signature = declaration.toString();
        return new Case(Kind.METHOD, "gen.Host", name, model, signature, true,
                new TextForm(TextEntry.METHOD, signature, "gen/Host",
                        List.of("<H0, H1 extends Number, H2 extends Exception>")));
    }

    /**
     * Produces a random type that is legal in a method return or parameter position.
     *
     * @param random the deterministic source of choices
     * @param typeVariables method-local variables available to the declaration
     * @return an equivalent model and Java source spelling
     */
    @NotNull
    private static SourceType randomType(@NotNull final SplittableRandom random,
            @NotNull final List<TypeVariable> typeVariables) {
        final int kind = random.nextInt(6);
        if (kind == 0) {
            return switch (random.nextInt(3)) {
                case 0 -> new SourceType(PrimitiveType.INT, "int");
                case 1 -> new SourceType(PrimitiveType.LONG, "long");
                default -> new SourceType(PrimitiveType.BOOLEAN, "boolean");
            };
        }
        if (kind == 1) {
            return randomReferenceType(random, typeVariables);
        }
        if (kind == 2) {
            final SourceType component = randomReferenceType(random, typeVariables);
            final int dimensions = random.nextInt(1, 4);
            return new SourceType(
                    ArrayType.of(component.type(), dimensions), component.source() + "[]".repeat(dimensions));
        }
        if (kind == 3) {
            final SourceType bound = randomReferenceType(random, typeVariables);
            return listOf(TypeArgument.extendsBound(bound.type()), "? extends " + bound.source());
        }
        if (kind == 4) {
            final SourceType bound = randomReferenceType(random, typeVariables);
            return listOf(TypeArgument.superBound(bound.type()), "? super " + bound.source());
        }
        final SourceType innerArgument = randomReferenceType(random, typeVariables);
        final SourceType inner = listOf(TypeArgument.exact(innerArgument.type()), innerArgument.source());
        return listOf(TypeArgument.exact(inner.type()), inner.source());
    }

    /**
     * Produces a non-primitive type that can be used as a generic argument or array component.
     *
     * @param random the deterministic source of choices
     * @param typeVariables method-local variables available to the declaration
     * @return an equivalent reference-type model and Java source spelling
     */
    @NotNull
    private static SourceType randomReferenceType(@NotNull final SplittableRandom random,
            @NotNull final List<TypeVariable> typeVariables) {
        final int kind = random.nextInt(7);
        if (kind == 0 && !typeVariables.isEmpty()) {
            final TypeVariable variable = typeVariables.get(random.nextInt(typeVariables.size()));
            return new SourceType(variable, variable.name());
        }
        if (kind == 1 && !typeVariables.isEmpty()) {
            final TypeVariable hostVariable = typeVariables.getFirst();
            return new SourceType(hostVariable, hostVariable.name());
        }
        if (kind == 2) {
            final TypeCatalogue.Entry entry = TypeCatalogue.require("java.util.Map.Entry");
            final ClassType type = ClassType.parameterized(
                    ClassDesc.of("java.util.Map$Entry"),
                    TypeArgument.exact(classType(ConstantDescs.CD_String)),
                    TypeArgument.exact(classType(ConstantDescs.CD_Integer)));
            return new SourceType(type, entry.sourceName() + "<String, Integer>");
        }
        if (kind == 3) {
            final SourceType outerArgument = randomSimpleReferenceType(random, typeVariables);
            final SourceType memberArgument = randomSimpleReferenceType(random, typeVariables);
            final ClassType outer = ClassType.parameterized(
                    ClassDesc.of("gen.Outer"), TypeArgument.exact(outerArgument.type()));
            final ClassType member = ClassType.member(outer, "In", TypeArgument.exact(memberArgument.type()));
            return new SourceType(member, "Outer<" + outerArgument.source() + ">.In<" + memberArgument.source() + ">");
        }
        if (kind == 4) {
            return new SourceType(ClassType.of(ClassDesc.of("gen.Outer$In")), "Outer.In");
        }
        if (kind == 5) {
            final SourceType argument = randomSimpleReferenceType(random, typeVariables);
            final ClassType staticMember = ClassType.parameterized(
                    ClassDesc.of("gen.Outer$Nest"), TypeArgument.exact(argument.type()));
            return new SourceType(staticMember, "Outer.Nest<" + argument.source() + ">");
        }
        return randomSimpleReferenceType(random, typeVariables);
    }

    /**
     * Produces one raw or parameterized list model with its source spelling.
     *
     * @param argument the model type argument
     * @param argumentSource the Java source spelling of the argument
     * @return the parameterized list type
     */
    @NotNull
    private static SourceType listOf(@NotNull final TypeArgument argument, @NotNull final String argumentSource) {
        return new SourceType(
                ClassType.parameterized(ConstantDescs.CD_List, argument), "java.util.List<" + argumentSource + ">");
    }

    /**
     * Produces a shallow reference type for an argument position.
     *
     * @param random the deterministic source of choices
     * @param typeVariables method-local variables available to the declaration
     * @return a non-primitive model and Java source spelling
     */
    @NotNull
    private static SourceType randomSimpleReferenceType(@NotNull final SplittableRandom random,
            @NotNull final List<TypeVariable> typeVariables) {
        if (!typeVariables.isEmpty() && random.nextBoolean()) {
            final TypeVariable variable = typeVariables.get(random.nextInt(typeVariables.size()));
            return new SourceType(variable, variable.name());
        }
        final int kinds = typeVariables.isEmpty() ? 3 : 4;
        return switch (random.nextInt(kinds)) {
            case 0 -> new SourceType(classType(ConstantDescs.CD_String), "String");
            case 1 -> new SourceType(classType(ConstantDescs.CD_Integer), "Integer");
            case 2 -> new SourceType(classType(ConstantDescs.CD_Number), "Number");
            default -> {
                final TypeVariable variable = typeVariables.getFirst();
                yield new SourceType(variable, variable.name());
            }
        };
    }

    /**
     * Carries a resolved type with the independently rendered Java spelling used for javac.
     *
     * @param type the resolved model type
     * @param source the Java source spelling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SourceType(@NotNull JvmType type, @NotNull String source) {
    }

    /**
     * Generates a plain constructor with random generic, wildcard, array, and exception forms.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated standalone class case
     */
    @NotNull
    private static Case plainConstructorCase(final int index, @NotNull final SplittableRandom random) {
        final String simpleName = "P" + index;
        final TypeVariable h0 = new TypeVariable("H0", ConstantDescs.CD_Object);
        final TypeVariable h1 = new TypeVariable("H1", ConstantDescs.CD_Number);
        final List<SourceType> parameters = randomParameters(random, List.of(h0, h1));
        final boolean varargs = random.nextInt(4) == 0;
        final MethodModel.Builder builder = MethodModel.builder(PrimitiveType.VOID)
                .name(simpleName)
                .constructor(ConstructorShape.PLAIN, null);
        final boolean genericConstructor = random.nextBoolean();
        if (genericConstructor) {
            final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
            builder.typeParameter(TypeParameter.unbounded("T"));
            parameters.add(new SourceType(t, "T"));
        }
        makeLastParameterVarargs(random, parameters, varargs, List.of(h0, h1));
        addParameters(builder, parameters);
        if (varargs) {
            builder.varargs(true);
        }
        final boolean throwsIo = random.nextBoolean();
        if (throwsIo) {
            builder.exception(classType(ClassDesc.of("java.io.IOException")));
        }
        final String constructorSource = parameterSource(parameters, varargs);
        final String genericPrefix = genericConstructor ? "<T> " : "";
        final String throwsSource = throwsIo ? " throws java.io.IOException" : "";
        final String signature = genericPrefix + simpleName + "(" + constructorSource + ")" + throwsSource;
        return new Case(
                Kind.METHOD,
                "gen." + simpleName,
                "<init>",
                builder.build(),
                "class " + simpleName + "<H0, H1 extends Number> { " + signature + " {} }",
                false,
                new TextForm(TextEntry.CONSTRUCTOR, signature, "gen/" + simpleName,
                        List.of("<H0, H1 extends Number>")));
    }

    /**
     * Generates an inner constructor with generic outer and inner variables plus random parameter forms.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated standalone outer-class case
     */
    @NotNull
    private static Case innerConstructorCase(final int index, @NotNull final SplittableRandom random) {
        final String outerName = "O" + index;
        final TypeVariable h0 = new TypeVariable("H0", ConstantDescs.CD_Object);
        final TypeVariable h1 = new TypeVariable("H1", ConstantDescs.CD_Number);
        final TypeVariable h2 = new TypeVariable("H2", ConstantDescs.CD_Object);
        final List<TypeVariable> variables = List.of(h0, h1, h2);
        final List<SourceType> parameters = randomParameters(random, variables);
        final boolean varargs = random.nextInt(4) == 0;
        final MethodModel.Builder builder = MethodModel.builder(PrimitiveType.VOID)
                .name("In")
                .constructor(ConstructorShape.INNER, ClassDesc.of("gen." + outerName));
        final boolean genericConstructor = random.nextBoolean();
        if (genericConstructor) {
            final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
            builder.typeParameter(TypeParameter.unbounded("T"));
            parameters.add(new SourceType(t, "T"));
        }
        makeLastParameterVarargs(random, parameters, varargs, variables);
        addParameters(builder, parameters);
        if (varargs) {
            builder.varargs(true);
        }
        final String genericPrefix = genericConstructor ? "<T> " : "";
        final String signature = genericPrefix + "In(" + parameterSource(parameters, varargs) + ")";
        return new Case(
                Kind.METHOD,
                "gen." + outerName + "$In",
                "<init>",
                builder.build(),
                "class " + outerName + "<H0, H1 extends Number> { class In<H2> { " + signature + " {} } }",
                false,
                new TextForm(TextEntry.CONSTRUCTOR, signature, "gen/" + outerName + "$In",
                        List.of("<H2>", "<H0, H1 extends Number>")));
    }

    /**
     * Generates an enum constructor with random reference, wildcard, array, and variable-arity parameters.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated standalone enum case
     */
    @NotNull
    private static Case enumConstructorCase(final int index, @NotNull final SplittableRandom random) {
        final String simpleName = "En" + index;
        final List<SourceType> parameters = randomParameters(random, List.of());
        final boolean varargs = random.nextInt(4) == 0;
        final MethodModel.Builder builder = MethodModel.builder(PrimitiveType.VOID)
                .name(simpleName)
                .constructor(ConstructorShape.ENUM, null);
        final boolean genericConstructor = random.nextBoolean();
        if (genericConstructor) {
            final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
            builder.typeParameter(TypeParameter.unbounded("T"));
            parameters.add(new SourceType(t, "T"));
        }
        makeLastParameterVarargs(random, parameters, varargs, List.of());
        addParameters(builder, parameters);
        if (varargs) {
            builder.varargs(true);
        }
        final String genericPrefix = genericConstructor ? "<T> " : "";
        final String signature = genericPrefix + simpleName + "(" + parameterSource(parameters, varargs) + ")";
        return new Case(
                Kind.METHOD,
                "gen." + simpleName,
                "<init>",
                builder.build(),
                "enum " + simpleName + " { ; " + signature + " {} }",
                false,
                new TextForm(TextEntry.CONSTRUCTOR, signature, "gen/" + simpleName, List.of()));
    }

    /**
     * Builds one or more random parameter types for a constructor declaration.
     *
     * @param random the deterministic source of parameter choices
     * @param typeVariables variables available in the declaring class
     * @return mutable parameter types in declaration order
     */
    @NotNull
    private static List<SourceType> randomParameters(@NotNull final SplittableRandom random,
            @NotNull final List<TypeVariable> typeVariables) {
        final int count = random.nextInt(1, 4);
        final List<SourceType> parameters = new ArrayList<>(count + 1);
        for (int index = 0; index < count; index++) {
            parameters.add(randomType(random, typeVariables));
        }
        return parameters;
    }

    /**
     * Turns the final parameter into an array when the declaration is variable-arity.
     *
     * @param random the deterministic source of array component choices
     * @param parameters the mutable parameter list
     * @param varargs whether the final parameter must be an array
     * @param typeVariables variables available in the declaring class
     */
    private static void makeLastParameterVarargs(@NotNull final SplittableRandom random,
            @NotNull final List<SourceType> parameters,
            final boolean varargs,
            @NotNull final List<TypeVariable> typeVariables) {
        if (!varargs) {
            return;
        }
        final int last = parameters.size() - 1;
        final SourceType component = randomReferenceType(random, typeVariables);
        parameters.set(last, new SourceType(ArrayType.of(component.type(), 1), component.source() + "[]"));
    }

    /**
     * Adds resolved constructor parameters to a model builder.
     *
     * @param builder the destination builder
     * @param parameters source and resolved parameter pairs
     */
    private static void addParameters(@NotNull final MethodModel.Builder builder,
            @NotNull final List<SourceType> parameters) {
        for (int index = 0; index < parameters.size(); index++) {
            builder.parameter(parameters.get(index).type(), "p" + index);
        }
    }

    /**
     * Renders constructor parameters with an optional final variable-arity spelling.
     *
     * @param parameters source and resolved parameter pairs
     * @param varargs whether the final parameter is variable-arity
     * @return the comma-separated Java parameter declaration text
     */
    @NotNull
    private static String parameterSource(@NotNull final List<SourceType> parameters, final boolean varargs) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < parameters.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            final SourceType parameter = parameters.get(index);
            final String type = varargs && index == parameters.size() - 1
                    ? parameter.source().substring(0, parameter.source().length() - 2) + "..."
                    : parameter.source();
            result.append(type).append(" p").append(index);
        }
        return result.toString();
    }

    /**
     * Generates one randomly shaped field declaration in the generic host.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated host field case
     */
    @NotNull
    private static Case fieldCase(final int index, @NotNull final SplittableRandom random) {
        final String name = "f" + index;
        final SourceType type = randomType(random, List.of(
                new TypeVariable("H0", ConstantDescs.CD_Object),
                new TypeVariable("H1", ConstantDescs.CD_Number)));
        final String signature = type.source() + " " + name + ";";
        return new Case(Kind.FIELD, "gen.Host", name, type.type(), signature, true,
                new TextForm(TextEntry.FIELD, signature, "gen/Host",
                        List.of("<H0, H1 extends Number, H2 extends Exception>")));
    }

    /**
     * Generates a class or interface header with random bounds and distinct generic supertypes.
     *
     * @param index the global case index
     * @param random the deterministic source of declaration choices
     * @return the generated standalone header case
     */
    @NotNull
    private static Case headerCase(final int index, @NotNull final SplittableRandom random) {
        final boolean interfaceType = random.nextBoolean();
        final String simpleName = (interfaceType ? "Hi" : "Hd") + index;
        final List<TypeParameter> typeParameters = new ArrayList<>();
        final List<TypeVariable> variables = new ArrayList<>();
        final String formalSource = headerTypeParameters(random, typeParameters, variables);
        final boolean genericSuperclass = !interfaceType && random.nextBoolean();
        final HeaderInterfaces interfaces = headerInterfaces(random, variables, genericSuperclass);
        final ClassHeaderModel.Builder builder = ClassHeaderModel.builder(
                interfaceType ? ClassHeaderModel.Kind.INTERFACE : ClassHeaderModel.Kind.CLASS).name(simpleName);
        for (final TypeParameter typeParameter : typeParameters) {
            builder.typeParameter(typeParameter);
        }
        for (final ClassType superinterface : interfaces.types()) {
            builder.superinterface(superinterface);
        }
        if (genericSuperclass) {
            final SourceType nestedArgument = nestedOuterArgument();
            final SourceType argument = variables.isEmpty()
                    ? nestedArgument
                    : random.nextBoolean()
                    ? new SourceType(variables.getFirst(), variables.getFirst().name())
                    : nestedArgument;
            builder.superclass(ClassType.parameterized(ClassDesc.of("gen.GBase"), TypeArgument.exact(argument.type())));
            final String header = "abstract class " + simpleName + formalSource + " extends GBase<"
                    + argument.source() + ">" + interfaces.source();
            return new Case(
                    Kind.CLASS_HEADER,
                    "gen." + simpleName,
                    simpleName,
                    builder.build(),
                    header + " {}",
                    false,
                    new TextForm(TextEntry.CLASS_HEADER, header, "gen/" + simpleName, List.of()));
        }
        if (interfaceType) {
            final String header = "interface " + simpleName + formalSource
                    + interfaces.source().replace(" implements ", " extends ");
            return new Case(
                    Kind.CLASS_HEADER,
                    "gen." + simpleName,
                    simpleName,
                    builder.build(),
                    header + " {}",
                    false,
                    new TextForm(TextEntry.CLASS_HEADER, header, "gen/" + simpleName, List.of()));
        }
        final String header = "abstract class " + simpleName + formalSource + interfaces.source();
        return new Case(
                Kind.CLASS_HEADER,
                "gen." + simpleName,
                simpleName,
                builder.build(),
                header + " {}",
                false,
                new TextForm(TextEntry.CLASS_HEADER, header, "gen/" + simpleName, List.of()));
    }

    /**
     * Produces random legal header type parameters and source text.
     *
     * @param random the deterministic source of type-parameter forms
     * @param parameters the destination model parameters
     * @param variables the destination variables available to supertypes
     * @return the Java source suffix, including angle brackets when non-empty
     */
    @NotNull
    private static String headerTypeParameters(@NotNull final SplittableRandom random,
            @NotNull final List<TypeParameter> parameters,
            @NotNull final List<TypeVariable> variables) {
        return switch (random.nextInt(4)) {
            case 0 -> "";
            case 1 -> {
                parameters.add(new TypeParameter("T", null, List.of(classType(ClassDesc.of("java.lang.Runnable")))));
                variables.add(new TypeVariable("T", ClassDesc.of("java.lang.Runnable")));
                yield "<T extends Runnable>";
            }
            case 2 -> {
                final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
                parameters.add(TypeParameter.unbounded("T"));
                parameters.add(new TypeParameter("U", t, List.of()));
                variables.add(t);
                variables.add(new TypeVariable("U", ConstantDescs.CD_Object));
                yield "<T, U extends T>";
            }
            default -> {
                parameters.add(new TypeParameter(
                        "T",
                        classType(ConstantDescs.CD_Number),
                        List.of(classType(ClassDesc.of("java.lang.Runnable")))));
                variables.add(new TypeVariable("T", ConstantDescs.CD_Number));
                yield "<T extends Number & Runnable>";
            }
        };
    }

    /**
     * Produces matching model and source forms for random distinct header interfaces.
     *
     * @param random the deterministic source of interface choices
     * @param variables header variables available to Comparable
     * @param requireMultiple whether the branch requires at least two interfaces
     * @return the matching resolved interfaces and Java source clause
     */
    @NotNull
    private static HeaderInterfaces headerInterfaces(@NotNull final SplittableRandom random,
            @NotNull final List<TypeVariable> variables,
            final boolean requireMultiple) {
        final List<ClassType> types = new ArrayList<>();
        final List<String> source = new ArrayList<>();
        types.add(classType(ClassDesc.of("java.lang.Runnable")));
        source.add("Runnable");
        if (requireMultiple || random.nextBoolean()) {
            types.add(classType(ClassDesc.of("java.io.Serializable")));
            source.add("java.io.Serializable");
        }
        if (random.nextBoolean()) {
            final SourceType argument;
            if (variables.isEmpty()) {
                argument = new SourceType(ClassType.of(ConstantDescs.CD_String), "String");
            } else {
                final TypeVariable variable = variables.get(random.nextInt(variables.size()));
                argument = new SourceType(variable, variable.name());
            }
            types.add(ClassType.parameterized(
                    ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(argument.type())));
            source.add("Comparable<" + argument.source() + ">");
        }
        return new HeaderInterfaces(List.copyOf(types), " implements " + String.join(", ", source));
    }

    /**
     * Pairs resolved header interfaces with the source clause that declares them.
     *
     * @param types interfaces in declaration order
     * @param source the Java {@code implements} clause
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HeaderInterfaces(@NotNull List<ClassType> types, @NotNull String source) {
    }

    /**
     * Produces a nested generic type that is valid as a generic superclass argument.
     *
     * @return the resolved nested type and its Java source spelling
     */
    @NotNull
    private static SourceType nestedOuterArgument() {
        final ClassType outer = ClassType.parameterized(
                ClassDesc.of("gen.Outer"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType inner = ClassType.member(
                outer, "In", TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
        return new SourceType(inner, "Outer<String>.In<Integer>");
    }

    /**
     * Wraps a class descriptor as a raw model type.
     *
     * @param descriptor the class descriptor
     * @return a new raw class type
     */
    @NotNull
    private static ClassType classType(@NotNull final ClassDesc descriptor) {
        return ClassType.of(descriptor);
    }

    /**
     * Identifies where and how a generated declaration is compared.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {

        /**
         * A method or constructor compared through a {@code MethodModel}.
         */
        METHOD,

        /**
         * A field compared through its resolved {@code JvmType}.
         */
        FIELD,

        /**
         * A class or interface compared through a {@code ClassHeaderModel}.
         */
        CLASS_HEADER
    }

    /**
     * Identifies the text compiler entry used for a generated declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum TextEntry {

        /**
         * Compiles a method declaration.
         */
        METHOD,

        /**
         * Compiles a constructor declaration.
         */
        CONSTRUCTOR,

        /**
         * Compiles a field declaration.
         */
        FIELD,

        /**
         * Compiles a class or interface header.
         */
        CLASS_HEADER
    }

    /**
     * Carries the source fragment and declaring scope accepted by the text compiler.
     *
     * @param entry text compiler entry
     * @param signature standalone declaration text
     * @param declaringInternalName declaring class internal name
     * @param levels declaring-to-enclosing formal type-parameter lists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TextForm(@NotNull TextEntry entry,
            @NotNull String signature,
            @NotNull String declaringInternalName,
            @NotNull List<String> levels) {

        /**
         * Copies the enclosing-level list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        TextForm {
            levels = List.copyOf(levels);
        }
    }

    /**
     * Pairs one Java declaration with the equivalent model and classfile lookup coordinates.
     *
     * @param kind the declaration category
     * @param binaryName the generated class containing the declaration
     * @param memberName the method or field name, or class simple name for a header
     * @param model the expected method, field type, or class-header model
     * @param source the host member or complete top-level declaration source
     * @param hostMember whether {@code source} belongs inside {@code gen.Host}
     * @param textForm matching text compiler input, or {@code null} for class headers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Case(@NotNull Kind kind,
            @NotNull String binaryName,
            @NotNull String memberName,
            @NotNull Object model,
            @NotNull String source,
            boolean hostMember,
            @Nullable TextForm textForm) {
    }
}
