package graphed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.InfluxDBClientFactory;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.client.write.Point;
import org.w3c.dom.*;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;

@Command(name = "push-metrics", description = "Push test metrics to Grafana/InfluxDB")
public class PushMetricsCommand implements Runnable {

    @Parameters(index = "0", description = "Path to JSON result file", arity = "0..1")
    private String jsonFile;

    @Option(names = "--suite", description = "Test suite name")
    private String suite;

    @Option(names = "--passed", description = "Number of passed tests")
    private Integer passed;

    @Option(names = "--failed", description = "Number of failed tests")
    private Integer failed;

    @Option(names = "--duration", description = "Test duration in seconds")
    private Double duration;

    @Option(names = "--from-junit", description = "Path to JUnit XML report")
    private String junitReport;

    @Option(names = "--from-cucumber", description = "Path to Cucumber JSON report")
    private String cucumberReport;

    @Option(names = "--from-testng", description = "Path to TestNG XML report")
    private String testngReport;

    @Option(names = "--from-allure", description = "Path to Allure results directory")
    private String allureResultsDir;

    @Option(names = "--from-folder", description = "Folder with multiple report files")
    private String reportFolder;

    @Option(names = "--source", description = "Source label override (e.g. junit, cucumber)")
    private String source;

    @Option(names = "--real", description = "Send data to InfluxDB instead of simulating")
    private boolean real = false;

    @Option(names = "--tags", description = "Comma-separated key=value tags", split = ",")
    private Map<String, String> tags;

    @Option(names = "--token", description = "InfluxDB token (or use INFLUXDB_TOKEN env var)")
    private String token;

    private static final String INFLUXDB_URL = "http://localhost:8086";
    private static final String ORG = "automation";
    private static final String BUCKET = "test-metrics";

    private final List<PreviewMetric> previews = new ArrayList<>();
    private final List<Point> points = new ArrayList<>();

    private String resolveToken() {
        if (token != null && !token.isBlank()) return token;
        String envToken = System.getenv("INFLUXDB_TOKEN");
        if (envToken == null || envToken.isBlank()) {
            throw new IllegalArgumentException("❌ InfluxDB token is missing. Provide --token or set INFLUXDB_TOKEN environment variable.");
        }
        return envToken;
    }

    @Override
    public void run() {
        try {
            // Validate for common CLI input errors
            if (hasConcatenatedFlags()) {
                System.err.println("❌ Error: Detected concatenated CLI flags without spaces. Please separate options with spaces.");
                return;
            }

            // ✅ Validate for common CLI input errors (missing spaces)
            if (hasConcatenatedFlags()) {
                System.err.println("❌ Error: Detected concatenated CLI flags without spaces. Please separate options with spaces.");
                return;
            }

            if (reportFolder != null) {
                File[] files = new File(reportFolder).listFiles();
                if (files != null) {
                    List<String> failedFiles = new ArrayList<>();
                    for (File f : files) {
                        try {
                            if (f.getName().endsWith(".xml")) {
                                junitReport = f.getAbsolutePath();
                                parseJUnitReport();
                            } else if (f.getName().endsWith(".json")) {
                                cucumberReport = f.getAbsolutePath();
                                parseCucumberReport();
                            }
                        } catch (Exception ex) {
                            failedFiles.add(f.getName());
                            System.err.println("❌ Failed to process file: " + f.getName() + " - " + ex.getMessage());
                            ex.printStackTrace(System.err);
                        }
                    }
                    if (!failedFiles.isEmpty()) {
                        System.err.println("⚠️ Some files failed to process: " + String.join(", ", failedFiles));
                    }
                }
            } else if (junitReport != null) {
                parseJUnitReport();
            } else if (cucumberReport != null) {
                parseCucumberReport();
            } else if (testngReport != null) {
                parseTestNGReport();
            } else if (allureResultsDir != null) {
                parseAllureResults();
            } else {
                parseFromFlagsOrJson();
            }

            if (real) {
                try (InfluxDBClient client = InfluxDBClientFactory.create(INFLUXDB_URL, resolveToken().toCharArray(), ORG, BUCKET)) {
                    WriteApiBlocking writeApi = client.getWriteApiBlocking();
                    for (Point pt : points) writeApi.writePoint(pt);
                    System.out.println("* " + points.size() + " point(s) written to InfluxDB.\n");
                }
            }

            System.out.printf("%s Metrics (%d point(s)):%n", real ? "Pushed" : "Simulated", previews.size());
            System.out.printf("%-30s %-8s %-8s %-10s %-30s%n", "Test", "Passed", "Failed", "Duration", "Tags");
            for (PreviewMetric p : previews)
                System.out.printf("%-30s %-8d %-8d %-10.2f %-30s%n", p.test, p.passed, p.failed, p.duration, p.tags);

        } catch (Exception e) {
            System.err.println("❌ Failed to push metrics: " + e.getMessage());
            e.printStackTrace(System.err);
        }
    }

    // Detect common CLI user mistakes: missing space between argument and --real flag
    private boolean hasConcatenatedFlags() {
        if (jsonFile != null && jsonFile.contains("--real")) return true;
        if (junitReport != null && junitReport.contains("--real")) return true;
        if (cucumberReport != null && cucumberReport.contains("--real")) return true;
        if (testngReport != null && testngReport.contains("--real")) return true;
        if (allureResultsDir != null && allureResultsDir.contains("--real")) return true;
        if (tags != null) {
            for (String value : tags.values()) {
                if (value.contains("--real")) return true;
            }
        }
        return false;
    }

    private String getSourceOrDefault(String defaultSource) {
        return (source != null && !source.isEmpty()) ? source : defaultSource;
    }

    private void parseJUnitReport() throws Exception {
        File file = new File(junitReport);
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file);
        NodeList suites = doc.getElementsByTagName("testsuite");

        for (int i = 0; i < suites.getLength(); i++) {
            Element suite = (Element) suites.item(i);
            String suiteName = suite.getAttribute("name");

            NodeList testCases = suite.getElementsByTagName("testcase");
            for (int j = 0; j < testCases.getLength(); j++) {
                Element tc = (Element) testCases.item(j);

                String className = tc.getAttribute("classname");
                String testName = tc.getAttribute("name");

                // Get duration safely
                double duration = 0.0;
                String timeAttr = tc.getAttribute("time");
                if (timeAttr != null && !timeAttr.trim().isEmpty()) {
                    try {
                        duration = Double.parseDouble(timeAttr.trim());
                    } catch (NumberFormatException e) {
                        System.err.println("⚠️ Invalid testcase duration: '" + timeAttr + "'");
                    }
                }

                // Determine pass/fail
                boolean failed = false;
                NodeList children = tc.getChildNodes();
                for (int k = 0; k < children.getLength(); k++) {
                    Node node = children.item(k);
                    if (node instanceof Element) {
                        String tag = node.getNodeName();
                        if ("failure".equals(tag) || "error".equals(tag)) {
                            failed = true;
                            break;
                        }
                    }
                }

                int pass = failed ? 0 : 1;
                int fail = failed ? 1 : 0;

                Map<String, String> tagMap = new HashMap<>(tags != null ? tags : Map.of());
                tagMap.put("source", getSourceOrDefault("junit"));
                tagMap.put("classname", className);

                addPoint(suiteName, testName, pass, fail, duration, tagMap);
            }
        }
    }



    private void parseCucumberReport() throws Exception {
        String content = Files.readString(Paths.get(cucumberReport));
        JsonNode root = new ObjectMapper().readTree(content);

        for (JsonNode feature : root) {
            String featureName = feature.path("name").asText("UnknownFeature");
            String uri = feature.path("uri").asText("unknown.feature");

            for (JsonNode scenario : feature.path("elements")) {
                if (!scenario.has("steps")) continue;

                String scenarioName = scenario.path("name").asText("UnnamedScenario");
                String keyword = scenario.path("keyword").asText("Scenario");
                int line = scenario.path("line").asInt(-1);
                List<String> tagNames = new ArrayList<>();
                for (JsonNode tag : scenario.path("tags")) tagNames.add(tag.path("name").asText());
                String testName = String.format("%s → %s: %s [line %d]", featureName, keyword, scenarioName, line);

                boolean hasFailed = false;
                double durationSec = 0.0;
                for (JsonNode step : scenario.path("steps")) {
                    String status = step.path("result").path("status").asText();
                    durationSec += step.path("result").path("duration").asDouble(0) / 1_000_000_000.0;
                    if ("failed".equals(status)) hasFailed = true;
                }

                int passed = hasFailed ? 0 : 1;
                int failed = hasFailed ? 1 : 0;
                Map<String, String> localTags = new HashMap<>(tags != null ? tags : Map.of());
                localTags.put("feature_uri", uri);
                if (!tagNames.isEmpty()) localTags.put("tags", String.join(",", tagNames));
                localTags.put("source", getSourceOrDefault("cucumber"));

                addPoint(featureName, testName, passed, failed, durationSec, localTags);
            }
        }
    }

    private void parseTestNGReport() throws Exception {
        File file = new File(testngReport);
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file);
        NodeList suites = doc.getElementsByTagName("suite");

        for (int i = 0; i < suites.getLength(); i++) {
            Element suite = (Element) suites.item(i);
            String suiteName = suite.getAttribute("name");

            NodeList tests = suite.getElementsByTagName("test");
            for (int j = 0; j < tests.getLength(); j++) {
                Element test = (Element) tests.item(j);
                NodeList methods = test.getElementsByTagName("test-method");

                for (int k = 0; k < methods.getLength(); k++) {
                    Element method = (Element) methods.item(k);
                    if ("true".equals(method.getAttribute("is-config"))) continue;

                    String status = method.getAttribute("status");
                    String name = method.getAttribute("name");

                    double duration = 0.0;
                    String durationStr = method.getAttribute("duration-ms");
                    if (durationStr != null && !durationStr.trim().isEmpty()) {
                        try {
                            duration = Double.parseDouble(durationStr.trim()) / 1000.0;
                        } catch (NumberFormatException e) {
                            System.err.println("⚠️ Invalid duration-ms in TestNG method: '" + durationStr + "'");
                        }
                    }

                    int passed = "PASS".equalsIgnoreCase(status) ? 1 : 0;
                    int failed = "FAIL".equalsIgnoreCase(status) ? 1 : 0;
                    Map<String, String> tagMap = new HashMap<>(tags != null ? tags : Map.of());
                    tagMap.put("source", getSourceOrDefault("testng"));
                    addPoint(suiteName, name, passed, failed, duration, tagMap);
                }
            }
        }
    }


    private void parseAllureResults() throws Exception {
        File[] files = new File(allureResultsDir).listFiles((d, n) -> n.endsWith("-result.json"));
        if (files == null) return;

        ObjectMapper mapper = new ObjectMapper();
        for (File file : files) {
            JsonNode node = mapper.readTree(file);
            String testName = node.path("name").asText("Unknown");
            String status = node.path("status").asText("unknown");
            long start = node.path("start").asLong();
            long stop = node.path("stop").asLong();
            double duration = (stop - start) / 1000.0;

            int passed = 0, failed = 0;

            switch (status) {
                case "passed" -> passed = 1;
                case "failed", "broken" -> failed = 1;
                case "skipped", "unknown" -> {
                    // Don't count skipped/unknown, or maybe count as separate?
                    continue;
                }
            }

            Map<String, String> tagMap = new HashMap<>(tags != null ? tags : Map.of());
            tagMap.put("source", getSourceOrDefault("allure"));

            // Try to get suite from labels
            for (JsonNode label : node.path("labels")) {
                if ("suite".equals(label.path("name").asText())) {
                    tagMap.put("suite", label.path("value").asText());
                }
            }

            String suiteName = tagMap.getOrDefault("suite", suite != null ? suite : "AllureSuite");
            addPoint(suiteName, testName, passed, failed, duration, tagMap);
        }
    }


    private void parseFromFlagsOrJson() throws Exception {
        String suiteName, testName;
        int pass, fail;
        double dur;

        if (suite != null && passed != null && failed != null && duration != null) {
            suiteName = suite;
            testName = suite;
            pass = passed;
            fail = failed;
            dur = duration;
        } else if (jsonFile != null) {
            String content = Files.readString(Paths.get(jsonFile));
            JsonNode root = new ObjectMapper().readTree(content);
            suiteName = root.path("testSuite").asText("Unknown");
            testName = suiteName;
            pass = root.path("passed").asInt(0);
            fail = root.path("failed").asInt(0);
            dur = root.path("duration").asDouble(0.0);
        } else {
            System.err.println("\n❌ Missing required input. Provide a file or --suite + --passed/--failed/--duration\n");
            return;
        }
        Map<String, String> tagMap = new HashMap<>(tags != null ? tags : Map.of());
        tagMap.put("source", getSourceOrDefault("cli"));
        addPoint(suiteName, testName, pass, fail, dur, tagMap);
    }

    private void addPoint(String suite, String test, int passed, int failed, double duration, Map<String, String> tagMap) {
        Point point = Point.measurement("test_results")
                .addTag("suite", sanitize(suite))
                .addTag("test", sanitize(test))
                .addField("passed", passed)
                .addField("failed", failed)
                .addField("duration", duration)
                .time(Instant.now(), WritePrecision.MS);

        StringBuilder tagBuilder = new StringBuilder("suite=" + sanitize(suite));
        for (Map.Entry<String, String> entry : tagMap.entrySet()) {
            point.addTag(sanitize(entry.getKey()), sanitize(entry.getValue()));
            tagBuilder.append(", ").append(sanitize(entry.getKey())).append("=").append(sanitize(entry.getValue()));
        }

        points.add(point);
        previews.add(new PreviewMetric(test, passed, failed, duration, tagBuilder.toString()));
    }

    private String sanitize(String s) {
        return s == null ? "unknown" : s.trim().replaceAll("[\\s,=:/\\\\]", "_");
    }

    static class PreviewMetric {
        String test;
        long passed;
        long failed;
        double duration;
        String tags;

        PreviewMetric(String test, long passed, long failed, double duration, String tags) {
            this.test = test;
            this.passed = passed;
            this.failed = failed;
            this.duration = duration;
            this.tags = tags;
        }
    }

    private int parseIntSafe(String value) {
        if (value == null || value.trim().isEmpty()) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            System.err.println("⚠️ Invalid integer: '" + value + "'");
            return 0;
        }
    }

}
