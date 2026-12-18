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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JavaLangTable;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SegmentSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves named syntax through lexical scopes, imports, packages, member classes, and bounded assumptions.
 *
 * <p>Only lookup maps use hashing; candidate and diagnostic order follows source, context, and import declaration
 * order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
@SuppressWarnings("IdentityHashMapUsage")
public final class NameResolver {

    /**
     * Immutable compiler settings.
     */
    @NotNull
    private final CompilerSettings settings;

    /**
     * Per-call oracle memo.
     */
    @NotNull
    private final OracleMemo memo;

    /**
     * Diagnostic helper.
     */
    @NotNull
    private final Report report;

    /**
     * Method or constructor formal parameters with highest precedence.
     */
    @NotNull
    private final List<TypeParameter> methodParameters;

    /**
     * Declaring-to-enclosing class levels.
     */
    @NotNull
    private final EnclosingChain chain;

    /**
     * Results memoized by syntax-node identity.
     */
    @NotNull
    private final Map<TypeSyntax.Named, Resolution> resolutions = new IdentityHashMap<>();

    /**
     * Creates one name resolver for a compilation phase.
     *
     * @param settings immutable compiler settings
     * @param memo per-call class oracle memo
     * @param report diagnostic helper
     * @param methodParameters resolved method type parameters
     * @param chain aligned enclosing levels
     * @throws NullPointerException if an argument is {@code null}
     */
    public NameResolver(@NotNull final CompilerSettings settings,
            @NotNull final OracleMemo memo,
            @NotNull final Report report,
            @NotNull final List<TypeParameter> methodParameters,
            @NotNull final EnclosingChain chain) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.memo = Objects.requireNonNull(memo, "memo");
        this.report = Objects.requireNonNull(report, "report");
        this.methodParameters = List.copyOf(Objects.requireNonNull(methodParameters, "methodParameters"));
        this.chain = Objects.requireNonNull(chain, "chain");
    }

    /**
     * Resolves one complete named type after its argument types have been assembled.
     *
     * @param syntax named type syntax
     * @param arguments resolved argument lists keyed by segment identity; raw segments are absent
     * @return a class or type-variable resolution, or failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Resolution resolve(@NotNull final TypeSyntax.Named syntax,
            @NotNull final Map<SegmentSyntax, List<TypeArgument>> arguments) {
        Objects.requireNonNull(syntax, "syntax");
        Objects.requireNonNull(arguments, "arguments");
        final Resolution existing = this.resolutions.get(syntax);
        if (existing != null) {
            return existing;
        }
        final Resolution resolved = this.resolveUncached(syntax, arguments);
        this.resolutions.put(syntax, resolved);
        return resolved;
    }

    /**
     * Applies qualified-name resolution without consulting the identity memo.
     *
     * @param syntax named syntax
     * @param arguments resolved arguments
     * @return resolution result
     */
    @NotNull
    private Resolution resolveUncached(@NotNull final TypeSyntax.Named syntax,
            @NotNull final Map<SegmentSyntax, List<TypeArgument>> arguments) {
        final List<SegmentSyntax> segments = syntax.segments();
        final SegmentSyntax first = segments.getFirst();
        final SimpleResolution simple = this.resolveSimple(first.name(), first.start(), nameEnd(first));
        if (simple.variable() != null) {
            if (first.arguments() != null) {
                this.report.emit(KitJvmsigCodes.TYPE_VARIABLE_WITH_ARGUMENTS,
                        first.start(), first.end(), Arg.type("name", first.name()));
                return Resolution.failure();
            }
            if (segments.size() > 1) {
                this.report.emit(KitJvmsigCodes.QUALIFIED_TYPE_VARIABLE,
                        first.start(), nameEnd(segments.getLast()), Arg.type("name", first.name()));
                return Resolution.failure();
            }
            return Resolution.variable(simple.variable());
        }
        if (simple.classInfo() != null) {
            return this.buildClass(syntax, arguments, simple.classInfo(), 0, simple.implicitType(), false);
        }
        if (simple.failed()) {
            return Resolution.failure();
        }

        for (int classIndex = 1; classIndex < segments.size(); classIndex++) {
            final String candidate = packageClassName(segments, classIndex);
            final ClassInfo info = this.memo.lookup(candidate);
            if (info.status() == LookupStatus.PRESENT) {
                for (int packageIndex = 0; packageIndex < classIndex; packageIndex++) {
                    final SegmentSyntax packageSegment = segments.get(packageIndex);
                    if (packageSegment.arguments() != null) {
                        this.report.emit(KitJvmsigCodes.PACKAGE_WITH_TYPE_ARGUMENTS,
                                packageSegment.start(), packageSegment.end(),
                                Arg.type("name", packageSegment.name()));
                        return Resolution.failure();
                    }
                }
                return this.buildClass(syntax, arguments, info, classIndex, null, false);
            }
        }

        final int nameStart = first.start();
        final int nameEnd = nameEnd(segments.getLast());
        final String sourceName = dottedName(segments);
        if (segments.size() == 1 || this.settings.unknownClasses() == UnknownClassPolicy.ERROR) {
            this.report.unresolved(sourceName, nameStart, nameEnd,
                    segments.size() == 1 ? this.suggestionCandidates() : List.of());
            return Resolution.failure();
        }
        final int classIndex = heuristicClassIndex(segments);
        for (int packageIndex = 0; packageIndex < classIndex; packageIndex++) {
            final SegmentSyntax packageSegment = segments.get(packageIndex);
            if (packageSegment.arguments() != null) {
                this.report.emit(KitJvmsigCodes.PACKAGE_WITH_TYPE_ARGUMENTS,
                        packageSegment.start(), packageSegment.end(), Arg.type("name", packageSegment.name()));
                return Resolution.failure();
            }
        }
        final String assumedName = assumedInternalName(segments, classIndex);
        this.report.assumed(sourceName, dottedBinaryName(assumedName), nameStart, nameEnd);
        return this.buildAssumedClass(segments, arguments, classIndex, assumedName);
    }

    /**
     * Resolves one simple name through lexical scope and imports.
     *
     * @param name source simple name
     * @param start inclusive source offset
     * @param end exclusive source offset
     * @return type-variable, class, or unresolved state
     */
    @NotNull
    private SimpleResolution resolveSimple(@NotNull final String name,
            final int start,
            final int end) {
        for (final TypeParameter parameter : this.methodParameters) {
            if (parameter.name().equals(name)) {
                return SimpleResolution.variable(new TypeVariable(name, parameter.erasure()));
            }
        }
        final List<EnclosingChain.Level> levels = this.chain.levels();
        for (int index = 0; index < levels.size(); index++) {
            final EnclosingChain.Level level = levels.get(index);
            if (level.internalName() != null && !(this.chain.headerScope() && index == 0)) {
                final ClassInfo member = this.memo.lookup(level.internalName() + "$" + name);
                if (member.status() == LookupStatus.PRESENT) {
                    return SimpleResolution.classType(member, this.implicitMember(index, member, name));
                }
            }
            for (final TypeParameter parameter : level.typeParameters()) {
                if (parameter.name().equals(name)) {
                    return SimpleResolution.variable(new TypeVariable(name, parameter.erasure()));
                }
            }
            if (level.internalName() != null && binarySimpleName(level.internalName()).equals(name)) {
                final ClassInfo info = level.info() == null
                        ? ClassInfo.unknown(level.internalName()) : level.info();
                if (index + 1 < levels.size()
                        && isBinaryMemberOf(levels.get(index + 1).internalName(), level.internalName())) {
                    final String suffix = binarySuffix(levels.get(index + 1).internalName(), level.internalName());
                    return SimpleResolution.classType(info, this.implicitMember(index + 1, info, suffix));
                }
                return SimpleResolution.classType(info, null);
            }
        }
        for (final String imported : this.settings.imports().singleTypeImports()) {
            if (simpleName(imported).equals(name)) {
                final ClassInfo info = this.resolveConfiguredType(imported);
                if (info != null) {
                    return SimpleResolution.classType(info, null);
                }
                return this.resolveUnconfirmedSingleImport(imported, start, end);
            }
        }
        final String currentPackage = this.settings.imports().currentPackage();
        if (currentPackage != null) {
            final String internalName = currentPackage.isEmpty()
                    ? name : currentPackage.replace('.', '/') + "/" + name;
            final ClassInfo info = this.memo.lookup(internalName);
            if (info.status() == LookupStatus.PRESENT) {
                return SimpleResolution.classType(info, null);
            }
        }

        final LinkedHashMap<String, ClassInfo> candidates = new LinkedHashMap<>();
        for (final String packageName : this.settings.imports().onDemandPackages()) {
            final String internalName = packageName.replace('.', '/') + "/" + name;
            final ClassInfo info = this.memo.lookup(internalName);
            if (info.status() == LookupStatus.PRESENT) {
                candidates.putIfAbsent(internalName, info);
            }
        }
        for (final String owner : this.settings.imports().onDemandMemberTypes()) {
            final ClassInfo ownerInfo = this.resolveConfiguredType(owner);
            if (ownerInfo != null && ownerInfo.status() == LookupStatus.PRESENT) {
                final String internalName = ownerInfo.internalName() + "$" + name;
                final ClassInfo info = this.memo.lookup(internalName);
                if (info.status() == LookupStatus.PRESENT) {
                    candidates.putIfAbsent(internalName, info);
                }
            }
        }
        if (this.settings.imports().implicitJavaLang()) {
            ClassInfo info = this.memo.javaLang(name);
            if (info == null) {
                info = this.memo.lookup("java/lang/" + name);
            }
            if (info.status() == LookupStatus.PRESENT) {
                candidates.putIfAbsent(info.internalName(), info);
            }
        }
        if (candidates.size() == 1) {
            return SimpleResolution.classType(candidates.values().iterator().next(), null);
        }
        if (candidates.size() > 1) {
            final List<String> names = new ArrayList<>();
            for (final String internalName : candidates.keySet()) {
                names.add(dottedBinaryName(internalName));
            }
            this.report.emit(KitJvmsigCodes.AMBIGUOUS_TYPE, start, end,
                    Arg.type("name", name), Arg.text("candidates", Report.candidateList(names)));
            return SimpleResolution.ambiguous();
        }
        return SimpleResolution.unresolved();
    }

    /**
     * Applies the configured unknown-class policy after a matching single import lacks oracle confirmation.
     *
     * <p>A single import has higher lexical precedence than {@code java.lang} and later import steps. Its configured
     * qualified name therefore cannot silently fall through when the oracle has no answer.
     *
     * @param dotted configured import name
     * @param start inclusive use-site offset
     * @param end exclusive use-site offset
     * @return a class resolution under the assumption policy, or a reported failure
     */
    @NotNull
    private SimpleResolution resolveUnconfirmedSingleImport(@NotNull final String dotted,
            final int start,
            final int end) {
        if (dotted.indexOf('.') < 0 || this.settings.unknownClasses() == UnknownClassPolicy.ERROR) {
            this.report.unresolved(dotted, start, end, this.suggestionCandidates());
            return SimpleResolution.ambiguous();
        }
        final String[] pieces = dotted.split("\\.", -1);
        final int classIndex = heuristicClassIndex(pieces);
        final String assumedName = assumedInternalName(pieces, classIndex);
        this.report.assumed(dotted, dottedBinaryName(assumedName), start, end);
        return SimpleResolution.classType(ClassInfo.unknown(assumedName), null);
    }

    /**
     * Resolves a configured dotted type name without source-level simple-name lookup.
     *
     * @param dotted configured dotted name
     * @return present metadata or {@code null}
     */
    @Nullable
    private ClassInfo resolveConfiguredType(@NotNull final String dotted) {
        final String[] segments = dotted.split("\\.", -1);
        for (int classIndex = 0; classIndex < segments.length; classIndex++) {
            final StringBuilder internal = new StringBuilder();
            for (int index = 0; index < segments.length; index++) {
                if (index > 0) {
                    internal.append(index <= classIndex ? '/' : '$');
                }
                internal.append(segments[index]);
            }
            final ClassInfo info = this.memo.lookup(internal.toString());
            if (info.status() == LookupStatus.PRESENT) {
                return info;
            }
        }
        return null;
    }

    /**
     * Builds a class type beginning at a confirmed class segment.
     *
     * @param syntax complete named syntax
     * @param arguments resolved segment arguments
     * @param firstInfo confirmed first class
     * @param classIndex first class segment index
     * @param implicitType implicit-qualification type or {@code null}
     * @param alreadyAssumed whether an assumption warning has already been emitted
     * @return class resolution or failure
     */
    @NotNull
    private Resolution buildClass(@NotNull final TypeSyntax.Named syntax,
            @NotNull final Map<SegmentSyntax, List<TypeArgument>> arguments,
            @NotNull final ClassInfo firstInfo,
            final int classIndex,
            @Nullable final ClassType implicitType,
            final boolean alreadyAssumed) {
        final List<SegmentSyntax> segments = syntax.segments();
        final SegmentSyntax firstClassSegment = segments.get(classIndex);
        final List<TypeArgument> firstArguments = argumentList(arguments, firstClassSegment);
        if (!this.checkArgumentCount(firstInfo, firstClassSegment, firstArguments)) {
            return Resolution.failure();
        }
        ClassType current;
        if (implicitType == null) {
            current = new ClassType(null, ClassDesc.ofDescriptor("L" + firstInfo.internalName() + ";"), firstArguments);
        } else if (firstClassSegment.arguments() == null && firstInfo.typeParameterCount() > 0) {
            current = ClassType.of(ClassDesc.ofDescriptor("L" + firstInfo.internalName() + ";"));
        } else {
            current = attachArguments(implicitType, firstArguments);
        }
        ClassInfo currentInfo = firstInfo;
        boolean assumed = alreadyAssumed;
        for (int index = classIndex + 1; index < segments.size(); index++) {
            final SegmentSyntax segment = segments.get(index);
            final String memberName = currentInfo.internalName() + "$" + segment.name();
            final ClassInfo member = this.memo.lookup(memberName);
            if (member.status() == LookupStatus.ABSENT && currentInfo.status() == LookupStatus.PRESENT) {
                this.report.emit(KitJvmsigCodes.NOT_A_MEMBER_TYPE, segment.start(), nameEnd(segment),
                        Arg.type("name", segment.name()),
                        Arg.type("outer", dottedBinaryName(currentInfo.internalName())));
                return Resolution.failure();
            }
            if (member.status() != LookupStatus.PRESENT) {
                if (this.settings.unknownClasses() == UnknownClassPolicy.ERROR) {
                    this.report.unresolved(dottedName(segments), segments.getFirst().start(),
                            nameEnd(segments.getLast()), List.of());
                    return Resolution.failure();
                }
                if (!assumed) {
                    this.report.assumed(dottedName(segments), dottedBinaryName(memberName),
                            segments.getFirst().start(), nameEnd(segments.getLast()));
                    assumed = true;
                }
            }
            final List<TypeArgument> memberArguments = argumentList(arguments, segment);
            if (!this.checkArgumentCount(member, segment, memberArguments)) {
                return Resolution.failure();
            }
            if (member.nestKind() == NestKind.STATIC_MEMBER && current.isGeneric()) {
                this.report.emit(KitJvmsigCodes.STATIC_MEMBER_OF_PARAMETERIZED_TYPE,
                        segment.start(), nameEnd(segment),
                        Arg.type("name", segment.name()),
                        Arg.type("outer", dottedBinaryName(current.internalName())));
                return Resolution.failure();
            }
            final boolean keepOuter = member.nestKind() != NestKind.STATIC_MEMBER;
            current = keepOuter
                    ? new ClassType(current.isGeneric() ? current : null,
                            ClassDesc.ofDescriptor("L" + memberName + ";"), memberArguments)
                    : new ClassType(null, ClassDesc.ofDescriptor("L" + memberName + ";"), memberArguments);
            currentInfo = member.status() == LookupStatus.PRESENT ? member : ClassInfo.unknown(memberName);
        }
        return Resolution.classType(current, currentInfo);
    }

    /**
     * Builds a class chain from a heuristic package/class boundary.
     *
     * @param segments source segments
     * @param arguments resolved arguments
     * @param classIndex first class segment
     * @param finalInternalName complete inferred binary name
     * @return assumed class resolution
     */
    @NotNull
    private Resolution buildAssumedClass(@NotNull final List<SegmentSyntax> segments,
            @NotNull final Map<SegmentSyntax, List<TypeArgument>> arguments,
            final int classIndex,
            @NotNull final String finalInternalName) {
        String currentName = packageClassName(segments, classIndex);
        final SegmentSyntax first = segments.get(classIndex);
        ClassType current = new ClassType(null, ClassDesc.ofDescriptor("L" + currentName + ";"),
                argumentList(arguments, first));
        for (int index = classIndex + 1; index < segments.size(); index++) {
            currentName += "$" + segments.get(index).name();
            current = new ClassType(current.isGeneric() ? current : null,
                    ClassDesc.ofDescriptor("L" + currentName + ";"), argumentList(arguments, segments.get(index)));
        }
        return Resolution.classType(current, ClassInfo.unknown(finalInternalName));
    }

    /**
     * Builds implicit generic outer qualification for a member found at one context level.
     *
     * @param levelIndex matched context level
     * @param member matched member metadata
     * @param memberSimpleName source member name
     * @return implicitly qualified or raw member type
     */
    @NotNull
    private ClassType implicitMember(final int levelIndex,
            @NotNull final ClassInfo member,
            @NotNull final String memberSimpleName) {
        final EnclosingChain.Level matched = this.chain.levels().get(levelIndex);
        if (member.nestKind() != NestKind.INNER_MEMBER || !matched.reachableWithInstance()
                || matched.internalName() == null) {
            return ClassType.of(ClassDesc.ofDescriptor("L" + member.internalName() + ";"));
        }
        int outermost = levelIndex;
        while (outermost + 1 < this.chain.levels().size()
                && this.chain.levels().get(outermost).inner()
                && this.chain.levels().get(outermost + 1).reachableWithInstance()
                && this.chain.levels().get(outermost + 1).internalName() != null) {
            outermost++;
        }
        for (int index = outermost - 1; index >= levelIndex; index--) {
            if (!isBinaryMemberOf(this.chain.levels().get(index + 1).internalName(),
                    this.chain.levels().get(index).internalName())) {
                return ClassType.of(ClassDesc.ofDescriptor("L" + member.internalName() + ";"));
            }
        }
        ClassType current = levelType(this.chain.levels().get(outermost));
        for (int index = outermost - 1; index >= levelIndex; index--) {
            final EnclosingChain.Level level = this.chain.levels().get(index);
            final String simple = binarySuffix(this.chain.levels().get(index + 1).internalName(), level.internalName());
            current = ClassType.member(current, simple, typeArguments(level.typeParameters()));
        }
        return ClassType.member(current, memberSimpleName);
    }

    /**
     * Creates a class type parameterized by its own formal variables.
     *
     * @param level enclosing-chain level
     * @return class type for an implicit enclosing instance
     */
    @NotNull
    private static ClassType levelType(@NotNull final EnclosingChain.Level level) {
        return new ClassType(null, ClassDesc.ofDescriptor("L" + level.internalName() + ";"),
                List.of(typeArguments(level.typeParameters())));
    }

    /**
     * Converts formal parameters to exact variable arguments.
     *
     * @param parameters formal parameters
     * @return exact arguments in declaration order
     */
    @NotNull
    private static TypeArgument[] typeArguments(@NotNull final List<TypeParameter> parameters) {
        final TypeArgument[] arguments = new TypeArgument[parameters.size()];
        for (int index = 0; index < parameters.size(); index++) {
            final TypeParameter parameter = parameters.get(index);
            arguments[index] = TypeArgument.exact(new TypeVariable(parameter.name(), parameter.erasure()));
        }
        return arguments;
    }

    /**
     * Replaces arguments on an implicitly qualified member segment.
     *
     * @param type implicit member type
     * @param arguments source arguments
     * @return type with source arguments on its final segment
     */
    @NotNull
    private static ClassType attachArguments(@NotNull final ClassType type,
            @NotNull final List<TypeArgument> arguments) {
        return new ClassType(type.outer(), type.desc(), arguments);
    }

    /**
     * Checks known generic arity for one non-raw segment.
     *
     * @param info class metadata
     * @param segment source segment
     * @param arguments resolved arguments
     * @return {@code true} when resolution may continue
     */
    private boolean checkArgumentCount(@NotNull final ClassInfo info,
            @NotNull final SegmentSyntax segment,
            @NotNull final List<TypeArgument> arguments) {
        if (segment.arguments() == null || arguments.isEmpty() || info.typeParameterCount() < 0
                || info.typeParameterCount() == arguments.size()) {
            return true;
        }
        this.report.emit(KitJvmsigCodes.TYPE_ARGUMENT_COUNT, segment.start(), segment.end(),
                Arg.type("type", segment.name()),
                Arg.count("expected", info.typeParameterCount(), "type argument", "type arguments"),
                Arg.count("found", arguments.size(), "was", "were"));
        return false;
    }

    /**
     * Returns resolved arguments or an empty raw-segment list.
     *
     * @param arguments argument map
     * @param segment source segment
     * @return immutable resolved arguments
     */
    @NotNull
    private static List<TypeArgument> argumentList(@NotNull final Map<SegmentSyntax, List<TypeArgument>> arguments,
            @NotNull final SegmentSyntax segment) {
        final List<TypeArgument> result = arguments.get(segment);
        return result == null ? List.of() : result;
    }

    /**
     * Collects deterministic spelling suggestions.
     *
     * @return candidates in lexical/import/java.lang order
     */
    @NotNull
    private List<String> suggestionCandidates() {
        final List<String> candidates = new ArrayList<>();
        for (final TypeParameter parameter : this.methodParameters) {
            candidates.add(parameter.name());
        }
        for (final EnclosingChain.Level level : this.chain.levels()) {
            for (final TypeParameter parameter : level.typeParameters()) {
                candidates.add(parameter.name());
            }
        }
        for (final String imported : this.settings.imports().singleTypeImports()) {
            candidates.add(simpleName(imported));
        }
        if (this.settings.imports().implicitJavaLang()) {
            candidates.addAll(JavaLangTable.simpleNames());
        }
        return candidates;
    }

    /**
     * Returns the simple source name of a dotted import.
     *
     * @param dotted dotted name
     * @return text after the final dot
     */
    @NotNull
    private static String simpleName(@NotNull final String dotted) {
        return dotted.substring(dotted.lastIndexOf('.') + 1);
    }

    /**
     * Returns the binary simple name of an internal class name.
     *
     * @param internalName slash-and-dollar-separated binary name
     * @return text after the final package or member separator
     */
    @NotNull
    private static String binarySimpleName(@NotNull final String internalName) {
        return internalName.substring(Math.max(internalName.lastIndexOf('/'), internalName.lastIndexOf('$')) + 1);
    }

    /**
     * Returns the identifier-only end of a segment whose range may include arguments.
     *
     * @param segment segment syntax
     * @return exclusive name end
     */
    private static int nameEnd(@NotNull final SegmentSyntax segment) {
        return segment.start() + segment.name().length();
    }

    /**
     * Joins source segment names with dots.
     *
     * @param segments source segments
     * @return dotted name without arguments
     */
    @NotNull
    private static String dottedName(@NotNull final List<SegmentSyntax> segments) {
        final List<String> names = new ArrayList<>(segments.size());
        for (final SegmentSyntax segment : segments) {
            names.add(segment.name());
        }
        return String.join(".", names);
    }

    /**
     * Builds an internal name whose first class occurs at {@code classIndex}.
     *
     * @param segments source segments
     * @param classIndex first class segment
     * @return slash-separated package and first-class name
     */
    @NotNull
    private static String packageClassName(@NotNull final List<SegmentSyntax> segments, final int classIndex) {
        final StringBuilder name = new StringBuilder();
        for (int index = 0; index <= classIndex; index++) {
            if (index > 0) {
                name.append('/');
            }
            name.append(segments.get(index).name());
        }
        return name.toString();
    }

    /**
     * Chooses the documented deterministic package/class boundary heuristic.
     *
     * @param segments source segments
     * @return first class segment index
     */
    private static int heuristicClassIndex(@NotNull final List<SegmentSyntax> segments) {
        for (int index = 1; index < segments.size(); index++) {
            final String name = segments.get(index).name();
            if (!name.isEmpty() && name.charAt(0) >= 'A' && name.charAt(0) <= 'Z') {
                return index;
            }
        }
        return segments.size() - 1;
    }

    /**
     * Chooses the package/class boundary of configured import segments.
     *
     * @param segments configured dotted-name segments
     * @return first class segment index
     */
    private static int heuristicClassIndex(@NotNull final String[] segments) {
        for (int index = 1; index < segments.length; index++) {
            final String name = segments[index];
            if (!name.isEmpty() && name.charAt(0) >= 'A' && name.charAt(0) <= 'Z') {
                return index;
            }
        }
        return segments.length - 1;
    }

    /**
     * Builds the complete assumed internal binary name.
     *
     * @param segments source segments
     * @param classIndex first class segment
     * @return slash-and-dollar-separated name
     */
    @NotNull
    private static String assumedInternalName(@NotNull final List<SegmentSyntax> segments,
            final int classIndex) {
        final StringBuilder name = new StringBuilder();
        for (int index = 0; index < segments.size(); index++) {
            if (index > 0) {
                name.append(index <= classIndex ? '/' : '$');
            }
            name.append(segments.get(index).name());
        }
        return name.toString();
    }

    /**
     * Builds an assumed internal binary name from configured import segments.
     *
     * @param segments configured dotted-name segments
     * @param classIndex first class segment index
     * @return slash-and-dollar-separated binary name
     */
    @NotNull
    private static String assumedInternalName(@NotNull final String[] segments, final int classIndex) {
        final StringBuilder name = new StringBuilder();
        for (int index = 0; index < segments.length; index++) {
            if (index > 0) {
                name.append(index <= classIndex ? '/' : '$');
            }
            name.append(segments[index]);
        }
        return name.toString();
    }

    /**
     * Converts an internal binary name to user-facing dotted text.
     *
     * @param internalName slash-and-dollar-separated name
     * @return dotted source-like name
     */
    @NotNull
    private static String dottedBinaryName(@NotNull final String internalName) {
        return internalName.replace('/', '.');
    }

    /**
     * Tests whether an internal name denotes a binary member directly enclosed by another name.
     *
     * @param outer candidate enclosing internal name
     * @param inner candidate member internal name
     * @return whether {@code inner} begins with {@code outer + "$"}
     */
    private static boolean isBinaryMemberOf(@Nullable final String outer, @Nullable final String inner) {
        return outer != null && inner != null && inner.startsWith(outer + "$");
    }

    /**
     * Returns the immediate binary suffix between already validated enclosing names.
     *
     * @param outer enclosing internal name
     * @param inner immediate member internal name
     * @return member suffix, or an empty string for an invalid private call
     */
    @NotNull
    private static String binarySuffix(@Nullable final String outer, @Nullable final String inner) {
        if (!isBinaryMemberOf(outer, inner)) {
            return "";
        }
        return inner.substring(outer.length() + 1);
    }

    /**
     * Holds a named-type resolution and optional metadata.
     *
     * @param classType resolved class type or {@code null}
     * @param variable resolved type variable or {@code null}
     * @param classInfo final class metadata or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Resolution(@Nullable ClassType classType,
            @Nullable TypeVariable variable,
            @Nullable ClassInfo classInfo) {

        /**
         * Creates a successful class resolution.
         *
         * @param type resolved class type
         * @param info final segment metadata
         * @return successful result
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static Resolution classType(@NotNull final ClassType type, @NotNull final ClassInfo info) {
            return new Resolution(Objects.requireNonNull(type, "type"), null,
                    Objects.requireNonNull(info, "info"));
        }

        /**
         * Creates a successful type-variable resolution.
         *
         * @param variable resolved variable
         * @return successful result
         * @throws NullPointerException if {@code variable} is {@code null}
         */
        @NotNull
        public static Resolution variable(@NotNull final TypeVariable variable) {
            return new Resolution(null, Objects.requireNonNull(variable, "variable"), null);
        }

        /**
         * Creates a failure result.
         *
         * @return shared-shape failure value
         */
        @NotNull
        public static Resolution failure() {
            return new Resolution(null, null, null);
        }

        /**
         * Returns the successful JVM type.
         *
         * @return class type, type variable, or {@code null} after failure
         */
        @Nullable
        public de.splatgames.aether.nodes.kit.jvmsig.model.JvmType type() {
            return this.classType != null ? this.classType : this.variable;
        }
    }

    /**
     * Holds the first-segment lexical resolution before remaining member segments are processed.
     *
     * @param variable resolved variable or {@code null}
     * @param classInfo resolved class metadata or {@code null}
     * @param implicitType implicit outer-qualified class type or {@code null}
     * @param failed whether ambiguity already emitted an error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SimpleResolution(@Nullable TypeVariable variable,
            @Nullable ClassInfo classInfo,
            @Nullable ClassType implicitType,
            boolean failed) {

        /**
         * Creates a variable result.
         *
         * @param variable resolved variable
         * @return variable result
         */
        @NotNull
        private static SimpleResolution variable(@NotNull final TypeVariable variable) {
            return new SimpleResolution(variable, null, null, false);
        }

        /**
         * Creates a class result.
         *
         * @param info class metadata
         * @param implicitType optional implicit outer-qualified type
         * @return class result
         */
        @NotNull
        private static SimpleResolution classType(@NotNull final ClassInfo info,
                @Nullable final ClassType implicitType) {
            return new SimpleResolution(null, info, implicitType, false);
        }

        /**
         * Creates an unresolved result.
         *
         * @return unresolved result
         */
        @NotNull
        private static SimpleResolution unresolved() {
            return new SimpleResolution(null, null, null, false);
        }

        /**
         * Creates a failure result whose diagnostic was already emitted.
         *
         * @return failure result
         */
        @NotNull
        private static SimpleResolution ambiguous() {
            return new SimpleResolution(null, null, null, true);
        }
    }
}
