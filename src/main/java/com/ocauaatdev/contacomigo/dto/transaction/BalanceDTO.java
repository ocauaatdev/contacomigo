package com.ocauaatdev.contacomigo.dto.transaction;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BalanceDTO(BigDecimal balance) {

    public record PeriodBalanceDTO(
            BigDecimal totalIncome,
            BigDecimal totalExpense,
            BigDecimal balance,
            LocalDate startDate,
            LocalDate endDate
    ) {}

}


