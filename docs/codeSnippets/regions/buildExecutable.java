final CUnit unit = CUnit.of("hello.c", "#include <stdio.h>\nint main(void) { puts(\"hello\"); return 0; }\n");
final ToolResult result = CBuild.detect().executable(unit, output);
return switch (result) {
    case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().getFirst().getFileName();
    case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
    case ToolResult.Crashed crashed -> "the compiler crashed";
    case ToolResult.Unavailable unavailable -> "no usable C compiler";
};
