package com.jerry.code2apifox.scanner;

import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiPackage;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.openapi.OpenApiGenerator;
import com.jerry.code2apifox.settings.AnnotationRule;
import com.jerry.code2apifox.settings.ApifoxSettings;
import org.junit.jupiter.api.Assertions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Scans a source tree that lives outside this repository.
 *
 * <p>The scan is generic: nothing here knows the project, its packages or its
 * private annotations. Everything project specific arrives through system
 * properties, so the same test can be pointed at any code base:</p>
 *
 * <pre>
 * -Dcode2apifox.scan.dir=/path/to/project            (required to run)
 * -Dcode2apifox.scan.packages=com.acme.api,com.acme  (optional, defaults to the root package)
 * -Dcode2apifox.scan.reference=/path/to/openapi.json (optional, prints a diff)
 * -Dcode2apifox.scan.rule=com.acme.Route=value        (optional, repeatable custom route rule)
 * -Dcode2apifox.scan.override=ThingApi=/thing         (optional, repeatable prefix override)
 * </pre>
 *
 * <p>Without {@code code2apifox.scan.dir} the test is skipped, so a plain
 * {@code ./gradlew test} stays fast and self contained.</p>
 */
public class ExternalSourcesScanTest extends BasePlatformTestCase {

    private static final String DIR_PROPERTY = "code2apifox.scan.dir";
    private static final String PACKAGES_PROPERTY = "code2apifox.scan.packages";
    private static final String REFERENCE_PROPERTY = "code2apifox.scan.reference";
    private static final String RULE_PROPERTY = "code2apifox.scan.rule";
    private static final String OVERRIDE_PROPERTY = "code2apifox.scan.override";

    public void testScanExternalSourceTree() throws Exception {
        String configured = System.getProperty(DIR_PROPERTY);
        if (configured == null || configured.isBlank()) {
            System.out.println("EXTERNAL-SCAN skipped, set -D" + DIR_PROPERTY + "=<path> to run");
            return;
        }
        Path root = Path.of(configured).toAbsolutePath();
        Assertions.assertTrue(Files.isDirectory(root), "not a directory: " + root);

        int imported = importTree(root);
        Assertions.assertTrue(imported > 0, "no java sources under " + root);

        ApifoxSettings.State state = settingsFrom(root);
        ApiScanner scanner = new ApiScanner(getProject(), state);
        List<PsiClass> classes = collectClasses(scanPackages(root, imported));
        scanner.scanClasses(classes);

        List<ApiEndpoint> endpoints = scanner.getEndpoints();
        String json = new OpenApiGenerator().generate(endpoints, scanner.getSchemas(), state);

        Path report = Path.of("build/reports/external-scan.json");
        Files.createDirectories(report.getParent());
        Files.writeString(report, json);
        System.out.println("EXTERNAL-SCAN dir=" + root
                + " files=" + imported
                + " classes=" + classes.size()
                + " endpoints=" + endpoints.size()
                + " schemas=" + scanner.getSchemas().getComponents().size()
                + " bytes=" + json.length()
                + " -> " + report);

        String reference = System.getProperty(REFERENCE_PROPERTY);
        if (reference != null && !reference.isBlank()) {
            compareWithReference(Path.of(reference), endpoints);
        }
    }

    private ApifoxSettings.State settingsFrom(Path root) {
        ApifoxSettings.State state = new ApifoxSettings.State();
        state.apiTitle = root.getFileName() == null ? "API" : root.getFileName().toString();
        state.rules = new ArrayList<>(rules());
        state.pathOverrides = new ArrayList<>(overrides());
        return state;
    }

    /** {@code -Dcode2apifox.scan.rule=Annotation} or {@code Annotation=pathAttribute}. */
    private static List<AnnotationRule> rules() {
        List<AnnotationRule> rules = new ArrayList<>();
        for (String entry : values(RULE_PROPERTY)) {
            int split = entry.indexOf('=');
            String annotation = split < 0 ? entry : entry.substring(0, split).trim();
            String attribute = split < 0 ? "value" : entry.substring(split + 1).trim();
            if (annotation.isEmpty()) {
                continue;
            }
            AnnotationRule rule = new AnnotationRule("route", annotation);
            rule.classLevel = true;
            rule.pathAttribute = attribute.isEmpty() ? "value" : attribute;
            rules.add(rule);
        }
        return rules;
    }

    private static List<String> overrides() {
        List<String> result = new ArrayList<>();
        for (String entry : values(OVERRIDE_PROPERTY)) {
            if (!entry.isBlank()) {
                result.add(entry);
            }
        }
        return result;
    }

    private static List<String> values(String property) {
        String raw = System.getProperty(property);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : raw.split("[,;]")) {
            if (!part.isBlank()) {
                result.add(part.trim());
            }
        }
        return result;
    }

    /** Packages to walk: the ones asked for, otherwise the root of every imported file. */
    private List<String> scanPackages(Path root, int imported) throws Exception {
        List<String> configured = values(PACKAGES_PROPERTY);
        if (!configured.isEmpty()) {
            return configured;
        }
        Set<String> roots = new LinkedHashSet<>();
        JavaPsiFacade facade = JavaPsiFacade.getInstance(getProject());
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(p -> p.toString().endsWith(".java")).limit(400).forEach(file -> {
                String text = readQuietly(file);
                Matcher matcher = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE)
                        .matcher(text);
                if (matcher.find()) {
                    String[] parts = matcher.group(1).split("\\.");
                    roots.add(parts[0]);
                }
            });
        }
        List<String> packages = new ArrayList<>();
        for (String candidate : roots) {
            if (facade.findPackage(candidate) != null) {
                packages.add(candidate);
            }
        }
        if (packages.isEmpty() && imported > 0) {
            System.out.println("EXTERNAL-SCAN could not derive a root package, use -D" + PACKAGES_PROPERTY);
        }
        return packages;
    }

    private static String readQuietly(Path file) {
        try {
            return Files.readString(file);
        } catch (Exception e) {
            return "";
        }
    }

    private int importTree(Path root) throws Exception {
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(p -> p.toString().endsWith(".java"))
                    .filter(Files::isRegularFile)
                    .toList();
        }
        for (Path file : files) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            myFixture.addFileToProject(relative, Files.readString(file));
        }
        return files.size();
    }

    private List<PsiClass> collectClasses(List<String> packages) {
        List<PsiClass> all = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        JavaPsiFacade facade = JavaPsiFacade.getInstance(getProject());
        for (String name : packages) {
            collect(facade.findPackage(name), seen, all);
        }
        return all;
    }

    private static void collect(PsiPackage pkg, Set<String> seen, List<PsiClass> out) {
        if (pkg == null) {
            return;
        }
        for (PsiClass c : pkg.getClasses()) {
            if (seen.add(String.valueOf(c.getQualifiedName()))) {
                out.add(c);
            }
        }
        for (PsiPackage sub : pkg.getSubPackages()) {
            collect(sub, seen, out);
        }
    }

    /** Compares the scan against a document produced elsewhere, when one is given. */
    private void compareWithReference(Path reference, List<ApiEndpoint> endpoints) throws Exception {
        if (!Files.isRegularFile(reference)) {
            System.out.println("EXTERNAL-SCAN reference not found: " + reference);
            return;
        }
        Set<String> expected = new LinkedHashSet<>();
        Matcher pairs = Pattern.compile("\"(/[^\"]*)\"\\s*:\\s*\\{[^{}]*?\"(get|post|put|delete|patch)\"\\s*:")
                .matcher(Files.readString(reference).replaceAll("\\s+", " "));
        while (pairs.find()) {
            expected.add(pairs.group(2).toUpperCase() + " " + pairs.group(1));
        }
        Set<String> actual = new LinkedHashSet<>();
        for (ApiEndpoint endpoint : endpoints) {
            for (String path : endpoint.getPaths()) {
                actual.add(endpoint.getHttpMethod().toUpperCase() + " " + path);
            }
        }
        Set<String> missing = new LinkedHashSet<>(expected);
        missing.removeAll(actual);
        Set<String> extra = new LinkedHashSet<>(actual);
        extra.removeAll(expected);
        System.out.println("EXTERNAL-SCAN reference=" + expected.size()
                + " ours=" + actual.size()
                + " missing=" + missing.size()
                + " extra=" + extra.size());
        missing.stream().limit(20).forEach(m -> System.out.println("  MISSING " + m));
        extra.stream().limit(20).forEach(m -> System.out.println("  EXTRA " + m));
    }
}
