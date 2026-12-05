package io.jinit.validation;

/** Normalização consistente de todos os valores introduzidos pelo utilizador. */
public final class InputNormalizer {
    private InputNormalizer() {}

    /** Remove espaços à esquerda e à direita; nunca devolve null. */
    public static String normalize(String value) {
        return value == null ? "" : value.strip();
    }

    /** Devolve o valor normalizado ou o valor predefinido quando o primeiro está vazio. */
    public static String orDefault(String value, String fallback) {
        String normalized = normalize(value);
        return normalized.isEmpty() ? normalize(fallback) : normalized;
    }

    /** normalizado em minúsculas sem espaços, para comparação de opções internas. */
    public static String normalizeOption(String value) {
        return normalize(value).toLowerCase(java.util.Locale.ROOT);
    }
}
