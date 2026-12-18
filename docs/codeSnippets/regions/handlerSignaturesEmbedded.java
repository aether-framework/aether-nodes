Objects.requireNonNull(sources, "sources");
Objects.requireNonNull(host, "host");
Objects.requireNonNull(hostReport, "hostReport");
final SignatureResult<CompiledMethod> result = COMPILER.method(
        SignatureInput.of(sources, host, start, end), SignatureContext.none());
for (final Diagnostic diagnostic : result.diagnostics()) {
    hostReport.accept(diagnostic);
}
return result.value();
