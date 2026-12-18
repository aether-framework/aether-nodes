final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().method("void send(Strng value)");
if (result.hasErrors()) {
    final String code = result.diagnostics().codeIds().getFirst();
    // code -> AN1075
}
