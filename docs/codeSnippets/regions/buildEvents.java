final StringWriter out = new StringWriter();
final BuildEventWriter events = BuildEventWriter.of(out);
final UnitId unit = new UnitId("src", "Main.calc");
events.artifact(OutputPath.of("classes/Main.class"), unit, OutputKind.CLASS);
events.unit(new UnitReport(
        unit,
        de.splatgames.aether.nodes.driver.build.UnitStatus.COMPILED,
        java.util.List.of(new RebuildReason.NoEntry()),
        Duration.ZERO));
events.timing("compile", Duration.ofNanos(25_000L));
events.exit(ExitCode.SUCCESS);
return out.toString();
