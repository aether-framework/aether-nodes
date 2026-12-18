final SignatureResult<String> result = SignaturePrinter.methodSignature(
        "(TT;", null, SignaturePrintOptions.defaults());
final String code = result.diagnostics().codeIds().getFirst();
// code -> AN1096
