final String input = "# server\n[server]\nport   =   80\n\n\n\nhost = x\n";
final FormatResult result = LineConfigFormatter.formatter()
        .format(LineConfigFormatter.reparse(input));
return result.text();
