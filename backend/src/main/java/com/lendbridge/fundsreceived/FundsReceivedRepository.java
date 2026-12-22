package com.lendbridge.fundsreceived;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FundsReceivedRepository extends JpaRepository<FundsReceived, Long>, JpaSpecificationExecutor<FundsReceived> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FundsReceived f where f.id = :id")
    Optional<FundsReceived> findByIdForUpdate(@Param("id") Long id);

    @Query("select f from FundsReceived f where f.providerUserId = :providerId and f.status in :statuses order by f.dateReceived desc, f.id desc")
    List<FundsReceived> findByProviderAndStatuses(@Param("providerId") Long providerId,
                                                  @Param("statuses") Collection<FundsReceivedStatus> statuses);

    @Query("select f from FundsReceived f where f.status in :statuses order by f.dateReceived desc, f.id desc")
    List<FundsReceived> findByStatuses(@Param("statuses") Collection<FundsReceivedStatus> statuses);

    @Query("select coalesce(sum(f.amountProvided), 0) from FundsReceived f where f.status in :statuses")
    BigDecimal sumAmountByStatuses(@Param("statuses") Collection<FundsReceivedStatus> statuses);

    @Query("select coalesce(sum(f.amountProvided), 0) from FundsReceived f where f.status in :statuses and f.dateReceived between :from and :to")
    BigDecimal sumAmountByStatusesAndDateBetween(@Param("statuses") Collection<FundsReceivedStatus> statuses,
                                                 @Param("from") java.time.LocalDate from, @Param("to") java.time.LocalDate to);

    @Query("select coalesce(sum(f.amountProvided), 0) from FundsReceived f where f.providerUserId = :providerId and f.status in :statuses")
    BigDecimal sumAmountByProviderAndStatuses(@Param("providerId") Long providerId,
                                              @Param("statuses") Collection<FundsReceivedStatus> statuses);

    long countByStatus(FundsReceivedStatus status);
}
