final List<String> arguments = List.of("-o", "output file.o", "source file.c");
final String text = ArgumentFiles.gnuResponseFile(arguments);
Files.writeString(file, text, StandardCharsets.UTF_8);
return List.of("@" + file);
