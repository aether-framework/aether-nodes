final ProceduralTextMacro upper = ProceduralTextMacro.of("upper", (invocation, out) -> {
    if (invocation.arguments().size() != 1) {
        final ErrorReported proof = invocation.context().diagnostics().error(
                invocation.callSite(), "upper expects one argument");
        return new MacroResult.Failed(proof);
    }
    out.checkpoint();
    out.text(invocation.argumentText(0).toUpperCase(Locale.ROOT));
    return MacroResult.expanded();
});
return upper;
