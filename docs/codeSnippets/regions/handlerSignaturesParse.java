Objects.requireNonNull(signature, "signature");
Objects.requireNonNull(errors, "errors");
final SignatureResult<CompiledMethod> result =
        COMPILER.method(SignatureInput.of(signature), SignatureContext.none());
if (!result.diagnostics().isEmpty()) {
    ShortRenderer.standard().renderAll(result.diagnostics(),
            Objects.requireNonNull(result.sourceMap(), "diagnostic source map"), errors);
}
@Nullable final CompiledMethod value = result.value();
return value == null ? null : value.methodTypeDesc();
