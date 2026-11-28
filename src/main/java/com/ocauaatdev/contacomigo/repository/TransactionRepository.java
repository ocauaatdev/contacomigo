package com.ocauaatdev.contacomigo.repository;

import com.ocauaatdev.contacomigo.entity.Transaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    @Query("""
    SELECT COALESCE(SUM(
        CASE WHEN t.type = com.ocauaatdev.contacomigo.entity.TypeTransaction.INCOME
             THEN t.amount ELSE -t.amount END
    ), 0)
    FROM Transaction t
    WHERE t.user.id = :userId
    """)
    BigDecimal getTotalBalance(@Param("userId") UUID userId);

    @Query("""
    SELECT COALESCE(SUM(CASE WHEN t.type = com.ocauaatdev.contacomigo.entity.TypeTransaction.INCOME
                             THEN t.amount ELSE 0 END), 0),
           COALESCE(SUM(CASE WHEN t.type = com.ocauaatdev.contacomigo.entity.TypeTransaction.EXPENSE
                             THEN t.amount ELSE 0 END), 0)
    FROM Transaction t
    WHERE t.user.id = :userId
      AND t.transactionDate BETWEEN :start AND :end
    """)
    List<Object[]> getPeriodTotals(UUID userId, LocalDate start, LocalDate end);
}
