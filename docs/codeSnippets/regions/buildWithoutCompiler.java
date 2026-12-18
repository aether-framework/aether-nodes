final Path missing = Path.of("missing-toolchain").toAbsolutePath();
final ToolchainProbe probe = ToolchainProbe.system()
        .withConfigured(ToolKind.CLANG, missing.resolve("clang"))
        .withConfigured(ToolKind.GCC, missing.resolve("gcc"))
        .withConfigured(ToolKind.CC, missing.resolve("cc"));
final CUnit unit = CUnit.of("answer.c", "int main(void) { return 42; }\n");
final ToolResult result = CBuild.detect(probe).executable(unit, Path.of("answer"));
final Diagnostic diagnostic = result.diagnostics().getFirst();
final String message = diagnostic.message().toPlainString().replace("`", "");
return diagnostic.code().id() + " " + message;
