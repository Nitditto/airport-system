package com.nitditto.repository;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, UUID>, JpaSpecificationExecutor<Booking> {

    interface CreatedStatus {
        Instant getCreatedAt();

        BookingStatus getBookingStatus();
    }

    interface StatusCount {
        BookingStatus getStatus();

        long getTotal();
    }

    interface AirlineStatus {
        UUID getId();

        UUID getAirlineId();

        BookingStatus getBookingStatus();
        UUID getPaymentBookingId();
        Double getTotalAmount();
    }

    List<CreatedStatus> findByCreatedAtGreaterThanEqual(Instant from);

    List<AirlineStatus> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    List<AirlineStatus> findByAirlineIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UUID airlineId, Instant from,
            Instant to);

    @Query("select b.bookingStatus as status, count(b) as total from Booking b group by b.bookingStatus")
    List<StatusCount> countGroupByStatus();

    Page<Booking> findByUserId(UUID userId, Pageable pageable);

    long countByFlightInstanceId(UUID flightInstanceId);

    boolean existsByBookingReference(String bookingReference);

    // Job quét hết hạn: chỉ lấy id, cũ nhất trước; từng booking được khoá và kiểm lại khi hết hạn.
    @Query("select b.id from Booking b where b.bookingStatus = :status and b.createdAt < :cutoff order by b.createdAt")
    List<UUID> findIdsByStatusCreatedBefore(@Param("status") BookingStatus status, @Param("cutoff") Instant cutoff,
            Pageable pageable);

    // Id các booking của một chuyến theo trạng thái (không phân trang: bị chặn bởi số ghế của chuyến).
    @Query("select b.id from Booking b where b.flightInstanceId = :flightInstanceId and b.bookingStatus in :statuses "
            + "order by b.createdAt")
    List<UUID> findIdsByFlightInstanceIdAndStatusIn(@Param("flightInstanceId") UUID flightInstanceId,
            @Param("statuses") Collection<BookingStatus> statuses);

    // Khoá hàng để hai luồng xác nhận (webhook từ payment-service và tự đối soát khi đọc danh sách) xếp hàng, không xác nhận hai lần.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") UUID id);

    Optional<Booking> findByBookingReference(String bookingReference);

    List<Booking> findByTripIdIn(Collection<UUID> tripIds);

    // Khoá mọi chặng theo cùng thứ tự id để hai luồng xác nhận/huỷ cùng hành trình không khoá chéo nhau.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.tripId = :tripId order by b.id")
    List<Booking> findByTripIdForUpdate(@Param("tripId") UUID tripId);
}
