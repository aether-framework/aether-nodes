final Fixture fixture = Fixture.parse("""
        //- /main.tiny role:source
        include helper
        //- /helper.tiny
        value = 42
        """);
final FixtureFile helper = fixture.file("/helper.tiny");
