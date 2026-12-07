package com.yu.repository;

import com.yu.model.FlightInstance;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface FlightInstanceRepository extends JpaRepository<FlightInstance, Long> {
    java.util.Optional<FlightInstance> findByIdAndAirlineId(Long id, Long airlineId);

    boolean existsByIdAndAirlineId(Long id, Long airlineId);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("""
        update FlightInstance f set f.fareUsd = :fare
        where f.id = :id and f.airlineId = :airlineId
        and (f.fareUsd = :expected or (f.fareUsd is null and :expected is null))
        """)
    int changeFare(@Param("id") Long id, @Param("airlineId") Long airlineId,
                   @Param("expected") java.math.BigDecimal expected, @Param("fare") java.math.BigDecimal fare);

    @Query("""
        select fi from FlightInstance fi where fi.originCode = :origin and fi.destinationCode = :destination
        and fi.departureDateTime >= :start and fi.departureDateTime < :end
        and fi.isActive = true and fi.status = com.yu.enums.FlightStatus.SCHEDULED
        order by fi.departureDateTime, fi.id
        """)
    Page<FlightInstance> search(@Param("origin") String origin, @Param("destination") String destination,
                                @Param("start") LocalDateTime start, @Param("end") LocalDateTime end, Pageable pageable);

    @Query("""
        select fi from FlightInstance fi
        where fi.airlineId = :airlineId
        and (:departureAirportId is null or fi.departureAirportId = :departureAirportId)
        and (:arrivalAirportId is null or fi.arrivalAirportId = :arrivalAirportId)
        and (:flightId is null or fi.flight.id = :flightId)
        and (:dayStart is null or fi.departureDateTime >= :dayStart)
        and (:dayEnd is null or fi.departureDateTime < :dayEnd)
        
""")
    Page<FlightInstance> findByAirlineId(@Param("airlineId") Long airlineId,
                                         @Param("departureAirportId") Long departureAirportId,
                                         @Param("arrivalAirportId") Long arrivalAirportId,
                                         @Param("flightId") Long flightId,
                                         @Param("dayStart")LocalDateTime dayStart,
                                         @Param("dayEnd")LocalDateTime dayEnd,
                                         Pageable pageable);



}
