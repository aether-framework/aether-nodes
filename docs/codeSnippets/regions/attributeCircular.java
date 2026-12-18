final Map<String, String> next = Map.of("A", "B", "B", "C", "C", "A");
final Map<String, Integer> seed = Map.of("A", 1, "B", 5, "C", 3);
final Attribute<String, Integer> maximum = Attribute.circular(
        "maximum", 0,
        (self, node) -> Math.max(seed.get(node), self.get(next.get(node))));
return maximum.get("A");
