final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
if (clang == null) {
    return "no clang installation";
}
return clang.version().number() + " " + clang.executable();
