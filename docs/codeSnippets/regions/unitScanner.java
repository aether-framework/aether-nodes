final UnitScanner scanner = (unit, resolver, diagnostics) -> {
    final SortedSet<UnitId> dependencies = new java.util.TreeSet<>();
    for (final String line : unit.text().asString().lines().toList()) {
        if (!line.startsWith("import ")) {
            continue;
        }
        final UnitId dependency = resolver.resolve(unit, line.substring("import ".length()));
        if (dependency != null) {
            dependencies.add(dependency);
        }
    }
    return dependencies;
};
return scanner;
