final String smaller = "x + ".repeat(1_000) + "x";
final String larger = "x + ".repeat(16_000) + "x";
final CpuGrowth growth = CpuGrowth.measure(
        () -> DumpSnippets.parseTiny(smaller),
        () -> DumpSnippets.parseTiny(larger));
if (growth.ratio() >= 64.0) {
    throw new AssertionError("parsing sixteen times as much text: " + growth);
}
