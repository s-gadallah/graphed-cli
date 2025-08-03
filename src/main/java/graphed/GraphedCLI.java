package graphed;

import picocli.CommandLine;

@CommandLine.Command(
        name = "graphed-cli",
        mixinStandardHelpOptions = true,
        version = "1.0",
        description = "CLI for reporting test automation metrics to Grafana",
        subcommands = {PushMetricsCommand.class}
)
public class GraphedCLI {
    public static void main(String[] args) {
        int exitCode = new CommandLine(new GraphedCLI()).execute(args);
        System.exit(exitCode);
    }
}
