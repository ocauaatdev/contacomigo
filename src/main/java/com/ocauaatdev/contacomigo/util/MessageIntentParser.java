package com.ocauaatdev.contacomigo.util;

import com.ocauaatdev.contacomigo.entity.MessageIntent;

import java.util.List;
import java.util.regex.Pattern;

public class MessageIntentParser {

    // Padrão já existente no TransactionParser
    private static final Pattern REGISTER_PATTERN = Pattern.compile(
            "^(gastei|ganhei)\\s+.+",
            Pattern.CASE_INSENSITIVE
    );

    // Palavras que indicam que o usuário quer ver informações
    private static final List<String> EXTRACT_KEYWORDS = List.of(
            "extrato", "gastos", "ganhos", "lancamentos", "transacoes",
            "historico", "ver meus", "mostrar", "quero ver", "me mostre",
            "quanto gastei", "quanto ganhei"
    );


    // Detecta a intenção da mensagem com base em padrões simples
    public static boolean isExtractRequest(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }

        String normalized = TransactionParser.normalize(text);
        for (String keyword : EXTRACT_KEYWORDS) {
            if (normalized.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
