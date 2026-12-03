package com.jerry.code2apifox.scanner;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.junit.jupiter.api.Assertions;
import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.openapi.OpenApiGenerator;
import com.jerry.code2apifox.settings.AnnotationRule;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.settings.RuleMapper;

import java.util.List;
import java.util.Map;

/**
 * End-to-end checks over real PSI: source text in, OpenAPI JSON out.
 */
public class ApiScannerTest extends BasePlatformTestCase {

    private static ApifoxSettings.State defaultState() {
        ApifoxSettings.State state = new ApifoxSettings.State();
        state.apiTitle = "Demo";
        state.apiVersion = "1.0.0";
        return state;
    }

    private PsiClass configureAndGetClass(String text, String... extraFiles) {
        myFixture.configureByText("Demo.java", text);
        for (int i = 0; i < extraFiles.length; i++) {
            myFixture.addFileToProject("Extra" + i + ".java", extraFiles[i]);
        }
        PsiFile file = myFixture.getFile();
        Assertions.assertTrue(file instanceof PsiJavaFile);
        PsiClass[] classes = ((PsiJavaFile) file).getClasses();
        Assertions.assertTrue(classes.length > 0, "no class parsed");
        return classes[0];
    }

    private List<ApiEndpoint> scan(PsiClass psiClass, ApifoxSettings.State state) {
        ApiScanner scanner = new ApiScanner(getProject(), state);
        scanner.scanClass(psiClass);
        return scanner.getEndpoints();
    }

    public void testSpringControllerProducesOneEndpoint() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                /** User API. */
                @RestController
                @RequestMapping("/api/users")
                public class UserController {

                    /** Find a user by id. */
                    @GetMapping("/{id}")
                    public String get(long id) {
                        return null;
                    }
                }
                """);

        // The Spring annotations are not on the test classpath, so the scanner must
        // rely on name-based matching through the built-in rules.
        List<ApiEndpoint> endpoints = scan(clazz, defaultState());

        Assertions.assertEquals(1, endpoints.size());
        ApiEndpoint endpoint = endpoints.get(0);
        Assertions.assertEquals("GET", endpoint.getHttpMethod());
        Assertions.assertEquals(List.of("/api/users/{id}"), endpoint.getPaths());
        Assertions.assertEquals("Find a user by id.", endpoint.getDescription());
        Assertions.assertEquals(List.of("UserController"), endpoint.getTags());
        Assertions.assertEquals("UserController_get", endpoint.operationId());
    }

    public void testCustomAnnotationRuleIsHonoured() {
        ApifoxSettings.State state = defaultState();
        AnnotationRule rule = new AnnotationRule("route", "MyRoute");
        rule.pathAttribute = "path";
        rule.httpMethod = "POST";
        state.rules = List.of(rule);
        state.requireControllerAnnotation = false;

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                public class CustomController {

                    @MyRoute(path = "/custom/thing")
                    public String create(String name) {
                        return name;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals("POST", endpoints.get(0).getHttpMethod());
        Assertions.assertEquals(List.of("/custom/thing"), endpoints.get(0).getPaths());
    }

    public void testUserRuleOverridesBuiltinVerb() {
        ApifoxSettings.State state = defaultState();
        AnnotationRule override = new AnnotationRule("route", "GetMapping");
        override.pathAttribute = "value";
        override.httpMethod = "HEAD";
        state.rules = List.of(override);

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @RestController
                public class OverrideController {

                    @GetMapping("/ping")
                    public String ping() {
                        return "pong";
                    }
                }
                """);

        Assertions.assertEquals("HEAD", scan(clazz, state).get(0).getHttpMethod());
    }

    public void testControllerAnnotationGateCanBeDisabled() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                public class PlainController {

                    @GetMapping("/plain")
                    public String plain() {
                        return null;
                    }
                }
                """);

        Assertions.assertTrue(scan(clazz, defaultState()).isEmpty(),
                "controller annotation should gate scanning");

        ApifoxSettings.State permissive = defaultState();
        permissive.requireControllerAnnotation = false;
        Assertions.assertEquals(1, scan(clazz, permissive).size());
    }

    public void testRequestBodyBecomesObjectSchemaComponent() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import java.util.List;

                @RestController
                public class OrderController {

                    @PostMapping("/orders")
                    public Order create(@RequestBody OrderRequest request) {
                        return null;
                    }
                }
                """,
                """
                package com.example;

                import java.util.List;

                public class OrderRequest {
                    /** Buyer name. */
                    private String name;
                    private int quantity;
                    private List<String> tags;
                    private transient String cache;

                    public String getName() { return name; }
                }
                """,
                """
                package com.example;

                public class Order {
                    private long id;
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        List<ApiEndpoint> endpoints = scanner.getEndpoints();

        Assertions.assertEquals(1, endpoints.size());
        ApiEndpoint endpoint = endpoints.get(0);
        Assertions.assertEquals("POST", endpoint.getHttpMethod());
        Assertions.assertNotNull(endpoint.getBody());
        Assertions.assertEquals("application/json", endpoint.getBody().contentType);

        String json = new OpenApiGenerator().generate(endpoints, scanner.getSchemas(), defaultState());
        Assertions.assertTrue(json.contains("\"openapi\": \"3.0.1\""), json);
        Assertions.assertTrue(json.contains("\"OrderRequest\""), json);
        Assertions.assertTrue(json.contains("\"Buyer name.\""), json);
        Assertions.assertTrue(json.contains("\"required\""), json);
    }

    public void testPathVariablesAndQueryParams() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @RestController
                public class SearchController {

                    @GetMapping("/search/{type}")
                    public String search(@PathVariable("type") String type,
                                         @RequestParam(value = "keyword", required = false) String keyword) {
                        return null;
                    }
                }
                """);

        ApiEndpoint endpoint = scan(clazz, defaultState()).get(0);
        Map<String, ApiEndpoint.Param> byName = new java.util.LinkedHashMap<>();
        for (ApiEndpoint.Param param : endpoint.getParams()) {
            byName.put(param.name, param);
        }

        Assertions.assertTrue(byName.containsKey("type"), byName.keySet().toString());
        Assertions.assertEquals("path", byName.get("type").in);
        Assertions.assertTrue(byName.get("type").required);

        Assertions.assertTrue(byName.containsKey("keyword"), byName.keySet().toString());
        Assertions.assertEquals("query", byName.get("keyword").in);
        Assertions.assertFalse(byName.get("keyword").required);
    }

    public void testDirectoryScanRecursesIntoInnerClasses() {
        myFixture.addFileToProject("api/Outer.java", """
                package api;

                public class Outer {

                    @RestController
                    public static class Inner {
                        @GetMapping("/inner")
                        public String inner() { return null; }
                    }
                }
                """);

        PsiFile file = myFixture.configureByText("Anchor.java", "public class Anchor {}");
        PsiDirectory directory = file.getContainingDirectory();
        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanDirectory(directory);

        Assertions.assertTrue(scanner.getEndpoints().stream()
                        .anyMatch(e -> e.getPaths().contains("/inner")),
                "inner class controller was not scanned");
    }

    public void testRuleMapperMergesBuiltinAndUserRules() {
        ApifoxSettings.State state = defaultState();
        state.rules = List.of(new AnnotationRule("route", "ApiRoute"));
        RuleMapper mapper = new RuleMapper(state);

        Assertions.assertTrue(mapper.getRouteRules().stream().anyMatch(r -> "ApiRoute".equals(r.annotation)));
        Assertions.assertTrue(mapper.getRouteRules().stream().anyMatch(r -> "GetMapping".equals(r.annotation)));
        Assertions.assertTrue(mapper.getRouteRules().stream().anyMatch(r -> "POST".equals(r.annotation)));
    }

    public void testEachRouteDeclarationKeepsItsOwnVerb() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/multi")
                public class MultiController {

                    @GetMapping("/thing")
                    @PostMapping("/thing")
                    public String thing() {
                        return null;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, defaultState());

        Assertions.assertEquals(2, endpoints.size(), "one endpoint per declaration");
        java.util.Set<String> verbs = new java.util.TreeSet<>();
        for (ApiEndpoint endpoint : endpoints) {
            Assertions.assertEquals(List.of("/multi/thing"), endpoint.getPaths());
            verbs.add(endpoint.getHttpMethod());
        }
        Assertions.assertEquals(new java.util.TreeSet<>(List.of("GET", "POST")), verbs,
                "the first matching rule must not decide the verb for every declaration");
    }

    public void testRequestMappingMethodAttributeIsRead() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class VerbController {

                    @RequestMapping(value = "/verbs", method = RequestMethod.DELETE)
                    public String remove() {
                        return null;
                    }

                    @RequestMapping("/anything")
                    public String anything() {
                        return null;
                    }
                }
                """);

        Map<String, String> verbsByPath = new java.util.TreeMap<>();
        for (ApiEndpoint endpoint : scan(clazz, defaultState())) {
            verbsByPath.put(endpoint.getPaths().get(0), endpoint.getHttpMethod());
        }

        Assertions.assertEquals("DELETE", verbsByPath.get("/verbs"));
        Assertions.assertEquals("GET", verbsByPath.get("/anything"),
                "a bare @RequestMapping declares no verb and falls back to GET");
    }

    public void testOperationIdsAreUniquePerDocument() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class MultiPathController {

                    @GetMapping({"/a", "/b"})
                    public String list() {
                        return null;
                    }
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        Assertions.assertEquals(2, scanner.getEndpoints().size(), "both paths are emitted");

        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), defaultState());
        Assertions.assertTrue(json.contains("\"operationId\": \"MultiPathController_list_2\""),
                "an endpoint mapped to two paths would otherwise repeat its operationId: " + json);
    }

    public void testUploadParameterProducesMultipartBody() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class UploadController {

                    @PostMapping("/upload")
                    public String upload(org.springframework.web.multipart.MultipartFile file,
                                         @RequestParam("note") String note) {
                        return null;
                    }
                }
                """);

        ApiEndpoint endpoint = scan(clazz, defaultState()).get(0);

        Assertions.assertNotNull(endpoint.getBody(), "an upload must produce a request body");
        Assertions.assertEquals("multipart/form-data", endpoint.getBody().contentType);
        Object properties = endpoint.getBody().schema.get("properties");
        Assertions.assertInstanceOf(Map.class, properties, "multipart fields live in properties");
        Assertions.assertTrue(((Map<?, ?>) properties).containsKey("file"),
                ((Map<?, ?>) properties).keySet().toString());
    }

    public void testUnresolvedWrapperTypesStillUnwrap() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;
                import org.springframework.http.ResponseEntity;
                import java.util.List;

                @RestController
                public class WrapperController {

                    @GetMapping("/list")
                    public ResponseEntity<List<Item>> list() {
                        return null;
                    }
                }
                """,
                "package com.example; public class Item { private String name; }");

        ApiEndpoint endpoint = scan(clazz, defaultState()).get(0);
        Map<String, Object> schema = endpoint.getResponseSchema();

        Assertions.assertEquals("array", schema.get("type"),
                "ResponseEntity<List<Item>> must degrade to an array, not a string: " + schema);
        Assertions.assertInstanceOf(Map.class, schema.get("items"));
        Assertions.assertEquals("#/components/schemas/Item", ((Map<?, ?>) schema.get("items")).get("$ref"));
    }

    public void testParameterNameIsNotUsedAsDescription() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class NamingController {

                    @GetMapping("/naming")
                    public String naming(@RequestParam(value = "keyword") String keyword) {
                        return null;
                    }
                }
                """);

        ApiEndpoint.Param param = scan(clazz, defaultState()).get(0).getParams().get(0);

        Assertions.assertEquals("keyword", param.name);
        Assertions.assertNull(param.description,
                "Spring's value attribute is the parameter name, not its description");
    }

    public void testDeclarativeTargetsExtendScannerBehaviour() {
        ApifoxSettings.State state = defaultState();
        state.requireControllerAnnotation = true;
        // Declared through the settings UI as "控制器" / "忽略" / "必填" targets.
        state.rules = List.of(
                new AnnotationRule("controller", "MyApi"),
                new AnnotationRule("ignore", "HideMe"),
                new AnnotationRule("required", "Mandatory"));

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @MyApi
                @RequestMapping("/declared")
                public class DeclaredController {

                    @GetMapping("/thing")
                    public Thing thing(@Mandatory String code, String loose) {
                        return null;
                    }
                }
                """,
                """
                package com.example;

                public class Thing {
                    private String visible;

                    @HideMe
                    private String secret;
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);
        Assertions.assertEquals(1, endpoints.size(),
                "a class marked with a controller-target rule must be scanned");

        ApiEndpoint endpoint = endpoints.get(0);
        Assertions.assertEquals("/declared/thing", endpoint.getPaths().get(0));
        Map<String, ApiEndpoint.Param> byName = new java.util.LinkedHashMap<>();
        for (ApiEndpoint.Param param : endpoint.getParams()) {
            byName.put(param.name, param);
        }
        Assertions.assertTrue(byName.containsKey("code"), byName.keySet().toString());
        Assertions.assertTrue(byName.get("code").required, "the required-target rule must apply");
        Assertions.assertTrue(byName.containsKey("loose"),
                "an unannotated simple argument is treated as an optional query parameter");
        Assertions.assertFalse(byName.get("loose").required);

        Map<String, Object> thingSchema = endpoint.getResponseSchema();
        Assertions.assertEquals("#/components/schemas/Thing", thingSchema.get("$ref"), thingSchema.toString());
    }

    public void testIgnoreRuleRemovesFieldFromSchema() {
        ApifoxSettings.State state = defaultState();
        state.rules = List.of(new AnnotationRule("ignore", "HideMe"));

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class HiddenController {

                    @GetMapping("/thing")
                    public Thing thing() {
                        return null;
                    }
                }
                """,
                """
                package com.example;

                public class Thing {
                    private String visible;

                    @HideMe
                    private String secret;
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), state);
        scanner.scanClass(clazz);
        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), state);

        Assertions.assertTrue(json.contains("\"visible\""), json);
        Assertions.assertFalse(json.contains("\"secret\""), "the ignore-target rule must drop the field: " + json);
    }

    public void testPathAttributeListMatchesEitherSpelling() {
        ApifoxSettings.State state = defaultState();
        state.requireControllerAnnotation = false;
        AnnotationRule rule = new AnnotationRule("route", "MyRoute");
        rule.pathAttribute = "value,path";
        rule.httpMethod = "GET";
        state.rules = List.of(rule);

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                public class AliasedController {

                    @MyRoute(path = "/aliased")
                    public String aliased() {
                        return null;
                    }
                }
                """);

        Assertions.assertEquals("/aliased", scan(clazz, state).get(0).getPaths().get(0));
    }

    public void testValidationAndDateTypesSurviveUnresolvedJars() {
        ApifoxSettings.State state = defaultState();
        state.rules = List.of();

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                public class DtoController {

                    @GetMapping("/dto")
                    public Payload dto() {
                        return null;
                    }
                }
                """,
                """
                package com.example;

                import jakarta.validation.constraints.NotBlank;
                import java.time.LocalDate;
                import java.time.LocalDateTime;
                import java.util.List;

                public class Payload {
                    @NotBlank
                    private String name;
                    private LocalDate day;
                    private LocalDateTime moment;
                    private List<String> tags;
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), state);
        scanner.scanClass(clazz);
        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), state);

        Assertions.assertTrue(json.contains("\"required\": ["), "validation markers must survive: " + json);
        Assertions.assertTrue(json.contains("\"name\""), json);
        Assertions.assertTrue(json.contains("\"format\": \"date\""), "LocalDate must map to a date: " + json);
        Assertions.assertTrue(json.contains("\"format\": \"date-time\""),
                "LocalDateTime must map to a date-time: " + json);
        Assertions.assertFalse(json.contains("\"day\": {\n                \"type\": \"object\""),
                "LocalDate must not degrade into an empty object: " + json);
    }

    public void testClassLevelAnnotationsArePrependedToMethodPath() {
        ApifoxSettings.State state = defaultState();
        state.requireControllerAnnotation = false;
        AnnotationRule prefix = new AnnotationRule("route", "Prefix");
        prefix.pathAttribute = "value";
        state.rules = List.of(prefix);

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RequestMapping("/api")
                @Prefix("/v1")
                public class PrefixedController {

                    @GetMapping("/thing")
                    public String thing() {
                        return null;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/api/v1/thing"), endpoints.get(0).getPaths());
    }

    public void testClassLevelAnnotationStaysPrefixEvenWhenRuleIsMethodScoped() {
        ApifoxSettings.State state = defaultState();
        state.requireControllerAnnotation = false;
        AnnotationRule route = new AnnotationRule("route", "MyRoute");
        route.pathAttribute = "path";
        route.httpMethod = "GET";
        state.rules = List.of(route);

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @MyRoute(path = "/orders")
                public class OrderController {

                    @MyRoute(path = "/{id}")
                    public String one(long id) {
                        return null;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/orders/{id}"), endpoints.get(0).getPaths());
    }

    public void testJaxRsPathOnClassAndMethodIsConcatenated() {
        ApifoxSettings.State state = defaultState();
        state.rules = List.of();

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import jakarta.ws.rs.*;

                @Path("/api")
                public class ResourceApi {

                    @GET
                    @Path("/widgets")
                    public String widgets() {
                        return null;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals("GET", endpoints.get(0).getHttpMethod());
        Assertions.assertEquals(List.of("/api/widgets"), endpoints.get(0).getPaths());
    }

    public void testMultipleClassPathsProduceEveryCombination() {
        ApifoxSettings.State state = defaultState();
        state.rules = List.of();

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping({"/a", "/b"})
                public class MultiPrefixController {

                    @GetMapping("/x")
                    public String x() {
                        return null;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(2, endpoints.size());
        Assertions.assertEquals(List.of("/a/x"), endpoints.get(0).getPaths());
        Assertions.assertEquals(List.of("/b/x"), endpoints.get(1).getPaths());
    }

    public void testClassWithOnlyPathAnnotationCountsAsController() {
        ApifoxSettings.State state = defaultState();
        AnnotationRule route = new AnnotationRule("route", "MyRoute");
        route.pathAttribute = "path";
        route.httpMethod = "POST";
        state.rules = List.of(route);
        // Controller annotation stays required on purpose: a class carrying a URL
        // fragment is a controller even without @RestController.
        Assertions.assertTrue(state.requireControllerAnnotation);

        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @MyRoute(path = "/tenant")
                public class TenantController {

                    @MyRoute(path = "/save")
                    public String save(String name) {
                        return name;
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(clazz, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals("POST", endpoints.get(0).getHttpMethod());
        Assertions.assertEquals(List.of("/tenant/save"), endpoints.get(0).getPaths());
    }

    public void testMappingOnInterfaceAndPrefixOnImplementationAreBothUsed() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                interface OrderApi {
                    @GetMapping("/orders")
                    String list();
                }
                """, """
                package com.example;

                @RestController
                @RequestMapping("/api")
                public class OrderController implements OrderApi {
                    @Override
                    public String list() {
                        return "";
                    }
                }
                """);
        PsiClass impl = clazz.getInnerClasses().length > 0 ? clazz : findClass(clazz, "OrderController");

        List<ApiEndpoint> endpoints = scan(impl, defaultState());

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/api/orders"), endpoints.get(0).getPaths());
        Assertions.assertEquals("GET", endpoints.get(0).getHttpMethod());
    }

    public void testPrefixOnSuperClassIsPrependedToo() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @RequestMapping("/base")
                public abstract class BaseController {
                }
                """, """
                package com.example;

                @RestController
                @RequestMapping("/child")
                public class Child extends BaseController {

                    @GetMapping("/item")
                    public String item() {
                        return "";
                    }
                }
                """);
        PsiClass impl = findClass(clazz, "Child");

        List<ApiEndpoint> endpoints = scan(impl, defaultState());

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/child/base/item"), endpoints.get(0).getPaths());
    }

    private PsiClass findClass(PsiClass ignored, String name) {
        return com.intellij.psi.JavaPsiFacade.getInstance(getProject())
                .findClass("com.example." + name,
                        com.intellij.psi.search.GlobalSearchScope.projectScope(getProject()));
    }

    public void testInterfaceRoutesUseImplementationPrefix() {
        myFixture.addFileToProject("com/example/AgentApi.java", """
                package com.example;

                @Tag(name = "Agent 对话")
                public interface AgentApi {
                    @Operation(summary = "发送消息（SSE）")
                    @PostMapping("/chat")
                    String chat(@RequestBody String request);

                    @Operation(summary = "查询会话消息")
                    @GetMapping("/messages")
                    String messages(@RequestParam("agentType") String agentType);
                }
                """);
        myFixture.addFileToProject("com/example/AgentServer.java", """
                package com.example;

                @RestController
                @RequestMapping("/agent")
                public class AgentServer implements AgentApi {
                    @Override
                    public String chat(String request) {
                        return "";
                    }

                    @Override
                    public String messages(String agentType) {
                        return "";
                    }
                }
                """);
        PsiClass api = findClass("com.example.AgentApi");

        List<ApiEndpoint> fromApi = scan(api, defaultState());

        Assertions.assertEquals(2, fromApi.size());
        Assertions.assertEquals(List.of("/agent/chat"), fromApi.get(0).getPaths());
        Assertions.assertEquals("POST", fromApi.get(0).getHttpMethod());
        Assertions.assertEquals("发送消息（SSE）", fromApi.get(0).getDescription());
        Assertions.assertEquals(List.of("Agent 对话"), fromApi.get(0).getTags());
        Assertions.assertEquals(List.of("/agent/messages"), fromApi.get(1).getPaths());
    }

    public void testPathOverrideSuppliesMissingPrefix() {
        // An SDK interface with no implementation anywhere: the only way to learn
        // the prefix is the one the user typed in the settings.
        PsiClass api = configureAndGetClass("""
                package com.example;

                public interface InventoryApi {

                    @GetMapping("/info")
                    String info();
                }
                """);
        ApifoxSettings.State state = defaultState();
        state.pathOverrides = List.of("InventoryApi=/inventory");

        List<ApiEndpoint> endpoints = scan(api, state);

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/inventory/info"), endpoints.get(0).getPaths());
    }

    public void testPathOverrideUsesQualifiedNameForDuplicateSimpleNames() {
        myFixture.addFileToProject("com/example/first/LoginApi.java", """
                package com.example.first;

                public interface LoginApi {

                    @PostMapping("/login")
                    String login();
                }
                """);
        PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("com/example/second/LoginApi.java", """
                package com.example.second;

                public interface LoginApi {

                    @PostMapping("/login")
                    String login();
                }
                """);
        PsiClass second = file.getClasses()[0];
        ApifoxSettings.State state = defaultState();
        state.pathOverrides = List.of("com.example.first.LoginApi=/v1", "com.example.second.LoginApi=/v2");

        List<ApiEndpoint> endpoints = scan(second, state);

        Assertions.assertEquals(List.of("/v2/login"), endpoints.get(0).getPaths(),
                "the qualified name addresses one of the two classes only");
    }

    public void testHiddenAnnotationsDropRoutes() {
        PsiClass api = configureAndGetClass("""
                package com.example;

                @RestController
                @RequestMapping("/secret")
                public class SecretController {

                    @PostMapping("/a")
                    public String a() {
                        return "";
                    }

                    @Hidden
                    @PostMapping("/b")
                    public String b() {
                        return "";
                    }

                    @Operation(hidden = true)
                    @PostMapping("/c")
                    public String c() {
                        return "";
                    }
                }
                """);

        List<ApiEndpoint> endpoints = scan(api, defaultState());

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/secret/a"), endpoints.get(0).getPaths());
    }

    public void testImplementationMayReDeclareRouteHiddenOnInterface() {
        myFixture.addFileToProject("com/example/VarApi.java", """
                package com.example;

                @Hidden
                public interface VarApi {

                    @PostMapping("/queryAll")
                    String queryAll();
                }
                """);
        PsiJavaFile serverFile = (PsiJavaFile) myFixture.addFileToProject("com/example/VarServer.java", """
                package com.example;

                @RestController
                @RequestMapping("/sysVariable")
                public class VarServer implements VarApi {

                    @Override
                    @PostMapping("/queryBatch")
                    public String queryAll() {
                        return "";
                    }
                }
                """);
        PsiClass server = serverFile.getClasses()[0];

        List<ApiEndpoint> endpoints = scan(server, defaultState());

        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/sysVariable/queryBatch"), endpoints.get(0).getPaths(),
                "a mapping written on the class wins over the hidden interface");
    }

    public void testScanningBothInterfaceAndImplementationYieldsOneEndpoint() {
        myFixture.addFileToProject("com/example/AgentApi.java", """
                package com.example;

                @Tag(name = "Agent 对话")
                public interface AgentApi {
                    @Operation(summary = "发送消息（SSE）")
                    @PostMapping("/chat")
                    String chat(@RequestBody String request);
                }
                """);
        myFixture.addFileToProject("com/example/AgentServer.java", """
                package com.example;

                @RestController
                @RequestMapping("/agent")
                public class AgentServer implements AgentApi {
                    @Override
                    public String chat(String request) {
                        return "";
                    }
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(findClass("com.example.AgentApi"));
        scanner.scanClass(findClass("com.example.AgentServer"));

        List<ApiEndpoint> endpoints = scanner.getEndpoints();
        Assertions.assertEquals(1, endpoints.size());
        Assertions.assertEquals(List.of("/agent/chat"), endpoints.get(0).getPaths());
        Assertions.assertEquals("发送消息（SSE）", endpoints.get(0).getDescription());
    }

    /** A generic field inside a generic wrapper must resolve to the concrete type. */
    public void testNestedGenericFieldIsSubstituted() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;
                import java.util.List;

                @RestController
                @RequestMapping("/token")
                public class TokenController {

                    @GetMapping
                    public PageInfo<AccessToken> list() {
                        return null;
                    }
                }
                """,
                "package com.example;\n\nimport java.util.List;\n\npublic class PageInfo<T> { private List<T> totalList; }",
                "package com.example; public class AccessToken { private Integer id; }");

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        Map<String, Object> pageInfo = scanner.getSchemas().getComponents().get("PageInfo_AccessToken");

        Assertions.assertNotNull(pageInfo, "PageInfo_AccessToken: " + scanner.getSchemas().getComponents().keySet());
        String json = com.jerry.code2apifox.util.Json.write(pageInfo);
        Assertions.assertTrue(json.contains("AccessToken"), "items must reference the concrete type: " + json);
    }

    /** One handler mapped to "/" and "/{id}" must not leak the path parameter into "/". */
    public void testPathParameterIsDroppedFromPathsWithoutPlaceholder() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/user")
                public class UserController {

                    @GetMapping(value = {"/", "/{userId}"})
                    public String getInfo(@PathVariable(value = "userId", required = false) Long userId) {
                        return null;
                    }
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), defaultState());

        int bareStart = json.indexOf("\"/user\":");
        int withIdStart = json.indexOf("\"/user/{userId}\"");
        Assertions.assertTrue(bareStart > 0, json);
        Assertions.assertTrue(withIdStart > bareStart, json);
        String bareEntry = json.substring(bareStart, withIdStart);
        Assertions.assertFalse(bareEntry.contains("\"in\": \"path\""),
                "no path parameter may appear on a path without the placeholder: " + bareEntry);
        String withIdEntry = json.substring(withIdStart);
        Assertions.assertTrue(withIdEntry.contains("\"in\": \"path\""), withIdEntry);
    }

    /** A placeholder without a matching argument still yields a valid path parameter. */
    public void testMissingPathParameterIsSynthesised() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/gen")
                public class GenController {

                    @GetMapping("/column/{tableId}")
                    public String columnList(Long tableId) {
                        return null;
                    }
                }
                """);

        ApiEndpoint endpoint = scan(clazz, defaultState()).get(0);
        ApiEndpoint.Param param = endpoint.getParams().stream()
                .filter(p -> "tableId".equals(p.name)).findFirst().orElse(null);
        Assertions.assertNotNull(param, "the template placeholder needs a declaration: " + endpoint.getParams());
        Assertions.assertEquals("path", param.in);
        Assertions.assertTrue(param.required);
    }

    /** A void handler must not advertise an empty object response. */
    public void testVoidHandlerHasNoResponseContent() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;
                import javax.servlet.http.HttpServletResponse;

                @RestController
                @RequestMapping("/files")
                public class ExportController {

                    @PostMapping("/export")
                    public void export(HttpServletResponse response, OrderQuery query) {
                    }
                }
                """,
                "package com.example; public class OrderQuery { private String name; }");

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        ApiEndpoint endpoint = scanner.getEndpoints().get(0);

        Assertions.assertTrue(endpoint.getResponseSchema().isEmpty(), "void leaves the response empty");
        Assertions.assertTrue(endpoint.getParams().isEmpty(), "servlet arguments stay out of the contract");
        Assertions.assertNotNull(endpoint.getBody(), "the query object becomes a JSON body on POST");
        Assertions.assertEquals("application/json", endpoint.getBody().contentType);
        Assertions.assertTrue(String.valueOf(endpoint.getBody().schema)
                .contains("OrderQuery"), String.valueOf(endpoint.getBody().schema));

        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), defaultState());
        String responses = json.substring(json.indexOf("\"responses\""));
        Assertions.assertFalse(responses.contains("\"content\""), "no response content for void: " + responses);
    }

    /** A plain object on a GET method becomes one query parameter per property. */
    public void testPlainObjectOnGetBecomesQueryParameters() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/users")
                public class QueryController {

                    @GetMapping("/search")
                    public String search(UserQuery query) {
                        return "ok";
                    }
                }
                """,
                """
                        package com.example;
                        public class UserQuery {
                            /** 关键字 */
                            private String keyword;
                            private int page;
                        }
                        """);

        ApiEndpoint endpoint = scan(clazz, defaultState()).get(0);
        List<String> names = endpoint.getParams().stream().map(p -> p.name).toList();
        Assertions.assertTrue(names.contains("keyword"), "query object should be flattened: " + names);
        Assertions.assertTrue(names.contains("page"), "query object should be flattened: " + names);
        Assertions.assertTrue(endpoint.getParams().stream().allMatch(p -> "query".equals(p.in)));
    }

    /** Inherited fields belong in the schema; subclass fields override by name. */
    public void testSuperclassFieldsAreIncluded() {
        myFixture.addFileToProject("com/example/LoginBody.java", """
                package com.example;
                public class LoginBody {
                    private String username;
                    private String password;
                }
                """);
        myFixture.addFileToProject("com/example/BaseBody.java", """
                package com.example;
                public class BaseBody {
                    private String tenantId;
                }
                """);
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/auth")
                public class AuthController {

                    @PostMapping("/register")
                    public String register(@RequestBody RegisterBody body) {
                        return "ok";
                    }
                }
                """,
                "package com.example; public class RegisterBody extends LoginBody { private String code; }");

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);

        String ref = refOf(scanner.getEndpoints().get(0).getBody());
        Map<String, Map<String, Object>> components = scanner.getSchemas().getComponents();
        Map<String, Object> definition = components.get(ref.substring(ref.lastIndexOf('/') + 1));
        Assertions.assertNotNull(definition, "component should exist: " + components.keySet());
        Map<String, Object> properties = (Map<String, Object>) definition.get("properties");
        Assertions.assertTrue(properties.containsKey("code"), "own field: " + properties.keySet());
        Assertions.assertTrue(properties.containsKey("username"), "inherited from LoginBody: " + properties.keySet());
        Assertions.assertTrue(properties.containsKey("password"), "inherited from LoginBody: " + properties.keySet());
    }

    /**
     * Two different unresolved type arguments must not collapse into the same
     * component name, otherwise the second response reuses the first schema.
     */
    public void testUnresolvedTypeArgumentsKeepDistinctNames() {
        myFixture.addFileToProject("com/example/CommonResult.java", """
                package com.example;
                public class CommonResult<T> {
                    private T data;
                }
                """);
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/cat")
                public class CatController {

                    @GetMapping("/api")
                    public CommonResult<ApiCatVo> api() {
                        return null;
                    }

                    @GetMapping("/asset")
                    public CommonResult<AssetCatVo> asset() {
                        return null;
                    }
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);

        String api = refOf(scanner.getEndpoints().get(0));
        String asset = refOf(scanner.getEndpoints().get(1));
        Assertions.assertNotEquals(api, asset, "distinct type arguments must produce distinct components");
        Assertions.assertTrue(api.contains("ApiCatVo"), api);
        Assertions.assertTrue(asset.contains("AssetCatVo"), asset);
    }

    /** The unified URL prefix has to reach the document, otherwise Apifox sees bare paths. */
    public void testBasePathBecomesServersEntry() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @RestController
                @RequestMapping("/api/users")
                public class UserController {

                    @GetMapping
                    public String list() {
                        return null;
                    }
                }
                """);

        ApifoxSettings.State state = defaultState();
        state.basePath = "/de2api";

        ApiScanner scanner = new ApiScanner(getProject(), state);
        scanner.scanClass(clazz);
        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), state);

        Assertions.assertTrue(json.contains("\"servers\""), json);
        Assertions.assertTrue(json.contains("\"url\": \"/de2api\""), json);
        // The BasePath stays out of the paths themselves: Apifox prepends it on upload.
        Assertions.assertTrue(json.contains("\"/api/users\""), json);
        Assertions.assertFalse(json.contains("\"/de2api/api/users\""), json);
    }

    /** Without a prefix there must be no servers array at all, not an empty one. */
    public void testBlankBasePathOmitsServers() {
        PsiClass clazz = configureAndGetClass("""
                package com.example;

                @RestController
                @RequestMapping("/api/users")
                public class UserController {

                    @GetMapping
                    public String list() {
                        return null;
                    }
                }
                """);

        ApiScanner scanner = new ApiScanner(getProject(), defaultState());
        scanner.scanClass(clazz);
        String json = new OpenApiGenerator().generate(scanner.getEndpoints(), scanner.getSchemas(), defaultState());

        Assertions.assertFalse(json.contains("\"servers\""), json);
    }

    private static String refOf(ApiEndpoint endpoint) {
        return refOf(endpoint.getResponseSchema());
    }

    private static String refOf(ApiEndpoint.Body body) {
        return refOf(body == null ? null : body.schema);
    }

    private static String refOf(Map<String, Object> schema) {
        Object ref = schema == null ? null : schema.get("$ref");
        Assertions.assertNotNull(ref, "should reference a component: " + schema);
        return (String) ref;
    }

    private PsiClass findClass(String qualifiedName) {
        return com.intellij.psi.JavaPsiFacade.getInstance(getProject())
                .findClass(qualifiedName,
                        com.intellij.psi.search.GlobalSearchScope.projectScope(getProject()));
    }
}
