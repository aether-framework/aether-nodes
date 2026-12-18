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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies condition-evaluator callback typing and invocation with an engine-specific context subtype.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionEvaluatorTest {

    @Test
    @DisplayName("a general evaluator handles an engine-specific context through a contravariant target")
    void generalEvaluatorHandlesSpecificContext() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if on"));
        final DirectiveLine line = DirectiveLine.of(unit, unit.span(0, 6), unit.span(1, 3));
        final DirectiveTest.TestContext context = new DirectiveTest.TestContext(unit, Diagnostics.create());
        final ConditionEvaluator<DirectiveContext> evaluator = (current, currentLine) ->
                Condition.of("on".equals(currentLine.argumentText()));
        final ConditionEvaluator<? super DirectiveTest.TestContext> target = evaluator;

        final Condition result = target.evaluate(context, line);
        context.diagnostics().finish();

        assertThat(result).isInstanceOf(Condition.True.class);
    }
}
