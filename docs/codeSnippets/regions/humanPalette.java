final Palette palette = role -> role == StyleRole.ERROR ? "1;35" : "";
return HumanRenderer.builder().color(ColorMode.ALWAYS).palette(palette).build()
        .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
