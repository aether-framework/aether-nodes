final Diagnostics diagnostics = Diagnostics.create();
try {
    return Outcome.<String>capture(diagnostics, () -> {
        diagnostics.error("missing result");
        return null;
    }).valueOrThrow();
} catch (final DiagnosticException exception) {
    return exception.getMessage();
}
