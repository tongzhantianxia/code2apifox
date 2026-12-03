package com.jerry.code2apifox.model;

import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiReferenceExpression;

import java.util.ArrayList;
import java.util.List;

/**
 * Annotation reading helpers that work on annotation names alone, which is what
 * makes user-defined annotations (via the mapping settings) usable.
 */
public final class AnnotationUtil {

    private AnnotationUtil() {
    }

    public static PsiAnnotation find(PsiModifierListOwner owner, String annotationName) {
        if (owner == null || annotationName == null || annotationName.isEmpty()) {
            return null;
        }
        for (PsiAnnotation annotation : owner.getAnnotations()) {
            String qn = annotation.getQualifiedName();
            if (qn != null && (qn.equals(annotationName) || qn.endsWith("." + annotationName))) {
                return annotation;
            }
            // Unresolved annotations (jar not indexed yet) only expose the short name
            // as written in the source, so match that too. Without this a freshly
            // opened project reports "没有扫描到任何接口".
            if (writtenNameMatches(annotation, annotationName)) {
                return annotation;
            }
        }
        return null;
    }

    public static boolean hasQualifiedAnnotation(PsiModifierListOwner owner, String qualifiedName) {
        if (owner == null || qualifiedName == null || qualifiedName.isEmpty()) {
            return false;
        }
        for (PsiAnnotation annotation : owner.getAnnotations()) {
            if (qualifiedName.equals(annotation.getQualifiedName())) {
                return true;
            }
            // The annotation class may live in an unindexed jar, in which case the
            // platform only knows the name as written in the source. Comparing that
            // keeps validation markers working in partially loaded projects.
            if (writtenNameMatches(annotation, qualifiedName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads annotations nested in a container, e.g. {@code @Parameters({@Parameter(...)})}
     * or {@code @ApiImplicitParams}. Swagger 2 documented parameters that way instead
     * of annotating each argument, so the container has to be unpacked.
     */
    public static List<PsiAnnotation> nested(PsiModifierListOwner owner,
                                             String containerName,
                                             String memberName) {
        List<PsiAnnotation> result = new ArrayList<>();
        PsiAnnotation container = find(owner, containerName);
        if (container == null) {
            return result;
        }
        PsiAnnotationMemberValue value = container.findDeclaredAttributeValue(memberName);
        if (value == null && !"value".equals(memberName)) {
            value = container.findDeclaredAttributeValue("value");
        }
        if (value instanceof PsiArrayInitializerMemberValue array) {
            for (PsiAnnotationMemberValue item : array.getInitializers()) {
                if (item instanceof PsiAnnotation annotation) {
                    result.add(annotation);
                }
            }
        } else if (value instanceof PsiAnnotation annotation) {
            result.add(annotation);
        }
        return result;
    }

    private static boolean writtenNameMatches(PsiAnnotation annotation, String qualifiedName) {
        PsiElement reference = annotation.getNameReferenceElement();
        String written = reference == null ? annotation.getText() : reference.getText();
        if (written == null) {
            return false;
        }
        written = written.trim();
        if (written.isEmpty() || written.indexOf(' ') >= 0 || written.indexOf('(') >= 0) {
            return false;
        }
        return written.equals(qualifiedName) || qualifiedName.endsWith("." + written)
                || written.endsWith("." + qualifiedName);
    }

    public static boolean hasAny(PsiModifierListOwner owner, List<String> annotationNames) {
        for (String name : annotationNames) {
            if (find(owner, name) != null) {
                return true;
            }
        }
        return false;
    }

    public static String stringValue(PsiModifierListOwner owner, String annotationName, String attribute) {
        PsiAnnotation annotation = find(owner, annotationName);
        return annotation == null ? null : stringValue(annotation, attribute);
    }

    public static String stringValue(PsiAnnotation annotation, String attribute) {
        PsiAnnotationMemberValue value = annotation.findAttributeValue(attribute);
        return asString(value);
    }

    /** Reads an attribute as a single string, falling back to the annotation's single value. */
    public static String singleValue(PsiAnnotation annotation) {
        if (annotation == null) {
            return null;
        }
        PsiAnnotationMemberValue value = annotation.findDeclaredAttributeValue("value");
        return asString(value);
    }

    public static List<String> stringValues(PsiAnnotation annotation, String attribute) {
        List<String> result = new ArrayList<>();
        if (annotation == null) {
            return result;
        }
        PsiAnnotationMemberValue value = annotation.findDeclaredAttributeValue(attribute);
        if (value == null) {
            return result;
        }
        collectStrings(value, result);
        return result;
    }

    public static List<String> stringValues(PsiModifierListOwner owner, String annotationName, String attribute) {
        return stringValues(find(owner, annotationName), attribute);
    }

    public static boolean booleanValue(PsiModifierListOwner owner, String annotationName, String attribute) {
        return booleanValue(find(owner, annotationName), attribute);
    }

    public static boolean booleanValue(PsiAnnotation annotation, String attribute) {
        if (annotation == null) {
            return false;
        }
        PsiAnnotationMemberValue value = annotation.findDeclaredAttributeValue(attribute);
        if (value instanceof PsiLiteralExpression literal) {
            Object v = literal.getValue();
            return Boolean.TRUE.equals(v);
        }
        return false;
    }

    private static void collectStrings(PsiAnnotationMemberValue value, List<String> out) {
        if (value instanceof PsiArrayInitializerMemberValue array) {
            for (PsiAnnotationMemberValue initializer : array.getInitializers()) {
                collectStrings(initializer, out);
            }
            return;
        }
        String s = asString(value);
        if (s != null && !s.isBlank()) {
            out.add(s);
        }
    }

    public static String asString(PsiAnnotationMemberValue value) {
        if (value == null) {
            return null;
        }
        if (value instanceof PsiLiteralExpression literal) {
            Object v = literal.getValue();
            return v instanceof String s ? s : null;
        }
        if (value instanceof PsiReferenceExpression reference) {
            // Constant reference: resolve to the constant's initializer if possible.
            PsiElement resolved = reference.resolve();
            if (resolved instanceof com.intellij.psi.PsiField field) {
                PsiAnnotationMemberValue initializer = null;
                for (PsiElement child : field.getChildren()) {
                    if (child instanceof com.intellij.psi.PsiLiteralExpression literal
                            && literal.getValue() instanceof String) {
                        initializer = literal;
                    }
                }
                if (initializer != null) {
                    return asString(initializer);
                }
            }
            return null;
        }
        return null;
    }
}
