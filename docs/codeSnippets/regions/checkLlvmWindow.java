final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
if (clang == null) {
    return "no clang installation";
}
final Diagnostic problem = LlvmWindow.supported().check(clang);
return problem == null
        ? "LLVM " + clang.version().llvmMajor().getAsInt() + " is supported"
        : problem.message().toPlainString();
