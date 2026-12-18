final ToolResult result = CThroughToolchain.executable(
        c, names.build(), context.sources(), executable, context.cancellation());
context.diagnostics().emitAll(result.diagnostics());
if (result instanceof ToolResult.Succeeded) {
    final OutputPath output = OutputPath.of(stem + ".bin");
    context.outputs().write(output, Files.readAllBytes(executable));
    context.artifact(output, OutputKind.EXECUTABLE);
}
