final List<String> arguments = List.of("-cp", "application classes", "example.Main");
final String text = ArgumentFiles.javaArgumentFile(arguments);
Files.writeString(file, text, StandardCharsets.UTF_8);
return List.of(javaExecutable, "@" + file);
