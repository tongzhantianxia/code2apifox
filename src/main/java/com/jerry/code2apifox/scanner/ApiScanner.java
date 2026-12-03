package com.jerry.code2apifox.scanner;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.jerry.code2apifox.model.AnnotationUtil;
import com.jerry.code2apifox.model.ApiEndpoint;
import com.jerry.code2apifox.model.DocUtil;
import com.jerry.code2apifox.model.SchemaRegistry;
import com.jerry.code2apifox.settings.ApifoxSettings;
import com.jerry.code2apifox.settings.RuleMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walks the PSI of a module or directory and produces the list of endpoints.
 */
public class ApiScanner {

    private final Project project;
    private final RuleMapper rules;
    private final SchemaRegistry schemas;
    private final List<ApiEndpoint> endpoints = new ArrayList<>();
    private final Set<String> seenRoutes = new LinkedHashSet<>();

    public ApiScanner(Project project, ApifoxSettings settings) {
        this(project, settings == null ? null : settings.snapshot());
    }

    public ApiScanner(Project project, ApifoxSettings.State state) {
        this.project = project;
        this.rules = new RuleMapper(state);
        this.schemas = new SchemaRegistry(rules);
    }

    public SchemaRegistry getSchemas() {
        return schemas;
    }

    public List<ApiEndpoint> getEndpoints() {
        return endpoints;
    }

    // -----------------------------------------------------------------------
    // Entry points
    // -----------------------------------------------------------------------

    public void scanDirectory(PsiDirectory directory) {
        if (directory == null) {
            return;
        }
        for (PsiElement child : directory.getChildren()) {
            if (child instanceof PsiDirectory sub) {
                scanDirectory(sub);
            } else if (child instanceof PsiJavaFile file) {
                for (PsiClass psiClass : file.getClasses()) {
                    scanClass(psiClass);
                }
            }
        }
    }

    public void scanClasses(Iterable<PsiClass> classes) {
        for (PsiClass psiClass : classes) {
            scanClass(psiClass);
        }
    }

    public void scanClass(PsiClass psiClass) {
        if (psiClass == null) {
            return;
        }
        // Inner classes are scanned too: controllers are frequently declared as
        // static nested classes inside a gateway module.
        for (PsiClass inner : psiClass.getInnerClasses()) {
            scanClass(inner);
        }
        if (psiClass.isAnnotationType() || psiClass.isEnum()) {
            return;
        }
        // A class with a hand written prefix is an API on purpose, even when no
        // controller annotation can be found (an SDK interface usually has none).
        boolean declared = !rules.overridePathsFor(psiClass).isEmpty();
        if (!declared && !rules.acceptsAsController(psiClass) && !hasControllerImplementor(psiClass)) {
            return;
        }
        // @Hidden on the type, or hidden = true on its @Operation, removes it entirely.
        if (rules.isHidden(psiClass)) {
            return;
        }
        for (PsiMethod method : routeMethods(psiClass)) {
            scanMethod(psiClass, method);
        }
    }

    /**
     * Declared methods carrying a route, plus the inherited ones coming from an
     * interface or super class.
     *
     * <p>Declaring the mapping on an interface and the class level prefix on the
     * implementation is a common pattern, so the inherited route still belongs to
     * the implementation class. A method the class overrides shadows the inherited
     * one and is therefore only counted once.</p>
     */
    private List<PsiMethod> routeMethods(PsiClass psiClass) {
        List<PsiMethod> result = new ArrayList<>();
        Set<String> claimed = new LinkedHashSet<>();
        List<PsiMethod> inherited = inheritedMethods(psiClass);

        for (PsiMethod method : psiClass.getMethods()) {
            claimed.add(signatureOf(method));
            if (!rules.routeMatches(method).isEmpty()) {
                result.add(method);
                continue;
            }
            // An implementation may override a handler without repeating its
            // annotations: Spring still routes it through the interface mapping.
            PsiMethod declared = findSameSignature(inherited, method);
            if (declared != null && !rules.routeMatches(declared).isEmpty()) {
                result.add(declared);
            }
        }

        for (PsiMethod other : inherited) {
            if (claimed.add(signatureOf(other)) && !rules.routeMatches(other).isEmpty()) {
                result.add(other);
            }
        }
        return result;
    }

    private static PsiMethod findSameSignature(List<PsiMethod> candidates, PsiMethod method) {
        String signature = signatureOf(method);
        for (PsiMethod candidate : candidates) {
            if (signatureOf(candidate).equals(signature)) {
                return candidate;
            }
        }
        return null;
    }

    /** Methods declared by the super types, nearest declaration first. */
    private static List<PsiMethod> inheritedMethods(PsiClass psiClass) {
        List<PsiMethod> result = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        List<PsiClass> pending = new ArrayList<>(List.of(psiClass.getSupers()));
        while (!pending.isEmpty()) {
            PsiClass next = pending.remove(0);
            if (next == null) {
                continue;
            }
            String name = next.getQualifiedName();
            if ("java.lang.Object".equals(name) || (name != null && !visited.add(name))) {
                continue;
            }
            result.addAll(List.of(next.getMethods()));
            pending.addAll(List.of(next.getSupers()));
        }
        return result;
    }

    private static String signatureOf(PsiMethod method) {
        StringBuilder builder = new StringBuilder(method.getName()).append('(');
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            builder.append(parameter.getType().getCanonicalText()).append(',');
        }
        return builder.append(')').toString();
    }

    // -----------------------------------------------------------------------
    // Method level
    // -----------------------------------------------------------------------

    private void scanMethod(PsiClass psiClass, PsiMethod method) {
        if (rules.isHidden(method) || declaredHidden(psiClass, method)) {
            return;
        }
        List<RuleMapper.RouteMatch> matches = rules.routeMatches(method);
        if (matches.isEmpty()) {
            return;
        }

        List<String> classPrefixes = prefixesFor(psiClass);

        for (RuleMapper.RouteMatch match : matches) {
            // Each declaration carries its own verb: a method may mix @GetMapping and
            // @PostMapping, and a bare @RequestMapping declares none (fallback GET).
            String verb = match.httpMethod == null || match.httpMethod.isBlank()
                    ? "GET" : match.httpMethod;
            List<String> methodPaths = match.paths.isEmpty() ? List.of("") : match.paths;
            for (String prefix : classPrefixes) {
                for (String methodPath : methodPaths) {
                    ApiEndpoint endpoint = buildEndpoint(psiClass, method, prefix, methodPath, verb);
                    if (endpoint == null) {
                        continue;
                    }
                    // The same route can be reached twice when a mapping is declared
                    // both on an interface and on its implementation: keep it once.
                    for (String path : endpoint.getPaths()) {
                        if (!seenRoutes.add(verb + " " + path)) {
                            endpoint = null;
                            break;
                        }
                    }
                    if (endpoint != null) {
                        endpoints.add(endpoint);
                    }
                }
            }
        }
    }

    /**
     * Class level path fragments that apply to a route declared on {@code psiClass}.
     *
     * <p>Declaring the routes on a shared API interface and the URL prefix on the
     * implementation is common: {@code AgentApi} holds the {@code @PostMapping}s while
     * {@code AgentServer} carries {@code @RequestMapping("/agent")}. When the scanned
     * class says nothing about its own prefix, the implementations fill it in.</p>
     */
    private List<String> prefixesFor(PsiClass psiClass) {
        List<String> own = rules.classPathsWithSupers(psiClass);
        if (hasContent(own)) {
            return own.isEmpty() ? List.of("") : own;
        }
        List<String> fromImplementations = new ArrayList<>();
        for (PsiClass implementation : implementationsOf(psiClass)) {
            for (String prefix : rules.classPathsWithSupers(implementation)) {
                if (!prefix.isEmpty() && !fromImplementations.contains(prefix)) {
                    fromImplementations.add(prefix);
                }
            }
        }
        if (!fromImplementations.isEmpty()) {
            return fromImplementations;
        }
        // Last resort: prefixes the user declared by hand for this class, which is
        // the only way to get a URL for an SDK interface without an implementation.
        List<String> declared = rules.overridePathsFor(psiClass);
        if (!declared.isEmpty()) {
            return declared;
        }
        return List.of("");
    }

    private static boolean hasContent(List<String> paths) {
        for (String path : paths) {
            if (path != null && !path.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Whether some implementation of this type is a controller. */
    private boolean hasControllerImplementor(PsiClass psiClass) {
        if (!psiClass.isInterface() && !psiClass.hasModifierProperty(com.intellij.psi.PsiModifier.ABSTRACT)) {
            return false;
        }
        for (PsiClass implementation : implementationsOf(psiClass)) {
            if (rules.acceptsAsController(implementation)) {
                return true;
            }
        }
        return false;
    }

    /** Concrete classes implementing or extending {@code psiClass}. */
    private List<PsiClass> implementationsOf(PsiClass psiClass) {
        List<PsiClass> result = new ArrayList<>();
        if (psiClass == null || project == null) {
            return result;
        }
        try {
            for (PsiClass candidate : ClassInheritorsSearch
                    .search(psiClass, GlobalSearchScope.projectScope(project), true)
                    .findAll()) {
                if (!candidate.isInterface()
                        && !candidate.hasModifierProperty(com.intellij.psi.PsiModifier.ABSTRACT)) {
                    result.add(candidate);
                }
            }
        } catch (Exception ignored) {
            // An unimplemented search must not abort the whole scan.
        }
        return result;
    }

    /** The group of an endpoint: the class tag, else the tag of a super type. */
    private List<String> tagsOf(PsiClass psiClass) {
        List<String> tags = rules.tagsFor(psiClass);
        if (!tags.isEmpty()) {
            return tags;
        }
        for (PsiClass superType : rules.hierarchyOf(psiClass)) {
            List<String> inherited = rules.tagsFor(superType);
            if (!inherited.isEmpty()) {
                return inherited;
            }
        }
        return List.of(psiClass.getName() == null ? "default" : psiClass.getName());
    }

    /**
     * Whether the route was excluded where it is actually declared.
     *
     * <p>{@code @Hidden} is usually put on the shared API interface, while the
     * endpoint itself is produced from the implementation. Checking only the
     * scanned class would let those hidden routes back into the document.</p>
     */
    private boolean declaredHidden(PsiClass psiClass, PsiMethod method) {
        // A mapping declared by the class itself always wins: the implementation may
        // expose a handler that the hidden SDK interface does not declare as a route.
        if (method.getContainingClass() == psiClass) {
            return false;
        }
        for (PsiMethod declaration : sameSignatureInSupers(psiClass, method)) {
            if (rules.isHidden(declaration) || rules.isHidden(declaration.getContainingClass())) {
                return true;
            }
        }
        return false;
    }

    private static List<PsiMethod> sameSignatureInSupers(PsiClass psiClass, PsiMethod method) {
        List<PsiMethod> result = new ArrayList<>();
        String signature = signatureOf(method);
        for (PsiMethod candidate : inheritedMethods(psiClass)) {
            if (signatureOf(candidate).equals(signature)) {
                result.add(candidate);
            }
        }
        return result;
    }

    private ApiEndpoint buildEndpoint(PsiClass psiClass,
                                      PsiMethod method,
                                      String classPrefix,
                                      String methodPath,
                                      String httpMethod) {
        ApiEndpoint endpoint = new ApiEndpoint();
        endpoint.setClassName(psiClass.getName());
        endpoint.setMethodName(method.getName());
        endpoint.setHttpMethod(httpMethod == null || httpMethod.isBlank() ? "GET" : httpMethod);

        String fullPath = joinPath(classPrefix, methodPath);
        endpoint.getPaths().add(fullPath);

        String description = rules.descriptionFor(method);
        if (description == null || description.isBlank()) {
            // The operation summary often lives on the interface declaration only.
            for (PsiMethod declaration : sameSignatureInSupers(psiClass, method)) {
                description = rules.descriptionFor(declaration);
                if (description != null && !description.isBlank()) {
                    break;
                }
            }
        }
        if (description == null || description.isBlank()) {
            description = DocUtil.firstSentence(DocUtil.docOf(method));
            for (PsiMethod declaration : sameSignatureInSupers(psiClass, method)) {
                if (description != null && !description.isBlank()) {
                    break;
                }
                description = DocUtil.firstSentence(DocUtil.docOf(declaration));
            }
        }
        if (description == null || description.isBlank()) {
            description = method.getName();
        }
        endpoint.setDescription(description);

        List<String> tags = tagsOf(psiClass);
        endpoint.getTags().addAll(tags);

        endpoint.setDeprecated(AnnotationUtil.hasQualifiedAnnotation(method, "java.lang.Deprecated"));

        // --- Parameters -----------------------------------------------------
        ApiEndpoint.Body body = null;
        for (PsiParameter parameter : method.getParameterList().getParameters()) {
            RuleMapper.ParamBinding binding = rules.resolveParameter(parameter);
            if (binding != null && "ignore".equals(binding.in)) {
                // Supplied by the server (session attribute, hidden swagger param).
                continue;
            }
            if (binding == null) {
                if (isServletType(parameter.getType())) {
                    // Injected by the container, never part of the contract.
                    continue;
                }
                if (isFile(parameter.getType())) {
                    // An unannotated upload parameter: the whole request is multipart.
                    binding = new RuleMapper.ParamBinding();
                    binding.in = "query";
                    binding.name = parameter.getName();
                    binding.required = true;
                } else if (isComplex(parameter.getType()) && body == null
                        && ("POST".equals(httpMethod) || "PUT".equals(httpMethod) || "PATCH".equals(httpMethod))) {
                    body = new ApiEndpoint.Body();
                    body.required = true;
                    body.schema = asObjectSchema(schemas.schemaFor(parameter.getType()));
                    continue;
                } else if (isSimple(parameter.getType())) {
                    binding = new RuleMapper.ParamBinding();
                    binding.in = "query";
                    binding.name = parameter.getName();
                    binding.required = false;
                } else {
                    // Spring binds a plain object on a GET/DELETE method as query
                    // parameters, so flatten its fields instead of dropping them.
                    List<ApiEndpoint.Param> expanded = expandQueryParams(parameter.getType());
                    if (expanded.isEmpty()) {
                        continue;
                    }
                    endpoint.getParams().addAll(expanded);
                    continue;
                }
            }

            // A user-declared "required" marker wins over any per-annotation default.
            if (!"body".equals(binding.in) && !"path".equals(binding.in)
                    && rules.matchesRequiredRule(parameter)) {
                binding.required = true;
            }

            if ("body".equals(binding.in)) {
                if (body == null) {
                    body = new ApiEndpoint.Body();
                    body.required = binding.required;
                    body.schema = asObjectSchema(schemas.schemaFor(parameter.getType()));
                    body.description = binding.description;
                    if (isFile(parameter.getType())) {
                        body.contentType = "multipart/form-data";
                    }
                }
                continue;
            }

            if (isFile(parameter.getType())) {
                if (body == null) {
                    body = new ApiEndpoint.Body();
                    body.contentType = "multipart/form-data";
                    body.required = binding.required;
                    body.schema = new LinkedHashMap<>();
                    body.schema.put("type", "object");
                    body.schema.put("properties", new LinkedHashMap<>());
                }
                Object existing = body.schema.get("properties");
                Map<String, Object> props;
                if (existing instanceof Map<?, ?> map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> cast = (Map<String, Object>) map;
                    props = cast;
                } else {
                    // The body was a $ref or an empty schema: start a fresh object so
                    // multipart fields always have somewhere to land.
                    props = new LinkedHashMap<>();
                    body.schema = new LinkedHashMap<>();
                    body.schema.put("type", "object");
                    body.schema.put("properties", props);
                }
                Map<String, Object> fileSchema = new LinkedHashMap<>();
                fileSchema.put("type", "string");
                fileSchema.put("format", "binary");
                props.put(binding.name, fileSchema);
                continue;
            }

            ApiEndpoint.Param param = new ApiEndpoint.Param(binding.name);
            param.in = binding.in;
            param.required = binding.required;
            param.description = binding.description;
            if (param.description == null) {
                param.description = documentedDescription(parameter);
            }
            if (param.description == null) {
                param.description = DocUtil.firstSentence(DocUtil.docOf(parameter));
            }
            param.schema = asObjectSchema(schemas.schemaFor(parameter.getType()));
            endpoint.getParams().add(param);
        }

        if (body != null) {
            endpoint.setBody(body);
        }

        applyDocumentedParameters(method, endpoint);
        fillMissingPathParameters(endpoint);

        PsiType returnType = method.getReturnType();
        if (returnType != null && !com.intellij.psi.PsiTypes.voidType().equals(returnType)) {
            endpoint.setResponseType(method.getReturnType().getPresentableText());
            Map<String, Object> schema = asObjectSchema(schemas.schemaFor(returnType));
            if (isViewController(method)) {
                // A view handler renders HTML; publishing it as JSON is misleading.
                endpoint.getResponseSchema().put("type", "string");
            } else if (isDownload(method)) {
                // A raw ResponseEntity carries the file in its body, not a model.
                endpoint.getResponseSchema().put("type", "string");
                endpoint.getResponseSchema().put("format", "binary");
            } else {
                endpoint.getResponseSchema().putAll(schema);
            }
        } else {
            // A void handler streams the payload (file download, SSE) or returns
            // nothing; leaving the schema empty keeps the response content-less
            // instead of claiming an empty object.
            endpoint.setResponseType("void");
        }
        endpoint.setResponseDescription("OK");

        return endpoint;
    }

    /**
     * Applies {@code @Parameters({@Parameter(name=..., description=...)})} declared on
     * the method to the matching parameters. Swagger 2 documented parameters there
     * rather than at the argument, and that is still common in older code bases.
     */
    private static void applyDocumentedParameters(PsiMethod method, ApiEndpoint endpoint) {
        List<PsiAnnotation> documented = new ArrayList<>();
        documented.addAll(AnnotationUtil.nested(method, "io.swagger.v3.oas.annotations.Parameters", "value"));
        documented.addAll(AnnotationUtil.nested(method, "ApiImplicitParams", "value"));
        for (PsiAnnotation annotation : documented) {
            String name = AnnotationUtil.stringValue(annotation, "name");
            if (name == null || name.isBlank()) {
                continue;
            }
            for (ApiEndpoint.Param param : endpoint.getParams()) {
                if (!name.equals(param.name)) {
                    continue;
                }
                String description = AnnotationUtil.stringValue(annotation, "description");
                if (description == null || description.isBlank()) {
                    description = AnnotationUtil.stringValue(annotation, "value");
                }
                if (description != null && !description.isBlank()) {
                    param.description = description;
                }
                if (!"path".equals(param.in) && AnnotationUtil.booleanValue(annotation, "required")) {
                    param.required = true;
                }
            }
        }
    }

    /**
     * A path template placeholder without a matching parameter is invalid OpenAPI.
     * Some handlers rely on the placeholder alone (or a framework convention), so
     * synthesise the missing path parameter as a required string instead of
     * publishing a broken document.
     */
    private static void fillMissingPathParameters(ApiEndpoint endpoint) {
        java.util.Set<String> declared = new java.util.HashSet<>();
        for (ApiEndpoint.Param param : endpoint.getParams()) {
            if ("path".equals(param.in)) {
                declared.add(param.name);
            }
        }
        java.util.Set<String> missing = new java.util.LinkedHashSet<>();
        for (String path : endpoint.getPaths()) {
            java.util.regex.Matcher matcher = PATH_VARIABLE.matcher(path == null ? "" : path);
            while (matcher.find()) {
                String name = matcher.group(1);
                if (!declared.contains(name)) {
                    missing.add(name);
                }
            }
        }
        for (String name : missing) {
            ApiEndpoint.Param promoted = null;
            for (ApiEndpoint.Param existing : endpoint.getParams()) {
                if (name.equals(existing.name) && "query".equals(existing.in)) {
                    promoted = existing;
                    break;
                }
            }
            if (promoted != null) {
                // The handler takes the value from the template, not the query string.
                promoted.in = "path";
                promoted.required = true;
            } else {
                ApiEndpoint.Param param = new ApiEndpoint.Param(name);
                param.in = "path";
                param.required = true;
                param.schema = new LinkedHashMap<>(Map.of("type", "string"));
                endpoint.getParams().add(param);
            }
        }
    }

    /**
     * Turns a plain object parameter into one query parameter per property, which is
     * how Spring binds {@code list(PageQuery query)} on a GET method.
     */
    private List<ApiEndpoint.Param> expandQueryParams(PsiType type) {
        List<ApiEndpoint.Param> params = new ArrayList<>();
        Map<String, Object> schema = schemas.schemaFor(type);
        Map<String, Object> definition = schema;
        Object ref = schema == null ? null : schema.get("$ref");
        if (ref instanceof String reference) {
            definition = schemas.getComponents().get(reference.substring(reference.lastIndexOf('/') + 1));
        }
        if (definition == null) {
            return params;
        }
        Object rawProperties = definition.get("properties");
        if (!(rawProperties instanceof Map<?, ?> properties) || properties.isEmpty()) {
            return params;
        }
        java.util.Set<String> required = new java.util.LinkedHashSet<>();
        if (definition.get("required") instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                required.add(String.valueOf(item));
            }
        }
        for (Map.Entry<?, ?> entry : properties.entrySet()) {
            String name = String.valueOf(entry.getKey());
            ApiEndpoint.Param param = new ApiEndpoint.Param(name);
            param.in = "query";
            param.required = required.contains(name);
            if (entry.getValue() instanceof Map<?, ?> property) {
                @SuppressWarnings("unchecked")
                Map<String, Object> propertySchema = (Map<String, Object>) property;
                param.schema = asObjectSchema(propertySchema);
                Object description = propertySchema.get("description");
                if (description instanceof String text && !text.isBlank()) {
                    param.description = text;
                }
            } else {
                param.schema = new LinkedHashMap<>(Map.of("type", "string"));
            }
            params.add(param);
        }
        return params;
    }

    private static Map<String, Object> asObjectSchema(Map<String, Object> schema) {
        return schema == null ? new LinkedHashMap<>() : schema;
    }

    /** Response wrappers that may carry a raw payload or an arbitrary type. */
    private static final java.util.Set<String> WRAPPER_TYPES = java.util.Set.of(
            "org.springframework.http.ResponseEntity", "org.springframework.http.HttpEntity",
            "ResponseEntity", "HttpEntity");

    /** Return types that stream bytes instead of a JSON model. */
    private static final java.util.Set<String> STREAM_TYPES = java.util.Set.of(
            "java.io.InputStream", "java.io.File", "java.io.OutputStream",
            "InputStream", "File", "OutputStream", "Resource",
            "org.springframework.core.io.Resource", "org.springframework.core.io.InputStreamResource",
            "org.springframework.core.io.FileSystemResource", "org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody");

    /** Matches {@code {id}} placeholders inside a route template. */
    private static final java.util.regex.Pattern PATH_VARIABLE =
            java.util.regex.Pattern.compile("\\{([^}/]+)}");

    /** Simple names of scalar types, used when a type cannot be fully resolved. */
    private static final Set<String> SIMPLE_TYPE_NAMES = Set.of(
            "String", "CharSequence", "Integer", "Long", "Boolean", "Double", "Float",
            "Short", "Byte", "Character", "BigDecimal", "BigInteger", "StringBuilder",
            "UUID", "LocalDate", "LocalDateTime", "LocalTime", "Instant", "ZonedDateTime",
            "OffsetDateTime", "OffsetTime", "Date");

    private static final Set<String> CONTAINER_TYPE_NAMES = Set.of(
            "List", "ArrayList", "LinkedList", "Set", "LinkedHashSet", "TreeSet",
            "Collection", "Iterable", "Map", "HashMap", "LinkedHashMap", "TreeMap",
            "Optional", "ResponseEntity", "Page", "Pageable");

    private static boolean isSimple(PsiType type) {
        if (type == null) {
            return false;
        }
        String text = type.getCanonicalText();
        switch (text) {
            case "java.lang.String", "java.lang.Integer", "java.lang.Long", "java.lang.Boolean",
                 "java.lang.Double", "java.lang.Float", "java.lang.Short", "java.lang.Byte",
                 "java.lang.Character", "java.math.BigDecimal", "java.math.BigInteger",
                 "java.lang.StringBuilder", "java.util.UUID",
                 "int", "long", "boolean", "double", "float", "short", "byte", "char" -> {
                return true;
            }
            default -> {
                if (text.startsWith("java.time.")) {
                    return true;
                }
            }
        }
        // Partially indexed projects report only the simple name, so fall back to it.
        return SIMPLE_TYPE_NAMES.contains(type.getPresentableText());
    }

    private static boolean isComplex(PsiType type) {
        if (type == null || isSimple(type)) {
            return false;
        }
        String text = type.getCanonicalText();
        if (text.startsWith("java.util.List") || text.startsWith("java.util.Set")
                || text.startsWith("java.util.Map") || text.startsWith("java.util.Collection")) {
            return false;
        }
        return !CONTAINER_TYPE_NAMES.contains(type.getPresentableText());
    }

    /** Container-injected parameters that must never become part of the API contract. */
    /**
     * A handler returning a raw {@code ResponseEntity}, {@code HttpEntity} or
     * stream writes bytes straight to the response: the schema is unknown, and
     * claiming a JSON object would be wrong.
     */
    /**
     * A {@code @Controller} method returning {@code ModelAndView} or {@code String}
     * (with no {@code @ResponseBody}) resolves a view template, so its payload is
     * HTML rather than a JSON model.
     */
    private static boolean isViewController(PsiMethod method) {
        PsiClass owning = method.getContainingClass();
        if (owning == null || AnnotationUtil.find(owning, "RestController") != null) {
            return false;
        }
        if (AnnotationUtil.find(method, "ResponseBody") != null
                || AnnotationUtil.find(owning, "ResponseBody") != null) {
            return false;
        }
        PsiType returnType = method.getReturnType();
        if (returnType == null) {
            return false;
        }
        String text = returnType.getCanonicalText();
        return "org.springframework.web.servlet.ModelAndView".equals(text)
                || "ModelAndView".equals(text);
    }

    private static boolean isDownload(PsiMethod method) {
        PsiType returnType = method.getReturnType();
        if (returnType == null) {
            return false;
        }
        PsiType type = returnType;
        if (type instanceof com.intellij.psi.PsiClassType classType) {
            String qualified = classType.resolve() == null
                    ? classType.getClassName() : classType.resolve().getQualifiedName();
            if (WRAPPER_TYPES.contains(qualified)) {
                PsiType[] arguments = classType.getParameters();
                if (arguments.length == 0) {
                    // A raw wrapper writes whatever the handler put in the body.
                    return true;
                }
                type = arguments[0];
                if (type instanceof com.intellij.psi.PsiWildcardType wildcard && wildcard.getBound() != null) {
                    type = wildcard.getBound();
                }
            }
        }
        String text = type.getCanonicalText();
        return STREAM_TYPES.contains(text)
                || (text.endsWith("[]") && text.startsWith("byte"));
    }


    /**
     * Swagger documents the parameter at the annotation, not in javadoc, so
     * {@code @Parameter(description = ...)} wins for the common case; the older
     * {@code @ApiParam} keeps the text in {@code value}.
     */
    private static String documentedDescription(PsiParameter parameter) {
        String text = AnnotationUtil.stringValue(parameter, "io.swagger.v3.oas.annotations.Parameter", "description");
        if (text == null || text.isBlank()) {
            text = AnnotationUtil.stringValue(parameter, "ApiParam", "value");
        }
        return text == null || text.isBlank() ? null : text;
    }

    private static boolean isServletType(PsiType type) {
        if (type == null) {
            return false;
        }
        String simple = type.getPresentableText();
        return "HttpServletRequest".equals(simple)
                || "HttpServletResponse".equals(simple)
                || "HttpSession".equals(simple)
                || "ServletRequest".equals(simple)
                || "ServletResponse".equals(simple)
                || "WebRequest".equals(simple)
                || "Principal".equals(simple)
                || "Authentication".equals(simple)
                || "Model".equals(simple)
                || "ModelMap".equals(simple)
                || "Errors".equals(simple)
                || "BindingResult".equals(simple)
                || "Locale".equals(simple)
                || "UriComponentsBuilder".equals(simple)
                || "OutputStream".equals(simple)
                || "Writer".equals(simple)
                || "RedirectAttributes".equals(simple)
                || "ServerHttpRequest".equals(simple)
                || "ServerHttpResponse".equals(simple)
                || "ServerWebExchange".equals(simple);
    }

    private static boolean isFile(PsiType type) {
        if (type == null) {
            return false;
        }
        String text = type.getCanonicalText();
        return text.equals("org.springframework.web.multipart.MultipartFile")
                || text.equals("java.io.File")
                || text.equals("java.io.InputStream")
                || text.equals("org.springframework.core.io.Resource")
                || "MultipartFile".equals(type.getPresentableText());
    }

    static String joinPath(String prefix, String suffix) {
        String a = prefix == null ? "" : prefix.trim();
        String b = suffix == null ? "" : suffix.trim();
        a = a.replaceAll("/+$", "");
        b = b.replaceAll("^/+", "");
        if (a.isEmpty() && b.isEmpty()) {
            return "/";
        }
        String joined = ("/" + a + "/" + b).replaceAll("/{2,}", "/");
        if (joined.length() > 1 && joined.endsWith("/")) {
            joined = joined.substring(0, joined.length() - 1);
        }
        return joined;
    }
}
