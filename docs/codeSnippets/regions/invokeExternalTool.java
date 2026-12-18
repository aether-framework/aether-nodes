final Invocation invocation = Invocation.builder(compiler)
        .arguments("-c", "-o", object.toString(), source.toString())
        .input(source)
        .output(object)
        .build();
final ToolResult result = InvocationRunner.builder().build().run(invocation);
return switch (result) {
    case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().size() + " file";
    case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
    case ToolResult.Crashed crashed -> "crashed";
    case ToolResult.Unavailable unavailable -> "missing " + unavailable.kind();
};
