package com.nitditto.repository;

import com.nitditto.model.SeatInstance;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeatInstanceRepository extends JpaRepository<SeatInstance, UUID> {

    List<SeatInstance> findByFlightInstanceCabinId(UUID flightInstanceCabinId);

    boolean existsByFlightInstanceCabinId(UUID flightInstanceCabinId);

    void deleteByFlightInstanceCabinId(UUID flightInstanceCabinId);

    // Khoá hàng (SELECT ... FOR UPDATE) để hai người giữ/đặt cùng một ghế phải xếp hàng, người đến sau thấy ghế đã bị giữ.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SeatInstance s where s.id in :ids order by s.id")
    List<SeatInstance> lockAllByIdIn(@Param("ids") Collection<UUID> ids);

    // Chỉ ghế còn trống: ghế đang giữ hoặc đã bán giữ nguyên giá khách đã thấy lúc đặt.
    @Modifying(clearAutomatically = true)
    @Query("""
            update SeatInstance si set si.premiumSuperCharge = :surcharge
             where si.seatId in :seatIds
               and si.isBooked = false
               and si.status = com.nitditto.enums.SeatAvailabilityStatus.AVAILABLE""")
    int updateSurchargeOfAvailable(@Param("seatIds") Collection<UUID> seatIds, @Param("surcharge") double surcharge);

    // Ghế đã bán hoặc đang giữ của sơ đồ: xoá Seat lúc đó làm vé/booking trỏ vào ghế không còn tồn tại.
    @Query("""
            select count(si) > 0 from SeatInstance si
             where si.seatId in (select s.id from Seat s where s.seatMapId = :seatMapId)
               and (si.isBooked = true
                    or si.status in (com.nitditto.enums.SeatAvailabilityStatus.BOOKED,
                                     com.nitditto.enums.SeatAvailabilityStatus.OCCUPIED)
                    or si.heldUntil > :now)""")
    boolean existsSoldOrHeldBySeatMapId(@Param("seatMapId") UUID seatMapId, @Param("now") Instant now);

    @Query("""
            select count(si) > 0 from SeatInstance si
             where si.seatId in (select s.id from Seat s where s.cabinClassId = :cabinClassId)
               and (si.isBooked = true
                    or si.status in (com.nitditto.enums.SeatAvailabilityStatus.BOOKED,
                                     com.nitditto.enums.SeatAvailabilityStatus.OCCUPIED)
                    or si.heldUntil > :now)""")
    boolean existsSoldOrHeldByCabinClassId(@Param("cabinClassId") UUID cabinClassId, @Param("now") Instant now);

    List<SeatInstance> findByFlightInstanceIdInAndHeldBy(Collection<UUID> flightInstanceIds, UUID heldBy);
}
