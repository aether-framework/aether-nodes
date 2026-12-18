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
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the JVM-signature diagnostic declarations and allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KitJvmsigCodesTest {

    @Test
    @DisplayName("the code space and lock file contain every declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                KitJvmsigCodes.class,
                Path.of("src/test/resources/aether-codes/AN/KitJvmsigCodes.codes"),
                new CodeRange(1060, 1099, "kit-jvmsig"));
    }

    @Test
    @DisplayName("ids severities summaries and wire strings are stable")
    void exposesStableCodeMetadata() {
        assertThat(List.of(KitJvmsigCodes.values()).stream().map(KitJvmsigCodes::id)).containsExactly(
                "AN1060", "AN1061", "AN1062", "AN1063", "AN1064", "AN1065",
                "AN1066", "AN1067", "AN1069", "AN1070", "AN1071", "AN1072",
                "AN1075", "AN1076", "AN1077", "AN1078", "AN1079", "AN1080",
                "AN1081", "AN1082", "AN1083", "AN1084", "AN1085", "AN1086",
                "AN1087", "AN1088", "AN1089", "AN1090", "AN1091", "AN1092", "AN1093", "AN1094",
                "AN1096", "AN1097", "AN1098", "AN1099");
        assertThat(List.of(KitJvmsigCodes.values()).stream().map(KitJvmsigCodes::summary)).containsExactly(
                "void outside the return position",
                "variable arity parameter is not last",
                "array brackets after a variable arity parameter",
                "primitive type used as a type argument",
                "diamond in a signature",
                "wildcard outside a type argument",
                "word cannot be used as a name",
                "signature feature rejected by policy",
                "too many array dimensions",
                "too many parameter slots",
                "trailing input after the signature",
                "signature text is too long",
                "type name cannot be resolved",
                "class assumed without oracle confirmation",
                "simple type name is ambiguous",
                "wrong number of type arguments",
                "type variable with type arguments",
                "qualified type variable",
                "member type does not exist",
                "static member selected from a parameterized type",
                "duplicate type parameter",
                "cyclic type parameter bounds",
                "class bound after the first bound",
                "bound kind unknown",
                "type variable bound followed by more bounds",
                "array or primitive type used as a bound",
                "type arguments on a package name",
                "constructor shape unknown",
                "local or anonymous class constructor",
                "constructor name differs from the class",
                "type cannot be thrown",
                "invalid receiver parameter",
                "malformed JVM signature",
                "type cannot be a supertype",
                "supertype of the wrong kind",
                "superinterface listed twice");
        assertThat(List.of(KitJvmsigCodes.values()).stream().map(KitJvmsigCodes::defaultSeverity)).containsExactly(
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING,
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.WARNING,
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR);
        for (final KitJvmsigCodes code : KitJvmsigCodes.values()) {
            assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK);
            assertThat(code.toString()).isEqualTo(code.id());
        }
    }
}
