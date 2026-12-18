final String program = "C:\\Program Files\\tool.exe";
final List<String> arguments = List.of("source file.c", "-DNAME=\"value\"");
final String line = WindowsCommandLine.commandLine(program, arguments);
final List<String> parsed = WindowsCommandLine.parse(line);
return parsed.equals(List.of(program, "source file.c", "-DNAME=\"value\""));
