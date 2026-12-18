final List<Invariant<String>> invariants = List.of(
        Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
        Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
        Invariants.total(DumpSnippets::parseTiny));
FuzzChecks.check(FuzzChecks.cap(raw, 4_096), invariants);
