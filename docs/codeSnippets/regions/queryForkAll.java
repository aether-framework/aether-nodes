final List<Integer> values = context.forkAll(PARSE_FILE, List.of("a.cfg", "b.cfg"));
return values.get(0) + values.get(1);
