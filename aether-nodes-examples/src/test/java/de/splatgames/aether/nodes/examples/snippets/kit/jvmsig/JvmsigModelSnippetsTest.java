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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies the values shown beside the compiled JVM-signature snippet models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmsigModelSnippetsTest {

    @Test
    @DisplayName("snippet comments match the models they return")
    void commentsMatchReturnedModels() {
        final List<ClassType> memberTypes = JvmsigModelSnippets.memberTypes();

        assertAll(
                () -> assertEquals("(Ljava/util/List;)V", JvmsigModelSnippets.methodModel().descriptorString()),
                () -> assertEquals(
                        "<T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;)V",
                        JvmsigModelSnippets.methodModel().signatureAttribute()),
                () -> assertEquals(
                        "Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;",
                        memberTypes.getFirst().signatureString()),
                () -> assertEquals("Lcom/example/E<Ljava/lang/String;>.Inner;", memberTypes.get(1).signatureString()),
                () -> assertEquals("(Lcom/example/E;I)V", JvmsigModelSnippets.innerConstructor().descriptorString()),
                () -> assertNull(JvmsigModelSnippets.innerConstructor().signatureAttribute()),
                () -> assertEquals(
                        "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;",
                        JvmsigModelSnippets.classHeader().signatureAttribute()));
    }
}
