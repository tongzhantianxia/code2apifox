package com.jerry.code2apifox.settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Declarative description of one annotation the extractor should understand.
 *
 * <p>Everything the scanner knows about annotations is expressed with these rules,
 * which is what lets users teach the plugin about their own annotations without
 * writing code.</p>
 */
public class AnnotationRule {

    /** Annotation simple or fully qualified name, e.g. {@code GetMapping} or {@code my.company.Get}. */
    public String annotation = "";

    /** Attribute holding the path (default {@code value}). */
    public String pathAttribute = "value";

    /** For method rules: fixed HTTP verb. Empty means "read it from {@link #httpMethodAttribute}". */
    public String httpMethod = "";

    /** For method rules: attribute containing the verb, e.g. {@code method} on {@code @RequestMapping}. */
    public String httpMethodAttribute = "";

    /**
     * For method rules whose verb comes from an enum attribute, the mapping of
     * constant names to verbs, e.g. {@code RequestMethod.GET=GET}.
     */
    public String httpMethodEnumPrefix = "";

    /** Applies to class level instead of method level. */
    public boolean classLevel;

    /** Where the value belongs for parameter rules: query, path, header, cookie, form, body. */
    public String paramIn = "";

    /** Parameter rules: attribute holding the parameter name. */
    public String nameAttribute = "";

    /** Parameter rules: attribute that marks the parameter required. */
    public String requiredAttribute = "";

    /** Attribute holding a human readable description/summary. */
    public String descriptionAttribute = "";

    /** Pseudo rule targets. */
    public String target = "route"; // route | param | body | ignore | description | controller | required | tag

    public AnnotationRule() {
    }

    public AnnotationRule(String target, String annotation) {
        this.target = target;
        this.annotation = annotation;
    }

    public AnnotationRule copy() {
        AnnotationRule c = new AnnotationRule();
        c.annotation = annotation;
        c.pathAttribute = pathAttribute;
        c.httpMethod = httpMethod;
        c.httpMethodAttribute = httpMethodAttribute;
        c.httpMethodEnumPrefix = httpMethodEnumPrefix;
        c.classLevel = classLevel;
        c.paramIn = paramIn;
        c.nameAttribute = nameAttribute;
        c.requiredAttribute = requiredAttribute;
        c.descriptionAttribute = descriptionAttribute;
        c.target = target;
        return c;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder(annotation == null ? "" : annotation);
        List<String> bits = new ArrayList<>();
        if (classLevel) {
            bits.add("类级");
        }
        if (httpMethod != null && !httpMethod.isEmpty()) {
            bits.add(httpMethod);
        }
        if (paramIn != null && !paramIn.isEmpty()) {
            bits.add(paramIn);
        }
        if (!bits.isEmpty()) {
            sb.append(" (").append(String.join(", ", bits)).append(')');
        }
        return sb.toString();
    }
}
