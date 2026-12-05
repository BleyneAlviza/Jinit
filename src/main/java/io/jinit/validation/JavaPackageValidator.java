package io.jinit.validation;

import javax.lang.model.SourceVersion;

/** Valida packages Java segundo as regras de identificadores da linguagem. */
public final class JavaPackageValidator {
    public enum Issue {
        EMPTY,
        EMPTY_SEGMENT,
        INVALID_IDENTIFIER,
        RESERVED_KEYWORD,
        SINGLE_SEGMENT_STYLE
    }

    public record Result(boolean valid, Issue issue, String detail, boolean styleWarning) {
        static Result ok(boolean styleWarning, String detail) { return new Result(true, null, detail, styleWarning); }
        static Result error(Issue issue, String detail) { return new Result(false, issue, detail, false); }
    }

    private JavaPackageValidator() {}

    /** Valida o valor já normalizado. Um package de segmento único é válido, mas recebe aviso de estilo. */
    public static Result validate(String rawPackage) {
        String value = InputNormalizer.normalize(rawPackage);
        if (value.isEmpty()) return Result.error(Issue.EMPTY, "");

        String[] segments = value.split("\\.", -1);
        for (String segment : segments) {
            if (segment.isEmpty()) return Result.error(Issue.EMPTY_SEGMENT, value);
            if (SourceVersion.isKeyword(segment)) return Result.error(Issue.RESERVED_KEYWORD, segment);
            if (!SourceVersion.isIdentifier(segment)) return Result.error(Issue.INVALID_IDENTIFIER, segment);
        }
        boolean single = segments.length == 1;
        return Result.ok(single, value);
    }

    /** Mensagem legível em português. A camada i18n poderá substituí-la sem alterar a regra. */
    public static String describe(Result result) {
        if (result.valid()) {
            return result.styleWarning()
                    ? "Package válido, mas de segmento único. Recomenda-se nomenclatura inversa (ex.: " + suggestion(result.detail()) + ")."
                    : "Package válido.";
        }
        return switch (result.issue()) {
            case EMPTY -> "O package não pode estar vazio.";
            case EMPTY_SEGMENT -> "O package contém um segmento vazio (Pontos consecutivos ou no início/fim). Exemplo: ao.empresa.api";
            case RESERVED_KEYWORD -> "O segmento '" + result.detail() + "' é uma palavra reservada de Java.";
            case INVALID_IDENTIFIER -> "O segmento '" + result.detail() + "' não é um identificador Java válido.";
            case SINGLE_SEGMENT_STYLE -> "Recomenda-se nomenclatura inversa.";
        };
    }

    /** Sugestão de nomenclatura inversa para avisos de estilo. */
    public static String suggestion(String simpleName) {
        String base = InputNormalizer.normalize(simpleName);
        if (base.isEmpty()) return "ao.empresa.api";
        return "ao.empresa." + base.replaceAll("[^A-Za-z0-9_]", "_");
    }
}
