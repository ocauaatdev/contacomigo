package com.ocauaatdev.contacomigo.util;

import com.ocauaatdev.contacomigo.entity.Category;
import com.ocauaatdev.contacomigo.entity.PaymentMethod;
import com.ocauaatdev.contacomigo.entity.TypeTransaction;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TransactionParser {

    private static final Pattern BASE_PATTERN = Pattern.compile(
            "^(gastei|ganhei)\\s+(\\d+(?:[.,]\\d+)*)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    // Data exata: "16/10", "16/10/2026", "dia 16/10/2026", "no dia 16/10"
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "\\b(?:(?:no\\s+)?dia\\s+)?(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE
    );

    // "ultimos 7 dias" (o texto já chega sem acento)
    private static final Pattern LAST_DAYS_PATTERN = Pattern.compile("\\bultimos\\s+(\\d{1,3})\\s+dias\\b");

    private static final Pattern EXPENSE_WORDS = Pattern.compile("\\b(gastos?|gastei|despesas?|saidas?)\\b");
    private static final Pattern INCOME_WORDS = Pattern.compile("\\b(ganhos?|ganhei|receitas?|entradas?|recebi)\\b");

    // Palavras-chave por categoria (sem acento). A primeira categoria que casar vence.
    private static final Map<Category, Pattern> CATEGORY_KEYWORDS = new LinkedHashMap<>();
    static {
        addCategory(Category.FOOD, "alimentacao", "mercado", "supermercado", "restaurante", "ifood", "lanche", "padaria",
                "feira", "pizza", "almoco", "jantar", "cafe", "comida");
        addCategory(Category.TRANSPORT, "transporte", "uber", "99", "gasolina", "combustivel", "onibus", "metro",
                "estacionamento", "passagem", "pedagio", "taxi");
        addCategory(Category.ENTERTAINMENT, "lazer", "entretenimento", "cinema", "netflix", "spotify", "streaming",
                "jogo", "bar", "festa", "show", "ingresso");
        addCategory(Category.HEALTH, "saude", "farmacia", "remedio", "medico", "consulta", "academia", "dentista", "exame");
        addCategory(Category.EDUCATION, "educacao", "curso", "livro", "faculdade", "mensalidade", "escola");
        addCategory(Category.UTILITIES, "contas", "luz", "agua", "internet", "aluguel", "telefone", "condominio", "energia");
    }

    private static void addCategory(Category category, String... words) {
        CATEGORY_KEYWORDS.put(category, Pattern.compile("\\b(?:" + String.join("|", words) + ")s?\\b"));
    }

    // Dados extraídos da mensagem, caso a intenção seja REGISTER_TRANSACTION
    public record ParsedData(
            BigDecimal amount,
            String description,
            TypeTransaction type,
            Category category,
            PaymentMethod paymentMethod,
            LocalDate transactionDate
    ) {}

    //Filtros para extrato, caso a intenção seja QUERY_EXTRACT
    public record ExtractFilters(
            LocalDate startDate,
            LocalDate endDate,
            Category category,
            TypeTransaction type,
            PaymentMethod paymentMethod
    ) {}

    public static ParsedData parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }

        Matcher matcher = BASE_PATTERN.matcher(text.trim());

        if (matcher.matches()) {
            String command = matcher.group(1).toLowerCase();
            BigDecimal amount = normalizeAmount(matcher.group(2));
            String remainderText = matcher.group(3).trim();

            TypeTransaction type = command.equals("gastei") ? TypeTransaction.EXPENSE : TypeTransaction.INCOME;

            // 1. LIMPEZA DE MOEDA: Remove "reais", "real", "R$" logo de cara
            remainderText = remainderText.replaceAll("(?i)\\b(reais|real|r\\$)\\b", "").trim();

            // 2. EXTRAIR FORMA DE PAGAMENTO
            PaymentMethod paymentMethod = extractPaymentMethod(remainderText);
            if (paymentMethod != null) {
                remainderText = remainderText.replaceAll("(?i)\\b(no |na |em |com |via |pelo |pela )?(credito|crédito|debito|débito|pix|dinheiro)\\b",
                        "").trim();
            }

            // 3. EXTRAIR DATA
            LocalDate transactionDate = extractDate(remainderText);
            remainderText = DATE_PATTERN.matcher(remainderText).replaceAll("");   // <- nova linha
            remainderText = remainderText.replaceAll("(?i)\\b(ontem|hoje|semana passada|mes passado|mês passado)\\b", "").trim();

            // 4. LIMPAR DESCRIÇÃO FINAL
            String description = cleanDescription(remainderText);

            Category category = detectCategory(description);
            if (category == null) category = Category.OTHER;

            return new ParsedData(amount, description, type, category, paymentMethod, transactionDate);
        }

        return null;
    }

    /**
     * Converte um valor monetário em formato pt-BR (ou simplificado) para BigDecimal.
     * Exemplos suportados:
     *  "1500"         -> 1500.00
     *  "35,90"        -> 35.90
     *  "35.90"        -> 35.90   (1-2 dígitos após o ponto = decimal)
     *  "1.500"        -> 1500.00 (3 dígitos após o ponto = milhar)
     *  "1.500,00"     -> 1500.00
     *  "1.000.000,00" -> 1000000.00
     */
    private static BigDecimal normalizeAmount(String raw) {
        boolean hasComma = raw.contains(",");
        boolean hasDot = raw.contains(".");

        String normalized;

        if (hasComma && hasDot) {
            // "." = milhar, "," = decimal
            normalized = raw.replace(".", "").replace(",", ".");
        } else if (hasComma) {
            // "," é o decimal
            normalized = raw.replace(",", ".");
        } else if (hasDot) {
            int lastDot = raw.lastIndexOf('.');
            String afterDot = raw.substring(lastDot + 1);
            // 3 dígitos após o último ponto -> separador de milhar
            normalized = (afterDot.length() == 3)
                    ? raw.replace(".", "")
                    : raw;
        } else {
            normalized = raw;
        }

        return new BigDecimal(normalized).setScale(2, RoundingMode.HALF_UP);
    }

    // Metodo para extrair a forma de pagamento da mensagem do usuário, considerando palavras-chave como "credito", "debito", "pix" e "dinheiro".
    private static PaymentMethod extractPaymentMethod(String text) {
        String lower = text.toLowerCase();
        if (lower.contains("debito") || lower.contains("débito")) return PaymentMethod.DEBIT;
        if (lower.contains("credito") || lower.contains("crédito")) return PaymentMethod.CREDIT;
        if (lower.contains("pix")) return PaymentMethod.PIX;
        if (lower.contains("dinheiro")) return PaymentMethod.CASH;
        return null;
    }

    // Metodo para extrair a data da transação da mensagem do usuário, considerando datas exatas (ex: "16/10/2026") e palavras-chave relativas (ex: "ontem", "semana passada").
    private static LocalDate extractDate(String text) {
        // 1. Data exata (16/10/2026) tem prioridade sobre as palavras-chave
        List<LocalDate> exactDates = findExactDates(text);
        if (!exactDates.isEmpty()) {
            return exactDates.get(0);
        }

        // 2. Palavras-chave (igual ao que você já tinha)
        String lower = text.toLowerCase();
        if (lower.contains("ontem")) {
            return LocalDate.now().minusDays(1);
        }
        if (lower.contains("semana passada")) {
            return LocalDate.now().minusWeeks(1);
        }
        if (lower.contains("mes passado") || lower.contains("mês passado")) {
            return LocalDate.now().minusMonths(1);
        }
        return LocalDate.now();
    }

    // Acha todas as datas dd/MM ou dd/MM/yyyy (ignora as impossíveis, como 31/02)
    private static List<LocalDate> findExactDates(String text) {
        List<LocalDate> dates = new ArrayList<>();
        Matcher m = DATE_PATTERN.matcher(text);
        while (m.find()) {
            try {
                int day = Integer.parseInt(m.group(1));
                int month = Integer.parseInt(m.group(2));
                int year = (m.group(3) != null) ? Integer.parseInt(m.group(3)) : LocalDate.now().getYear();
                dates.add(LocalDate.of(year, month, day));
            } catch (DateTimeException e) {
                // data inválida: ignora
            }
        }
        return dates;
    }

    // Metodo para limpar a descrição da transação, removendo palavras desnecessárias e capitalizando a primeira letra.
    private static String cleanDescription(String text) {
        text = text.replaceAll("\\s+", " ").trim();
        String cleaned = text.replaceAll("(?i)^\\b(no|na|com|em|de)\\b\\s*", "").trim();

        if (cleaned.isBlank()) {
            return "Outros";
        }
        return cleaned.substring(0, 1).toUpperCase() + cleaned.substring(1);
    }

    // Retorna a categoria citada por palavra-chave, ou null se nenhuma
    private static Category detectCategory(String text) {
        String normalized = normalize(text);
        for (Map.Entry<Category, Pattern> entry : CATEGORY_KEYWORDS.entrySet()) {
            if (entry.getValue().matcher(normalized).find()) {
                return entry.getKey();
            }
        }
        return null;
    }

    // minúsculo e sem acento: "Saúde" -> "saude"
    public static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase();
    }

    // Metodo para analisar filtros de extrato a partir da mensagem do usuário, considerando datas
    // relativas (ex: "últimos 30 dias") e palavras-chave de categoria e tipo de transação.
    public static ExtractFilters parseExtractFilters(String text) {
        String lower = normalize(text);
        LocalDate today = LocalDate.now();

        LocalDate start = null;
        LocalDate end = null;

        List<LocalDate> exactDates = findExactDates(text);
        Matcher lastDays = LAST_DAYS_PATTERN.matcher(lower);

        if (!exactDates.isEmpty()) {
            // 1 data = aquele dia; 2 datas = intervalo ("de 01/10 a 15/10")
            start = Collections.min(exactDates);
            end = Collections.max(exactDates);
        } else if (lower.contains("semana passada")) {
            start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
            end = start.plusDays(6);
        } else if (lower.contains("mes passado")) {
            start = today.minusMonths(1).withDayOfMonth(1);
            end = start.with(TemporalAdjusters.lastDayOfMonth());
        } else if (lower.contains("esta semana") || lower.contains("essa semana")) {
            start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            end = today;
        } else if (lower.contains("este mes") || lower.contains("esse mes")) {
            start = today.withDayOfMonth(1);
            end = today;
        } else if (lastDays.find()) {
            start = today.minusDays(Long.parseLong(lastDays.group(1)));
            end = today;
        } else if (lower.contains("ontem")) {
            start = today.minusDays(1);
            end = start;
        } else if (lower.contains("hoje")) {
            start = today;
            end = today;
        }

        // Tipo: só filtra se falou de um lado (gastos OU ganhos)
        boolean mentionsExpense = EXPENSE_WORDS.matcher(lower).find();
        boolean mentionsIncome = INCOME_WORDS.matcher(lower).find();
        TypeTransaction type = null;
        if (mentionsExpense && !mentionsIncome) type = TypeTransaction.EXPENSE;
        if (mentionsIncome && !mentionsExpense) type = TypeTransaction.INCOME;

        // Forma de pagamento: reaproveita o extractPaymentMethod que você já tem
        return new ExtractFilters(start, end, detectCategory(lower), type, extractPaymentMethod(text));
    }
}