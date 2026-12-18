final Fixture fixture = Fixture.parse("""
        port =
              ^ error[PARSE_MISSING]: expected a value
        """);
final FixtureAnnotation annotation = fixture.single().annotations().getFirst();
