@NotNull
public static Hygiene hygiene(@NotNull final HygieneTable table) {
    return HygienePolicy.mixedSite(
            Objects.requireNonNull(table, "table"),
            namespace -> namespace == MiniScopeGraph.Ns.LOCAL);
}
