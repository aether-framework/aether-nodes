final SignaturePrintOptions binary = SignaturePrintOptions.defaults()
        .withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR);
final String text = SignaturePrinter.type(ClassDesc.of("java.util.Map$Entry"), binary);
// text -> java.util.Map$Entry
