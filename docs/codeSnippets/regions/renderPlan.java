final UnitId main = new UnitId("src", "main.calc");
final BuildPlan plan = new BuildPlan(List.of(
        new Job.Scan("scan:src:main.calc", main, List.of()),
        new Job.Compile(
                "compile:src:main.calc",
                List.of(main),
                List.of("scan:src:main.calc"))));
return plan.render();
