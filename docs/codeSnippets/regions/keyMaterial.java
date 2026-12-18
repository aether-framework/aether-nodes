final ToolInstallation compiler = probe.find(ToolKind.CC);
return compiler == null ? "none" : compiler.fingerprint();
