final String best = EditDistance.bestMatch("prot", List.of("port", "protocol"));
final List<String> ranked = EditDistance.rank(
        "prot", List.of("protocol", "port", "host"), value -> value, 2);
return best + " " + ranked;
