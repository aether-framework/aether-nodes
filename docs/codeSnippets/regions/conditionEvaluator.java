final ConditionEvaluator<DirectiveContext> evaluator = (context, line) -> {
    return switch (line.argumentText()) {
        case "on" -> Condition.of(true);
        case "off" -> Condition.of(false);
        default -> {
            final ErrorReported proof = context.diagnostics().error(
                    PreprocessCodes.INVALID_CONDITION,
                    line.argument(),
                    Arg.text("detail", "expected on or off, found " + line.argumentText()));
            yield new Condition.Invalid(proof);
        }
    };
};
return evaluator;
