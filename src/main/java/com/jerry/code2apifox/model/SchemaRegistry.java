package com.jerry.code2apifox.model;

import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiEllipsisType;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.TypeConversionUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Translates PSI types into OpenAPI 3.0 schema fragments and collects the named
 * component schemas for every class it walks into.
 *
 * <p>Type arguments are substituted on the way down, so {@code Result<User>}
 * becomes a {@code Result_User} component whose {@code data} property is a real
 * reference to {@code User} instead of an untyped {@code object}.</p>
 */
public class SchemaRegistry {

    private static final int MAX_DEPTH = 10;

    /** Jackson's annotation that renames a property; honoured on fields and getters. */
    private static final String JSON_PROPERTY = "com.fasterxml.jackson.annotation.JsonProperty";
    private static final String JSON_IGNORE = "com.fasterxml.jackson.annotation.JsonIgnore";

    /** Swagger/OpenAPI annotations that carry a human readable field description. */
    private static final List<String> DESCRIPTION_ANNOTATIONS = List.of(
            "io.swagger.v3.oas.annotations.media.Schema",
            "io.swagger.annotations.ApiModelProperty");
    private static final List<String> DESCRIPTION_ATTRIBUTES = List.of(
            "description", "value");

    /** Validation annotations that mark a property as required. */
    private static final List<String> REQUIRED_ANNOTATIONS = List.of(
            "jakarta.validation.constraints.NotNull",
            "javax.validation.constraints.NotNull",
            "jakarta.validation.constraints.NotBlank",
            "javax.validation.constraints.NotBlank",
            "jakarta.validation.constraints.NotEmpty",
            "javax.validation.constraints.NotEmpty",
            "org.jetbrains.annotations.NotNull",
            "lombok.NonNull");

    private final Map<String, Map<String, Object>> components = new TreeMap<>();
    private final java.util.function.Predicate<com.intellij.psi.PsiModifierListOwner> ignoredField;

    /**
     * Type arguments of the component currently being described, keyed by parameter
     * name. {@code PsiSubstitutor.substitute} leaves {@code List<T>} untouched in
     * partially resolved projects, so the name mapping is applied explicitly.
     */
    private final java.util.Deque<Map<String, PsiType>> typeBindings = new java.util.ArrayDeque<>();

    public SchemaRegistry() {
        this(null);
    }

    public SchemaRegistry(com.jerry.code2apifox.settings.RuleMapper rules) {
        this.ignoredField = rules == null ? null : rules::isIgnoredField;
    }

    public Map<String, Map<String, Object>> getComponents() {
        return components;
    }

    public Map<String, Object> schemaFor(PsiType type) {
        return schemaFor(type, PsiSubstitutor.EMPTY, 0);
    }

    public Map<String, Object> schemaFor(PsiType type, PsiSubstitutor substitutor, int depth) {
        Map<String, Object> schema = new LinkedHashMap<>();
        if (type == null || depth > MAX_DEPTH) {
            return schema;
        }
        if (substitutor != null && substitutor != PsiSubstitutor.EMPTY) {
            type = substitutor.substitute(type);
        }
        if (type instanceof PsiArrayType arrayType) {
            return arrayOf(schemaFor(arrayType.getComponentType(), null, depth + 1));
        }
        if (type instanceof PsiEllipsisType ellipsis) {
            return arrayOf(schemaFor(ellipsis.getComponentType(), null, depth + 1));
        }
        if (type instanceof PsiPrimitiveType primitive) {
            return primitiveSchema(primitive.getCanonicalText());
        }
        if (!(type instanceof PsiClassType classType)) {
            schema.put("type", "object");
            return schema;
        }

        PsiClassType.ClassResolveResult resolved = classType.resolveGenerics();
        PsiClass psiClass = resolved.getElement();
        if (psiClass == null) {
            // The type is not on the index (another module, an unresolved jar).
            // Fall back to simple-name knowledge so common wrappers still unwrap.
            Map<String, Object> fallback = nameBasedSchema(classType);
            if (fallback != null) {
                return fallback;
            }
            schema.put("type", "object");
            return schema;
        }
        PsiSubstitutor classSubstitutor = resolved.getSubstitutor();
        if (psiClass instanceof PsiTypeParameter typeParameter) {
            PsiType bound = binding(typeParameter);
            if (bound != null) {
                return schemaFor(bound, substitutor, depth + 1);
            }
            schema.put("type", "object");
            return schema;
        }

        String qualifiedName = psiClass.getQualifiedName();

        // Containers: List/Set/Collection -> array
        if (isSubclassOf(psiClass, "java.lang.Iterable")) {
            PsiType[] parameters = classType.getParameters();
            if (parameters.length > 0) {
                return arrayOf(schemaFor(parameters[0], classSubstitutor, depth + 1));
            }
            return arrayOf(Map.of("type", "object"));
        }

        // Map -> object with additionalProperties
        if (isSubclassOf(psiClass, "java.util.Map")) {
            schema.put("type", "object");
            PsiType[] parameters = classType.getParameters();
            if (parameters.length >= 2) {
                schema.put("additionalProperties", schemaFor(parameters[1], classSubstitutor, depth + 1));
            } else {
                schema.put("additionalProperties", Map.of("type", "object"));
            }
            return schema;
        }

        // Transparent wrappers
        if ("java.util.Optional".equals(qualifiedName)) {
            PsiType[] parameters = classType.getParameters();
            if (parameters.length == 1) {
                return schemaFor(parameters[0], classSubstitutor, depth + 1);
            }
        }
        if ("org.springframework.http.ResponseEntity".equals(qualifiedName)
                || "java.util.concurrent.CompletableFuture".equals(qualifiedName)
                || "reactor.core.publisher.Mono".equals(qualifiedName)
                || "reactor.core.publisher.Flux".equals(qualifiedName)) {
            PsiType[] parameters = classType.getParameters();
            if (parameters.length == 1) {
                return schemaFor(parameters[0], classSubstitutor, depth + 1);
            }
        }

        Map<String, Object> scalar = scalarSchema(qualifiedName);
        if (scalar != null) {
            return scalar;
        }

        if (psiClass.isEnum()) {
            schema.put("type", "string");
            List<Object> values = new ArrayList<>();
            for (PsiField field : psiClass.getFields()) {
                if (field instanceof com.intellij.psi.PsiEnumConstant) {
                    values.add(field.getName());
                }
            }
            if (!values.isEmpty()) {
                schema.put("enum", values);
            }
            return schema;
        }

        if (isFileType(qualifiedName)) {
            schema.put("type", "string");
            schema.put("format", "binary");
            return schema;
        }

        return reference(psiClass, classType, classSubstitutor, depth);
    }

    /**
     * Best-effort schema for a type the index could not resolve, based on its
     * simple name. Keeps {@code ResponseEntity<List<User>>} or {@code List<Foo>}
     * from degrading into a bare string when a module is only partially resolved.
     */
    private Map<String, Object> nameBasedSchema(PsiClassType classType) {
        String simple = classType.getClassName();
        if (simple == null) {
            return null;
        }
        PsiType[] parameters = classType.getParameters();
        switch (simple) {
            case "List", "ArrayList", "LinkedList", "Set", "LinkedHashSet", "TreeSet",
                 "Collection", "Iterable", "Stream" -> {
                return arrayOf(parameters.length > 0
                        ? schemaFor(parameters[0], null, 1) : Map.of("type", "object"));
            }
            case "Map", "HashMap", "LinkedHashMap", "TreeMap", "ConcurrentHashMap" -> {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("type", "object");
                map.put("additionalProperties", parameters.length >= 2
                        ? schemaFor(parameters[1], null, 1) : Map.of("type", "object"));
                return map;
            }
            case "Optional", "ResponseEntity", "CompletableFuture", "Mono", "Flux",
                 "DeferredResult", "Callable", "HttpEntity" -> {
                if (parameters.length == 1) {
                    return schemaFor(parameters[0], null, 1);
                }
                return new LinkedHashMap<>(Map.of("type", "object"));
            }
            default -> {
                return scalarSchemaBySimpleName(simple);
            }
        }
    }

    /** Scalar lookup by simple name, used when the class could not be resolved. */
    private static Map<String, Object> scalarSchemaBySimpleName(String simple) {
        return switch (simple) {
            case "String", "CharSequence", "Character", "StringBuilder", "UUID", "URI", "URL" ->
                    single("type", "string");
            case "Boolean" -> single("type", "boolean");
            case "Integer", "Short", "Byte" -> single("type", "integer");
            case "Long" -> integer("int64");
            case "Float" -> single("type", "number");
            case "Double", "BigDecimal" -> number("double");
            case "BigInteger" -> integer("int64");
            case "LocalDate", "Date" -> formatted("date");
            case "LocalDateTime", "Timestamp", "Instant", "ZonedDateTime", "OffsetDateTime" ->
                    formatted("date-time");
            case "LocalTime", "OffsetTime" -> formatted("time");
            case "Object" -> single("type", "object");
            default -> null;
        };
    }

    private Map<String, Object> reference(PsiClass psiClass,
                                          PsiClassType classType,
                                          PsiSubstitutor classSubstitutor,
                                          int depth) {
        String name = componentName(psiClass, classType);
        if (!components.containsKey(name)) {
            // Reserve the slot first so self-referencing types terminate.
            components.put(name, new LinkedHashMap<>(Map.of("type", "object")));
            typeBindings.push(bindingOf(psiClass, classType));
            Map<String, Object> definition;
            try {
                definition = describeClass(psiClass, classSubstitutor, depth);
            } finally {
                typeBindings.pop();
            }
            components.put(name, definition);
        }
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/schemas/" + name);
        return ref;
    }

    private Map<String, Object> describeClass(PsiClass psiClass, PsiSubstitutor substitutor, int depth) {
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("type", "object");
        String description = DocUtil.firstSentence(DocUtil.classDoc(psiClass));
        if (description != null && !description.isBlank()) {
            definition.put("description", description);
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();

        List<HierarchyLevel> levels = hierarchy(psiClass, substitutor);
        for (HierarchyLevel level : levels) {
            for (PsiField field : level.psiClass().getFields()) {
                if (field.hasModifierProperty(PsiModifier.STATIC)
                        || field.hasModifierProperty(PsiModifier.TRANSIENT)
                        || field.getName().startsWith("this$")) {
                    continue;
                }
                if (isIgnored(field)) {
                    continue;
                }
                String propertyName = AnnotationUtil.stringValue(field, JSON_PROPERTY, "value");
                if (propertyName == null || propertyName.isBlank()) {
                    propertyName = field.getName();
                }
                PsiType fieldType = field.getType();
                PsiSubstitutor levelSubstitutor = level.substitutor();
                if (levelSubstitutor != null && levelSubstitutor != PsiSubstitutor.EMPTY) {
                    fieldType = levelSubstitutor.substitute(fieldType);
                }
                Map<String, Object> property = schemaFor(fieldType, null, depth + 1);
                String fieldDoc = annotationDescription(field);
                if (fieldDoc == null || fieldDoc.isBlank()) {
                    fieldDoc = DocUtil.firstSentence(DocUtil.fieldDoc(field));
                }
                if (fieldDoc != null && !fieldDoc.isBlank()) {
                    if (property.containsKey("$ref") || "array".equals(property.get("type"))) {
                        Map<String, Object> wrapper = new LinkedHashMap<>();
                        wrapper.put("allOf", new ArrayList<>(List.of(property)));
                        wrapper.put("description", fieldDoc);
                        property = wrapper;
                    } else {
                        property.put("description", fieldDoc);
                    }
                }
                properties.put(propertyName, property);
                if (isRequiredField(field)) {
                    required.add(propertyName);
                }
            }
        }

        if (properties.isEmpty()) {
            for (HierarchyLevel level : levels) {
                for (PsiMethod method : level.psiClass().getMethods()) {
                    if (!isGetter(method) || method.getReturnType() == null) {
                        continue;
                    }
                    if (isIgnored(method)) {
                        continue;
                    }
                    PsiType returnType = method.getReturnType();
                    PsiSubstitutor levelSubstitutor = level.substitutor();
                    if (levelSubstitutor != null && levelSubstitutor != PsiSubstitutor.EMPTY) {
                        returnType = levelSubstitutor.substitute(returnType);
                    }
                    String name = AnnotationUtil.stringValue(method, JSON_PROPERTY, "value");
                    if (name == null || name.isBlank()) {
                        name = propertyNameOf(method);
                    }
                    Map<String, Object> property = schemaFor(returnType, null, depth + 1);
                    String doc = annotationDescription(method);
                    if (doc != null && !doc.isBlank()) {
                        property.put("description", doc);
                    }
                    properties.put(name, property);
                }
            }
        }

        if (!properties.isEmpty()) {
            definition.put("properties", properties);
        }
        if (!required.isEmpty()) {
            definition.put("required", required);
        }
        return definition;
    }

    /** One class of the inheritance chain together with the substitution in effect there. */
    private record HierarchyLevel(PsiClass psiClass, PsiSubstitutor substitutor) {
    }

    /**
     * Walks the class and its superclasses from the top down, so a subclass field
     * shadows a superclass field with the same name. Type arguments are carried
     * along the chain, keeping {@code Page<User> extends BaseResult<User>} correct.
     */
    /** Type arguments as written at the reference site, e.g. {@code PageInfo<AccessToken>}. */
    private static Map<String, PsiType> bindingOf(PsiClass psiClass, PsiClassType classType) {
        Map<String, PsiType> map = new LinkedHashMap<>();
        if (psiClass == null) {
            return map;
        }
        PsiTypeParameter[] parameters = psiClass.getTypeParameters();
        PsiType[] arguments = classType == null ? PsiType.EMPTY_ARRAY : classType.getParameters();
        for (int i = 0; i < parameters.length && i < arguments.length; i++) {
            String name = parameters[i].getName();
            if (name != null && !name.isEmpty()) {
                map.put(name, arguments[i]);
            }
        }
        return map;
    }

    /** The concrete type bound to {@code typeParameter} by an enclosing component. */
    private PsiType binding(PsiTypeParameter typeParameter) {
        String name = typeParameter.getName();
        if (name == null) {
            return null;
        }
        for (Map<String, PsiType> level : typeBindings) {
            PsiType bound = level.get(name);
            if (bound != null && !(bound instanceof PsiTypeParameter)) {
                return bound;
            }
        }
        return null;
    }

    private List<HierarchyLevel> hierarchy(PsiClass psiClass, PsiSubstitutor substitutor) {
        List<HierarchyLevel> reversed = new ArrayList<>();
        PsiClass current = psiClass;
        PsiSubstitutor currentSubstitutor = substitutor;
        int guard = 0;
        while (current != null && guard++ < 20) {
            reversed.add(new HierarchyLevel(current, currentSubstitutor));
            PsiClass superClass;
            try {
                superClass = current.getSuperClass();
            } catch (RuntimeException e) {
                superClass = null;
            }
            if (superClass == null || "java.lang.Object".equals(superClass.getQualifiedName())) {
                break;
            }
            currentSubstitutor = TypeConversionUtil.getSuperClassSubstitutor(
                    superClass, current, currentSubstitutor == null ? PsiSubstitutor.EMPTY : currentSubstitutor);
            current = superClass;
        }
        List<HierarchyLevel> ordered = new ArrayList<>(reversed.size());
        for (int i = reversed.size() - 1; i >= 0; i--) {
            ordered.add(reversed.get(i));
        }
        return ordered;
    }

    private static boolean isRequiredField(PsiField field) {
        for (String annotation : REQUIRED_ANNOTATIONS) {
            if (AnnotationUtil.hasQualifiedAnnotation(field, annotation)) {
                return true;
            }
        }
        return false;
    }

    private boolean isIgnored(com.intellij.psi.PsiModifierListOwner owner) {
        if (AnnotationUtil.hasQualifiedAnnotation(owner, JSON_IGNORE)) {
            return true;
        }
        return ignoredField != null && ignoredField.test(owner);
    }

    /** Reads a description from Swagger's {@code @Schema} / {@code @ApiModelProperty}. */
    private static String annotationDescription(com.intellij.psi.PsiModifierListOwner owner) {
        for (String annotation : DESCRIPTION_ANNOTATIONS) {
            for (String attribute : DESCRIPTION_ATTRIBUTES) {
                String value = AnnotationUtil.stringValue(owner, annotation, attribute);
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
        }
        return null;
    }

    private static boolean isGetter(PsiMethod method) {
        if (method.getParameterList().getParametersCount() != 0) {
            return false;
        }
        String name = method.getName();
        if ("getClass".equals(name)) {
            return false;
        }
        return (name.startsWith("get") && name.length() > 3 && Character.isUpperCase(name.charAt(3)))
                || (name.startsWith("is") && name.length() > 2 && Character.isUpperCase(name.charAt(2)));
    }

    private static String propertyNameOf(PsiMethod method) {
        String name = method.getName();
        String base = name.startsWith("is") ? name.substring(2) : name.substring(3);
        if (base.isEmpty()) {
            return name;
        }
        return Character.toLowerCase(base.charAt(0)) + base.substring(1);
    }

    private static boolean isSubclassOf(PsiClass psiClass, String fqn) {
        return InheritanceUtil.isInheritor(psiClass, fqn);
    }

    private static boolean isFileType(String qualifiedName) {
        if (qualifiedName == null) {
            return false;
        }
        return switch (qualifiedName) {
            case "java.io.File", "java.io.InputStream", "java.nio.file.Path",
                 "org.springframework.web.multipart.MultipartFile",
                 "org.springframework.core.io.Resource",
                 "jakarta.servlet.http.Part",
                 "javax.servlet.http.Part" -> true;
            default -> false;
        };
    }

    /** Stable component name; generic arguments are folded into the name. */
    public static String componentName(PsiClass psiClass, PsiClassType classType) {
        String base = psiClass.getName();
        if (base == null) {
            return "Anonymous";
        }
        if (classType == null) {
            return base;
        }
        PsiType[] arguments = classType.getParameters();
        if (arguments.length == 0) {
            return base;
        }
        StringBuilder sb = new StringBuilder(base);
        for (PsiType argument : arguments) {
            sb.append('_').append(simpleName(argument));
        }
        return sb.toString().replaceAll("[^A-Za-z0-9_]", "_");
    }

    private static String simpleName(PsiType type) {
        if (type instanceof PsiArrayType arrayType) {
            return simpleName(arrayType.getComponentType()) + "Array";
        }
        if (type instanceof PsiClassType classType) {
            PsiClass resolved = classType.resolve();
            // Unresolved types still carry a usable class name in the source;
            // falling back to it keeps generic arguments in the component name
            // instead of collapsing every List<Foo> into ..._Object.
            String name = resolved == null ? null : resolved.getName();
            if (name == null) {
                name = classType.getClassName();
            }
            if (name == null) {
                return "Object";
            }
            PsiType[] arguments = classType.getParameters();
            if (arguments.length == 0) {
                return name;
            }
            StringBuilder sb = new StringBuilder(name);
            for (PsiType argument : arguments) {
                sb.append(simpleName(argument));
            }
            return sb.toString();
        }
        return type.getPresentableText();
    }

    private Map<String, Object> arrayOf(Map<String, Object> item) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "array");
        schema.put("items", item);
        return schema;
    }

    private static Map<String, Object> primitiveSchema(String canonical) {
        return switch (canonical) {
            case "boolean" -> single("type", "boolean");
            case "byte", "short", "int", "char" -> single("type", "integer");
            case "long" -> integer("int64");
            case "float" -> single("type", "number");
            case "double" -> number("double");
            default -> single("type", "string");
        };
    }

    private static Map<String, Object> scalarSchema(String qualifiedName) {
        if (qualifiedName == null) {
            return null;
        }
        return switch (qualifiedName) {
            case "java.lang.String", "java.lang.CharSequence", "java.lang.Character", "char",
                 "java.lang.StringBuilder" -> single("type", "string");
            case "java.lang.Boolean", "boolean" -> single("type", "boolean");
            case "java.lang.Integer", "java.lang.Short", "java.lang.Byte", "int", "short", "byte" ->
                    single("type", "integer");
            case "java.lang.Long", "long" -> integer("int64");
            case "java.lang.Float", "float" -> single("type", "number");
            case "java.lang.Double", "double" -> number("double");
            case "java.math.BigDecimal" -> single("type", "number");
            case "java.math.BigInteger" -> integer("int64");
            case "java.time.LocalDate", "java.sql.Date" -> formatted("date");
            case "java.time.LocalDateTime", "java.sql.Timestamp", "java.util.Date",
                 "java.time.OffsetDateTime", "java.time.ZonedDateTime", "java.time.Instant" ->
                    formatted("date-time");
            case "java.time.LocalTime", "java.time.OffsetTime" -> formatted("time");
            case "java.util.UUID" -> formatted("uuid");
            case "java.net.URI", "java.net.URL" -> formatted("uri");
            case "java.lang.Object" -> single("type", "object");
            default -> null;
        };
    }

    private static Map<String, Object> single(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    private static Map<String, Object> integer(String format) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "integer");
        map.put("format", format);
        return map;
    }

    private static Map<String, Object> number(String format) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "number");
        map.put("format", format);
        return map;
    }

    private static Map<String, Object> formatted(String format) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "string");
        map.put("format", format);
        return map;
    }
}
