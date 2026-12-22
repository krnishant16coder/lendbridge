package com.lendbridge.fundsdisbursed;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FundsDisbursedRepository extends JpaRepository<FundsDisbursed, Long>, JpaSpecificationExecutor<FundsDisbursed> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FundsDisbursed f where f.id = :id")
    Optional<FundsDisbursed> findByIdForUpdate(@Param("id") Long id);

    @Query("select f from FundsDisbursed f where f.recipientUserId = :recipientId and f.status in :statuses order by f.disbursementDate desc, f.id desc")
    List<FundsDisbursed> findByRecipientAndStatuses(@Param("recipientId") Long recipientId,
                                                    @Param("statuses") Collection<FundsDisbursedStatus> statuses);

    @Query("select f from FundsDisbursed f where f.status in :statuses order by f.disbursementDate desc, f.id desc")
    List<FundsDisbursed> findByStatuses(@Param("statuses") Collection<FundsDisbursedStatus> statuses);

    @Query("select coalesce(sum(f.amountDisbursed), 0) from FundsDisbursed f where f.status in :statuses")
    BigDecimal sumAmountByStatuses(@Param("statuses") Collection<FundsDisbursedStatus> statuses);

    @Query("select coalesce(sum(f.amountDisbursed), 0) from FundsDisbursed f where f.status in :statuses and f.disbursementDate between :from and :to")
    BigDecimal sumAmountByStatusesAndDateBetween(@Param("statuses") Collection<FundsDisbursedStatus> statuses,
                                                 @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(f.amountDisbursed), 0) from FundsDisbursed f where f.recipientUserId = :recipientId and f.status in :statuses")
    BigDecimal sumAmountByRecipientAndStatuses(@Param("recipientId") Long recipientId,
                                               @Param("statuses") Collection<FundsDisbursedStatus> statuses);

    long countByStatus(FundsDisbursedStatus status);
}
