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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.PermittedSubclassesAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Describes the accessible API recorded in compiled published modules.
 *
 * <p>The scan reads class files without loading their classes. Accessibility follows member-class flags from the
 * {@code InnerClasses} attribute, and stability follows package, declaring-type and enclosing-type annotations. Results
 * are immutable, sorted by binary name or canonical line and independent of file-system order. A scan has no cache and
 * is thread-safe when its repository is not modified concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompiledClasses
 */
public final class ApiSurface {

    /**
     * Descriptor of the experimental marker retained in class files.
     */
    private static final String EXPERIMENTAL = "Lorg/jetbrains/annotations/ApiStatus$Experimental;";

    /**
     * Descriptor of the internal marker retained in class files.
     */
    private static final String INTERNAL = "Lorg/jetbrains/annotations/ApiStatus$Internal;";

    /**
     * Internal name of the diagnostic-code interface.
     */
    private static final String DIAGNOSTIC_CODE =
            "de/splatgames/aether/nodes/diagnostic/code/DiagnosticCode";

    /**
     * Sealed declarations in binary-name order.
     */
    private final List<SealedType> sealedTypes;

    /**
     * Enum declarations in binary-name order.
     */
    private final List<EnumType> enums;

    /**
     * Canonical experimental package, type and member lines.
     */
    private final List<String> experimentalElements;

    /**
     * Accessible nested types whose enclosing annotation is not repeated.
     */
    private final List<String> unannotatedNestedTypes;

    /**
     * Internal package names without the required package annotation.
     */
    private final List<String> unannotatedInternalPackages;

    /**
     * Published source modules whose accessible declarations are all unstable.
     */
    private final List<String> modulesWithoutStableApi;

    /**
     * Stores the complete immutable result of one scan.
     *
     * @param sealedTypes sealed declarations
     * @param enums enum declarations
     * @param experimentalElements canonical experimental lines
     * @param unannotatedNestedTypes nested declarations requiring a direct marker
     * @param unannotatedInternalPackages internal packages requiring a marker
     * @param modulesWithoutStableApi published modules containing no stable accessible declaration
     */
    private ApiSurface(@NotNull final List<SealedType> sealedTypes, @NotNull final List<EnumType> enums,
                       @NotNull final List<String> experimentalElements,
                       @NotNull final List<String> unannotatedNestedTypes,
                       @NotNull final List<String> unannotatedInternalPackages,
                       @NotNull final List<String> modulesWithoutStableApi) {
        this.sealedTypes = List.copyOf(sealedTypes);
        this.enums = List.copyOf(enums);
        this.experimentalElements = List.copyOf(experimentalElements);
        this.unannotatedNestedTypes = List.copyOf(unannotatedNestedTypes);
        this.unannotatedInternalPackages = List.copyOf(unannotatedInternalPackages);
        this.modulesWithoutStableApi = List.copyOf(modulesWithoutStableApi);
    }

    /**
     * Scans the compiled classes of every published source module.
     *
     * <p>A module without a compiled output contributes no declarations; the separate class-file version check reports
     * that missing build output. Class-file read failures are operational failures rather than architecture findings.
     *
     * @param repository repository whose compiled outputs are inspected
     * @return fresh immutable API description
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if a class file cannot be read
     * @throws IllegalArgumentException if a selected file is not a valid class file
     */
    @NotNull
    @Contract("_ -> new")
    public static ApiSurface scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Map<String, ClassData> classes = readClasses(repository);
        final Map<String, PackageStatus> packages = readPackages(classes);
        final List<SealedType> sealed = new ArrayList<>();
        final List<EnumType> enumTypes = new ArrayList<>();
        final Set<String> experimental = new LinkedHashSet<>();
        final List<String> unmarkedNested = new ArrayList<>();
        final Set<String> internalPackages = new LinkedHashSet<>();
        final Set<String> modulesWithAccessibleApi = new LinkedHashSet<>();
        final Set<String> modulesWithStableApi = new LinkedHashSet<>();

        for (final Map.Entry<String, PackageStatus> entry : packages.entrySet()) {
            if (entry.getValue().experimental() && !entry.getValue().internal()
                    && !containsInternalSegment(entry.getKey())) {
                experimental.add("package " + entry.getKey());
            }
        }
        for (final ClassData data : classes.values()) {
            if (data.packageInfo()) {
                continue;
            }
            final String packageName = packageName(data.binaryName());
            if (containsInternalSegment(packageName)
                    && !packages.getOrDefault(packageName, PackageStatus.NONE).internal()) {
                internalPackages.add(packageName);
            }
            if (!isAccessible(data, classes)) {
                continue;
            }
            final Stability stability = stability(data, classes, packages);
            modulesWithAccessibleApi.add(data.module());
            if (stability == Stability.STABLE) {
                modulesWithStableApi.add(data.module());
            }
            final ClassModel model = data.model();
            final PermittedSubclassesAttribute permitted = model.findAttribute(Attributes.permittedSubclasses())
                    .orElse(null);
            if (permitted != null && !isEnum(model)) {
                final List<String> names = permitted.permittedSubclasses().stream()
                        .map(entry -> relativeBinaryName(entry.asInternalName().replace('/', '.'), packageName))
                        .toList();
                sealed.add(new SealedType(data.module(), data.binaryName(), names, stability));
            }
            if (isEnum(model)) {
                final List<String> constants = model.fields().stream()
                        .filter(field -> (field.flags().flagsMask() & ClassFile.ACC_ENUM) != 0)
                        .map(field -> field.fieldName().stringValue())
                        .toList();
                final boolean diagnostic = model.interfaces().stream()
                        .anyMatch(entry -> DIAGNOSTIC_CODE.equals(entry.asInternalName()));
                enumTypes.add(new EnumType(data.module(), data.binaryName(), constants, diagnostic, stability));
            }
            collectExperimentalElements(data, classes, packages, experimental);
            if (isUnannotatedMarkedNestedType(data, classes, packages)) {
                unmarkedNested.add(data.binaryName());
            }
        }

        sealed.sort(Comparator.comparing(SealedType::binaryName));
        enumTypes.sort(Comparator.comparing(EnumType::binaryName));
        final List<String> experimentalLines = experimental.stream().sorted().toList();
        unmarkedNested.sort(String::compareTo);
        final List<String> unmarkedPackages = internalPackages.stream().sorted().toList();
        final List<String> unstableModules = modulesWithAccessibleApi.stream()
                .filter(module -> !modulesWithStableApi.contains(module))
                .sorted()
                .toList();
        return new ApiSurface(sealed, enumTypes, experimentalLines, unmarkedNested, unmarkedPackages,
                unstableModules);
    }

    /**
     * Returns accessible sealed declarations.
     *
     * @return unmodifiable declarations sorted by binary name
     */
    @NotNull
    public @Unmodifiable List<SealedType> sealedTypes() {
        return this.sealedTypes;
    }

    /**
     * Returns accessible enum declarations, excluding enum constant-body classes.
     *
     * @return unmodifiable declarations sorted by binary name
     */
    @NotNull
    public @Unmodifiable List<EnumType> enums() {
        return this.enums;
    }

    /**
     * Returns directly annotated experimental API elements outside an already experimental scope.
     *
     * @return sorted canonical package, type and member lines
     */
    @NotNull
    public @Unmodifiable List<String> experimentalElements() {
        return this.experimentalElements;
    }

    /**
     * Returns accessible nested types that inherit stability only from an enclosing type annotation.
     *
     * @return sorted binary names; empty when japicmp exclusions cover nested API
     */
    @NotNull
    public @Unmodifiable List<String> unannotatedNestedTypes() {
        return this.unannotatedNestedTypes;
    }

    /**
     * Returns packages with an {@code internal} segment but without a package-level internal annotation.
     *
     * @return sorted package names; empty when package metadata is complete
     */
    @NotNull
    public @Unmodifiable List<String> unannotatedInternalPackages() {
        return this.unannotatedInternalPackages;
    }

    /**
     * Returns published source modules whose accessible declarations are all experimental or internal.
     *
     * @return sorted module artifact ids that must skip stable compatibility comparison
     */
    @NotNull
    public @Unmodifiable List<String> modulesWithoutStableApi() {
        return this.modulesWithoutStableApi;
    }

    /**
     * Parses every selected class file and keys it by declared internal name.
     *
     * @param repository repository containing compiled modules
     * @return immutable class map
     * @throws UncheckedIOException if a selected class file cannot be read
     */
    @NotNull
    private static Map<String, ClassData> readClasses(@NotNull final Repository repository) {
        final Map<String, ClassData> classes = new LinkedHashMap<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            for (final CompiledClass compiled : CompiledClasses.list(repository, module)) {
                try {
                    final ClassModel model = ClassFile.of().parse(Files.readAllBytes(compiled.path()));
                    final String internalName = model.thisClass().asInternalName();
                    final String binaryName = internalName.replace('/', '.');
                    classes.put(internalName, new ClassData(module, binaryName, model,
                            binaryName.endsWith(".package-info")));
                } catch (final IOException exception) {
                    throw new UncheckedIOException("cannot read " + compiled.relativePath(), exception);
                }
            }
        }
        return Map.copyOf(classes);
    }

    /**
     * Extracts package annotations before ordinary classes are classified.
     *
     * @param classes parsed classes keyed by internal name
     * @return package status by binary package name
     */
    @NotNull
    private static Map<String, PackageStatus> readPackages(@NotNull final Map<String, ClassData> classes) {
        final Map<String, PackageStatus> packages = new LinkedHashMap<>();
        for (final ClassData data : classes.values()) {
            if (!data.packageInfo()) {
                continue;
            }
            final String packageName = data.binaryName().substring(
                    0, data.binaryName().length() - ".package-info".length());
            packages.put(packageName, new PackageStatus(
                    hasAnnotation(data.model(), EXPERIMENTAL), hasAnnotation(data.model(), INTERNAL)));
        }
        return Map.copyOf(packages);
    }

    /**
     * Tests whether a class and every enclosing member class are public or protected.
     *
     * @param start class under consideration
     * @param classes all parsed classes
     * @return whether the class belongs to the accessible API surface
     */
    private static boolean isAccessible(@NotNull final ClassData start,
                                        @NotNull final Map<String, ClassData> classes) {
        ClassData current = start;
        while (true) {
            final InnerClassInfo inner = ownInnerClass(current.model());
            if (inner == null) {
                return hasPublicOrProtected(current.model().flags().flagsMask());
            }
            if (inner.outerClass().isEmpty() || inner.innerName().isEmpty()
                    || !hasPublicOrProtected(inner.flagsMask())) {
                return false;
            }
            current = classes.get(inner.outerClass().orElseThrow().asInternalName());
            if (current == null) {
                return false;
            }
        }
    }

    /**
     * Finds the member-class entry describing the class model itself.
     *
     * @param model class model to inspect
     * @return matching entry, or {@code null} for a top-level class
     */
    @Nullable
    private static InnerClassInfo ownInnerClass(@NotNull final ClassModel model) {
        final InnerClassesAttribute attribute = model.findAttribute(Attributes.innerClasses()).orElse(null);
        if (attribute == null) {
            return null;
        }
        final String ownName = model.thisClass().asInternalName();
        for (final InnerClassInfo candidate : attribute.classes()) {
            if (ownName.equals(candidate.innerClass().asInternalName())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Classifies stability with internal status taking precedence over experimental status.
     *
     * @param data accessible class to classify
     * @param classes all parsed classes
     * @param packages package-level statuses
     * @return effective stability
     */
    @NotNull
    private static Stability stability(@NotNull final ClassData data,
                                       @NotNull final Map<String, ClassData> classes,
                                       @NotNull final Map<String, PackageStatus> packages) {
        final String packageName = packageName(data.binaryName());
        final PackageStatus packageStatus = packages.getOrDefault(packageName, PackageStatus.NONE);
        boolean experimental = packageStatus.experimental();
        boolean internal = packageStatus.internal() || containsInternalSegment(packageName);
        ClassData current = data;
        while (current != null) {
            experimental |= hasAnnotation(current.model(), EXPERIMENTAL);
            internal |= hasAnnotation(current.model(), INTERNAL);
            current = enclosing(current, classes);
        }
        if (internal) {
            return Stability.INTERNAL;
        }
        return experimental ? Stability.EXPERIMENTAL : Stability.STABLE;
    }

    /**
     * Adds canonical type and member annotation lines not hidden by an experimental scope.
     *
     * @param data accessible declaring class
     * @param classes all parsed classes
     * @param packages package-level statuses
     * @param result destination set
     */
    private static void collectExperimentalElements(@NotNull final ClassData data,
                                                    @NotNull final Map<String, ClassData> classes,
                                                    @NotNull final Map<String, PackageStatus> packages,
                                                    @NotNull final Set<String> result) {
        final String packageName = packageName(data.binaryName());
        final PackageStatus packageStatus = packages.getOrDefault(packageName, PackageStatus.NONE);
        final boolean enclosingExperimental = hasMarkedEnclosing(data, classes, EXPERIMENTAL);
        final boolean internal = stability(data, classes, packages) == Stability.INTERNAL;
        if (!internal && !packageStatus.experimental() && !enclosingExperimental
                && hasAnnotation(data.model(), EXPERIMENTAL)) {
            result.add("type " + data.binaryName());
        }
        final boolean declaringScopeExperimental = packageStatus.experimental() || enclosingExperimental
                || hasAnnotation(data.model(), EXPERIMENTAL);
        if (internal || declaringScopeExperimental) {
            return;
        }
        for (final FieldModel field : data.model().fields()) {
            if (hasPublicOrProtected(field.flags().flagsMask()) && hasAnnotation(field, EXPERIMENTAL)) {
                result.add("member " + data.binaryName() + "#" + field.fieldName().stringValue());
            }
        }
        for (final MethodModel method : data.model().methods()) {
            if (hasPublicOrProtected(method.flags().flagsMask()) && hasAnnotation(method, EXPERIMENTAL)) {
                result.add("member " + data.binaryName() + "#" + method.methodName().stringValue()
                        + method.methodType().stringValue());
            }
        }
    }

    /**
     * Detects a nested type whose only stability marker is attached directly to an enclosing type.
     *
     * @param data accessible class under consideration
     * @param classes all parsed classes
     * @param packages package-level statuses
     * @return whether the nested class needs its own compatibility exclusion marker
     */
    private static boolean isUnannotatedMarkedNestedType(@NotNull final ClassData data,
                                                         @NotNull final Map<String, ClassData> classes,
                                                         @NotNull final Map<String, PackageStatus> packages) {
        if (ownInnerClass(data.model()) == null
                || hasAnnotation(data.model(), EXPERIMENTAL)
                || hasAnnotation(data.model(), INTERNAL)) {
            return false;
        }
        final String packageName = packageName(data.binaryName());
        final PackageStatus packageStatus = packages.getOrDefault(packageName, PackageStatus.NONE);
        if (packageStatus.experimental() || packageStatus.internal() || containsInternalSegment(packageName)) {
            return false;
        }
        return hasMarkedEnclosing(data, classes, EXPERIMENTAL) || hasMarkedEnclosing(data, classes, INTERNAL);
    }

    /**
     * Tests direct annotations on enclosing member classes without consulting package status.
     *
     * @param data nested class whose enclosing chain is inspected
     * @param classes all parsed classes
     * @param descriptor annotation descriptor
     * @return whether an enclosing class directly carries the marker
     */
    private static boolean hasMarkedEnclosing(@NotNull final ClassData data,
                                              @NotNull final Map<String, ClassData> classes,
                                              @NotNull final String descriptor) {
        ClassData current = enclosing(data, classes);
        while (current != null) {
            if (hasAnnotation(current.model(), descriptor)) {
                return true;
            }
            current = enclosing(current, classes);
        }
        return false;
    }

    /**
     * Resolves the immediate enclosing member class.
     *
     * @param data nested class candidate
     * @param classes all parsed classes
     * @return enclosing class data, or {@code null} for top-level, local and missing classes
     */
    @Nullable
    private static ClassData enclosing(@NotNull final ClassData data,
                                       @NotNull final Map<String, ClassData> classes) {
        final InnerClassInfo inner = ownInnerClass(data.model());
        if (inner == null || inner.outerClass().isEmpty() || inner.innerName().isEmpty()) {
            return null;
        }
        return classes.get(inner.outerClass().orElseThrow().asInternalName());
    }

    /**
     * Tests both class-retained and runtime-retained declaration annotation attributes.
     *
     * @param element attributed class, field or method
     * @param descriptor annotation descriptor
     * @return whether the element directly carries the annotation
     */
    private static boolean hasAnnotation(@NotNull final AttributedElement element,
                                         @NotNull final String descriptor) {
        final RuntimeInvisibleAnnotationsAttribute invisible =
                element.findAttribute(Attributes.runtimeInvisibleAnnotations()).orElse(null);
        if (invisible != null && containsAnnotation(invisible.annotations(), descriptor)) {
            return true;
        }
        final RuntimeVisibleAnnotationsAttribute visible =
                element.findAttribute(Attributes.runtimeVisibleAnnotations()).orElse(null);
        return visible != null && containsAnnotation(visible.annotations(), descriptor);
    }

    /**
     * Searches an annotation attribute by descriptor.
     *
     * @param annotations annotations in class-file order
     * @param descriptor descriptor to locate
     * @return whether the descriptor occurs
     */
    private static boolean containsAnnotation(@NotNull final List<Annotation> annotations,
                                              @NotNull final String descriptor) {
        return annotations.stream().anyMatch(annotation -> descriptor.equals(annotation.className().stringValue()));
    }

    /**
     * Tests whether flags expose an element to protected API comparison.
     *
     * @param flags class-file access mask
     * @return whether public or protected is set
     */
    private static boolean hasPublicOrProtected(final int flags) {
        return (flags & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) != 0;
    }

    /**
     * Tests the enum declaration shape while excluding constant-specific body classes.
     *
     * @param model class model to inspect
     * @return whether the model is an enum declaration
     */
    private static boolean isEnum(@NotNull final ClassModel model) {
        return (model.flags().flagsMask() & ClassFile.ACC_ENUM) != 0
                && model.superclass().map(entry -> "java/lang/Enum".equals(entry.asInternalName())).orElse(false);
    }

    /**
     * Returns a class's binary package name.
     *
     * @param binaryName binary class name
     * @return package name, or the empty string for the unnamed package
     */
    @NotNull
    private static String packageName(@NotNull final String binaryName) {
        final int separator = binaryName.lastIndexOf('.');
        return separator < 0 ? "" : binaryName.substring(0, separator);
    }

    /**
     * Renders a permitted subtype relative to its sealed declaration's package when possible.
     *
     * @param binaryName permitted subtype binary name
     * @param packageName sealed declaration package
     * @return relative or fully qualified binary name
     */
    @NotNull
    private static String relativeBinaryName(@NotNull final String binaryName,
                                             @NotNull final String packageName) {
        final String prefix = packageName.isEmpty() ? "" : packageName + ".";
        return binaryName.startsWith(prefix) ? binaryName.substring(prefix.length()) : binaryName;
    }

    /**
     * Tests package segments rather than matching the word as a substring.
     *
     * @param packageName package name
     * @return whether one segment is exactly {@code internal}
     */
    private static boolean containsInternalSegment(@NotNull final String packageName) {
        for (final String segment : packageName.split("\\.")) {
            if ("internal".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Classifies compatibility treatment of an accessible declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Stability {

        /**
         * Included in the compatibility contract.
         */
        STABLE,

        /**
         * Excluded until its experimental marker is removed.
         */
        EXPERIMENTAL,

        /**
         * Excluded as implementation detail.
         */
        INTERNAL
    }

    /**
     * Describes one accessible sealed declaration and its permitted classes.
     *
     * @param module declaring module artifact id
     * @param binaryName binary class name
     * @param permitted permitted binary names in class-file attribute order, relative to the declaring package
     * @param stability effective compatibility treatment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SealedType(@NotNull String module, @NotNull String binaryName,
                             @NotNull @Unmodifiable List<String> permitted, @NotNull Stability stability) {

        /**
         * Rejects nulls and copies the permitted-name list.
         *
         * @throws NullPointerException if any component or permitted name is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SealedType {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(binaryName, "binaryName");
            permitted = List.copyOf(Objects.requireNonNull(permitted, "permitted"));
            Objects.requireNonNull(stability, "stability");
        }
    }

    /**
     * Describes one accessible enum declaration and its declared constants.
     *
     * @param module declaring module artifact id
     * @param binaryName binary class name
     * @param constants enum constants in class-file field order
     * @param diagnosticCode whether the enum directly implements the diagnostic-code interface
     * @param stability effective compatibility treatment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record EnumType(@NotNull String module, @NotNull String binaryName,
                           @NotNull @Unmodifiable List<String> constants, boolean diagnosticCode,
                           @NotNull Stability stability) {

        /**
         * Rejects nulls and copies the constant-name list.
         *
         * @throws NullPointerException if any reference component or constant name is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EnumType {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(binaryName, "binaryName");
            constants = List.copyOf(Objects.requireNonNull(constants, "constants"));
            Objects.requireNonNull(stability, "stability");
        }
    }

    /**
     * Carries one parsed class and its reactor ownership through the scan.
     *
     * @param module declaring module
     * @param binaryName binary class name
     * @param model parsed class model
     * @param packageInfo whether the class records package annotations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ClassData(@NotNull String module, @NotNull String binaryName, @NotNull ClassModel model,
                             boolean packageInfo) {
    }

    /**
     * Carries direct package stability annotations.
     *
     * @param experimental whether the package is experimental
     * @param internal whether the package is internal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PackageStatus(boolean experimental, boolean internal) {

        /**
         * Package without either marker.
         */
        private static final PackageStatus NONE = new PackageStatus(false, false);
    }
}
