package com.jerry.code2apifox.model;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaDocumentedElement;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.javadoc.PsiDocToken;

import java.util.ArrayList;
import java.util.List;

/**
 * Extracts readable text from javadoc comments.
 */
public final class DocUtil {

    private DocUtil() {
    }

    /** Raw javadoc description text of a class, method, field or parameter. */
    public static String docOf(PsiElement element) {
        if (!(element instanceof PsiJavaDocumentedElement documented)) {
            return null;
        }
        PsiDocComment comment = documented.getDocComment();
        if (comment == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (PsiElement child : comment.getDescriptionElements()) {
            if (child instanceof PsiDocToken) {
                sb.append(child.getText());
            }
        }
        String text = sb.toString().trim();
        return text.isEmpty() ? null : text;
    }

    public static String classDoc(PsiElement owner) {
        return docOf(owner);
    }

    public static String fieldDoc(PsiElement owner) {
        return docOf(owner);
    }

    /** First meaningful line, suitable for a one-line API summary. */
    public static String firstSentence(String text) {
        if (text == null) {
            return null;
        }
        for (String line : text.replace('\r', '\n').split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("@")) {
                continue;
            }
            return trimmed;
        }
        return null;
    }

    /** All non-tag description lines. */
    public static List<String> descriptionLines(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String line : text.replace('\r', '\n').split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("@") || trimmed.startsWith("*")) {
                continue;
            }
            result.add(trimmed);
        }
        return result;
    }
}
