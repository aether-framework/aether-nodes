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

package de.splatgames.aether.nodes.jvm.output;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.constant.ClassDesc;
import java.time.Instant;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable reproducible jar specifications and all validation boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarSpecTest {

    @Test
    @DisplayName("reproducible defaults use the minimum timestamp, compression, and empty collections")
    void hasReproducibleDefaults() {
        final JarSpec spec = JarSpec.reproducible();

        assertThat(spec.timestamp()).isEqualTo(Instant.parse("1980-01-01T00:00:02Z"));
        assertThat(spec.compressed()).isTrue();
        assertThat(spec.manifestAttributes()).isEmpty();
        assertThat(spec.resourcePaths()).isEmpty();
        assertThat(spec.resource("missing")).isNull();
    }

    @Test
    @DisplayName("resource contract does not promise a new object for an unknown path")
    void resourceContractAllowsUnknownPathsToReturnNull() throws IOException {
        final Annotation contract;
        try (InputStream input = Objects.requireNonNull(JarSpec.class.getResourceAsStream("JarSpec.class"))) {
            final MethodModel resource = ClassFile.of().parse(input.readAllBytes()).methods().stream()
                    .filter(method -> method.methodName().stringValue().equals("resource"))
                    .findFirst()
                    .orElseThrow();
            contract = resource.findAttribute(Attributes.runtimeInvisibleAnnotations()).orElseThrow().annotations()
                    .stream()
                    .filter(annotation -> annotation.classSymbol()
                            .equals(ClassDesc.of("org.jetbrains.annotations.Contract")))
                    .findFirst()
                    .orElseThrow();
        }

        assertThat(contract.elements())
                .extracting(element -> element.name().stringValue())
                .contains("pure")
                .doesNotContain("value");
    }

    @Test
    @DisplayName("normalizes timestamps by clamping, dropping nanos, and flooring odd seconds")
    void normalizesTimestamps() {
        assertThat(JarSpec.reproducible().withTimestamp(Instant.EPOCH).timestamp())
                .isEqualTo(Instant.parse("1980-01-01T00:00:02Z"));
        assertThat(JarSpec.reproducible()
                .withTimestamp(Instant.parse("2000-01-01T00:00:01.999Z")).timestamp())
                .isEqualTo(Instant.parse("2000-01-01T00:00:00Z"));
        assertThat(JarSpec.reproducible().withTimestamp(Instant.MAX).timestamp())
                .isEqualTo(Instant.parse("2099-12-31T23:59:58Z"));
        assertThat(JarSpec.reproducible()
                .withTimestamp(Instant.parse("2099-12-31T23:59:59Z")).timestamp())
                .isEqualTo(Instant.parse("2099-12-31T23:59:58Z"));
    }

    @Test
    @DisplayName("accepts a 70-character manifest attribute name and rejects 71 characters")
    void validatesAttributeNameLength() {
        final String accepted = "A" + "b".repeat(69);
        final String rejected = "A" + "b".repeat(70);
        assertThat(JarSpec.reproducible().withManifestAttribute(accepted, "v").manifestAttributes())
                .containsEntry(accepted, "v");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute(rejected, "v"))
                .withMessage("manifest attribute name \"" + rejected
                        + "\" is invalid: expected 1..70 ASCII letters, digits, '_' or '-' starting alphanumeric");
    }

    @Test
    @DisplayName("rejects malformed and generated manifest attribute names")
    void rejectsInvalidAttributeNames() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("_x", "v"))
                .withMessage("manifest attribute name \"_x\" is invalid: expected 1..70 ASCII letters, digits,"
                        + " '_' or '-' starting alphanumeric");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("Manifest-Version", "2"))
                .withMessage("Manifest-Version is written automatically");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("manifest-version", "2"))
                .withMessage("Manifest-Version is written automatically");
    }

    @Test
    @DisplayName("accepts a 65535-unit manifest value and rejects 65536 units")
    void validatesAttributeValueLength() {
        assertThat(JarSpec.reproducible().withManifestAttribute("X", "a".repeat(65_535)).manifestAttributes())
                .containsEntry("X", "a".repeat(65_535));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a".repeat(65_536)))
                .withMessage("manifest attribute value is longer than 65535 characters");
    }

    @Test
    @DisplayName("rejects CR, LF, NUL, and unpaired surrogates in manifest values")
    void rejectsMalformedAttributeValues() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a\rb"))
                .withMessage("manifest attribute value contains CR, LF or NUL");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a\nb"))
                .withMessage("manifest attribute value contains CR, LF or NUL");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a\0b"))
                .withMessage("manifest attribute value contains CR, LF or NUL");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a\ud800b"))
                .withMessage("manifest attribute value contains an unpaired surrogate");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withManifestAttribute("X", "a\udc00b"))
                .withMessage("manifest attribute value contains an unpaired surrogate");
    }

    @Test
    @DisplayName("case-insensitive attribute replacement keeps first spelling and position")
    void replacesAttributeWithoutReordering() {
        final JarSpec spec = JarSpec.reproducible()
                .withManifestAttribute("Main-Class", "a.Main")
                .withManifestAttribute("X-Value", "x")
                .withManifestAttribute("main-class", "b.Main");

        assertThat(spec.manifestAttributes().sequencedKeySet())
                .containsExactly("Main-Class", "X-Value");
        assertThat(spec.manifestAttributes())
                .containsEntry("Main-Class", "b.Main");
    }

    @Test
    @DisplayName("compression copies choose DEFLATED or STORED independently")
    void choosesCompression() {
        final JarSpec stored = JarSpec.reproducible().withCompression(false);
        assertThat(stored.compressed()).isFalse();
        assertThat(JarSpec.reproducible().compressed()).isTrue();
    }

    @Test
    @DisplayName("resources are naturally ordered and an exact path replaces its bytes")
    void ordersAndReplacesResources() {
        final JarSpec spec = JarSpec.reproducible()
                .withResource("z.txt", new byte[]{1})
                .withResource("a.txt", new byte[]{2})
                .withResource("z.txt", new byte[]{3});

        assertThat(spec.resourcePaths()).containsExactly("a.txt", "z.txt");
        assertThat(spec.resource("a.txt")).containsExactly(2);
        assertThat(spec.resource("z.txt")).containsExactly(3);
    }

    @Test
    @DisplayName("resource byte arrays are copied on input and output")
    void copiesResourceBytes() {
        final byte[] input = {1, 2, 3};
        final JarSpec spec = JarSpec.reproducible().withResource("a.txt", input);
        input[0] = 9;
        final byte[] first = spec.resource("a.txt");
        first[1] = 9;

        assertThat(spec.resource("a.txt")).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("resource copies retain independent snapshots of existing resources")
    void retainsIndependentResourceSnapshots() {
        final JarSpec first = JarSpec.reproducible().withResource("a.txt", new byte[]{1});
        final JarSpec replacement = first.withResource("a.txt", new byte[]{2});
        final JarSpec extended = first.withResource("b.txt", new byte[]{3});

        assertThat(first.resourcePaths()).containsExactly("a.txt");
        assertThat(first.resource("a.txt")).containsExactly(1);
        assertThat(replacement.resourcePaths()).containsExactly("a.txt");
        assertThat(replacement.resource("a.txt")).containsExactly(2);
        assertThat(extended.resourcePaths()).containsExactly("a.txt", "b.txt");
        assertThat(extended.resource("a.txt")).containsExactly(1);
    }

    @Test
    @DisplayName("validates the resource path length boundary")
    void validatesResourcePathLength() {
        final String accepted = "a".repeat(4_096);
        assertThat(JarSpec.reproducible().withResource(accepted, new byte[0]).resourcePaths())
                .containsExactly(accepted);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withResource("a".repeat(4_097), new byte[0]))
                .withMessageStartingWith("resource path \"")
                .withMessageEndingWith("\" is invalid: more than 4096 UTF-16 units");
    }

    @Test
    @DisplayName("rejects generated manifest paths and inconsistent manifest directory case")
    void reservesGeneratedManifest() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("META-INF/MANIFEST.MF", new byte[0]))
                .withMessage("path \"META-INF/MANIFEST.MF\" is reserved for the generated META-INF/MANIFEST.MF");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("meta-inf/MANIFEST.mf", new byte[0]))
                .withMessage("path \"meta-inf/MANIFEST.mf\" is reserved for the generated META-INF/MANIFEST.MF");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("META-INF/MANIFEST.MF/x", new byte[0]))
                .withMessage("path \"META-INF/MANIFEST.MF/x\" is reserved for the generated META-INF/MANIFEST.MF");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible().withResource("meta-inf/services/x", new byte[0]))
                .withMessage("path \"meta-inf/services/x\" conflicts by letter case with \"META-INF/MANIFEST.MF\""
                        + " in directory \"META-INF\"");
        assertThat(JarSpec.reproducible()
                .withResource("META-INF/services/x", new byte[0]).resourcePaths())
                .containsExactly("META-INF/services/x");
    }

    @Test
    @DisplayName("rejects resource case and file-directory conflicts")
    void rejectsResourceConflicts() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("a/B.class", new byte[0])
                        .withResource("a/b.class", new byte[0]))
                .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("a/B.class/r.txt", new byte[0])
                        .withResource("a/B.class", new byte[0]))
                .withMessage("path \"a/B.class\" is a directory of \"a/B.class/r.txt\"");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JarSpec.reproducible()
                        .withResource("a/B.class", new byte[0])
                        .withResource("a/B.class/r.txt", new byte[0]))
                .withMessage("path \"a/B.class/r.txt\" lies below the file \"a/B.class\"");
    }

    @Test
    @DisplayName("equality is structural and sensitive to attribute order")
    void comparesStructurally() {
        final JarSpec left = JarSpec.reproducible()
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2")
                .withResource("x", new byte[]{3});
        final JarSpec same = JarSpec.reproducible()
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2")
                .withResource("x", new byte[]{3});
        final JarSpec reordered = JarSpec.reproducible()
                .withManifestAttribute("B", "2")
                .withManifestAttribute("A", "1")
                .withResource("x", new byte[]{3});

        assertThat(left).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(left).isNotEqualTo(reordered);
    }

    @Test
    @DisplayName("hashes specs apart when resource content or attribute order differs")
    void hashesDistinguishingState() {
        final JarSpec base = JarSpec.reproducible()
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2")
                .withResource("x", new byte[]{3});
        final JarSpec differentBytes = JarSpec.reproducible()
                .withManifestAttribute("A", "1")
                .withManifestAttribute("B", "2")
                .withResource("x", new byte[]{4});
        final JarSpec reordered = JarSpec.reproducible()
                .withManifestAttribute("B", "2")
                .withManifestAttribute("A", "1")
                .withResource("x", new byte[]{3});

        assertThat(base.hashCode()).isNotEqualTo(differentBytes.hashCode());
        assertThat(base.hashCode()).isNotEqualTo(reordered.hashCode());
    }

    @Test
    @DisplayName("returns a bounded literal summary")
    void summarizesCounts() {
        final JarSpec spec = JarSpec.reproducible()
                .withManifestAttribute("Main-Class", "a.Main")
                .withResource("a.txt", new byte[]{1});

        assertThat(spec).hasToString("JarSpec[timestamp=1980-01-01T00:00:02Z, compressed=true, "
                + "manifestAttributes=1, resources=1]");
    }

    @Test
    @DisplayName("returned manifest and path collections are unmodifiable")
    void returnsUnmodifiableCollections() {
        final JarSpec spec = JarSpec.reproducible()
                .withManifestAttribute("X", "v")
                .withResource("a", new byte[0]);

        assertThatThrownBy(() -> spec.manifestAttributes().put("Y", "v"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> spec.resourcePaths().add("b"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects null parameters with their parameter names")
    void rejectsNulls() {
        final JarSpec spec = JarSpec.reproducible();
        assertThatNullPointerException().isThrownBy(() -> spec.withTimestamp(null)).withMessage("instant");
        assertThatNullPointerException()
                .isThrownBy(() -> spec.withManifestAttribute(null, "v"))
                .withMessage("name");
        assertThatNullPointerException()
                .isThrownBy(() -> spec.withManifestAttribute("X", null))
                .withMessage("value");
        assertThatNullPointerException()
                .isThrownBy(() -> spec.withResource(null, new byte[0]))
                .withMessage("path");
        assertThatNullPointerException()
                .isThrownBy(() -> spec.withResource("a", null))
                .withMessage("bytes");
        assertThatNullPointerException().isThrownBy(() -> spec.resource(null)).withMessage("path");
    }
}
