final Directive<DirectiveContext> echo = (context, line) -> {
    if (line.argument().length() == 0) {
        final ErrorReported proof = context.diagnostics().error(
                line.nameSpan(), "echo needs text");
        return new DirectiveOutcome.Failed(proof);
    }
    return new DirectiveOutcome.EmitCopy(line.argument());
};
return echo;
