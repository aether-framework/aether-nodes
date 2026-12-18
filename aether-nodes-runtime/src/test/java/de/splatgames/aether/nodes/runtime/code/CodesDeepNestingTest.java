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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the evaluator boundary translates native overflow from deeply nested closure code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodesDeepNestingTest {

    @Test
    @Timeout(60)
    @DisplayName("one million nested blocks become a native-stack call-depth abort")
    void translatesDeepClosureNesting() {
        StatementCode nested = (frame, context) -> Completion.NORMAL;
        for (int depth = 0; depth < 1_000_000; depth++) {
            nested = Codes.block(nested);
        }
        final StatementCode program = nested;
        final SlotScope scope = SlotScope.function("deep");
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);

        try (Evaluator evaluator = Evaluator.builder().stackSize(1_048_576L).build()) {
            final EvaluationResult<Completion> result = evaluator.run(
                    context -> program.execute(frame, context));

            assertThat(result).isInstanceOf(EvaluationResult.Aborted.class);
            final EvaluationAbort abort = ((EvaluationResult.Aborted<Completion>) result).abort();
            assertAll(
                    () -> assertThat(abort).isInstanceOf(CallDepthExceeded.class),
                    () -> assertThat(((CallDepthExceeded) abort).nativeStack()).isTrue());
        }
    }
}
