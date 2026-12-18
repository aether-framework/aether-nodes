final Directive<TextDirectiveContext> expand = (context, line) -> {
    final ExpandedText text = context.expand(line.argument(), Set.of());
    if (text.text().isEmpty()) {
        final ErrorReported proof = context.diagnostics().error(
                line.nameSpan(), "expand needs text");
        return new DirectiveOutcome.Failed(proof);
    }
    return new DirectiveOutcome.EmitText(text.text(), text.span());
};
return expand;
