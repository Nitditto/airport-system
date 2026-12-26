package com.nitditto.repository;

import com.nitditto.model.BookingLookupToken;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingLookupTokenRepository extends JpaRepository<BookingLookupToken, UUID> {

  long countByBookingIdAndCreatedAtAfter(UUID bookingId, Instant since);

  // Khoá hàng: hai lần mở cùng link cùng lúc thì lần sau thấy link đã dùng.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from BookingLookupToken t where t.tokenHash = :tokenHash")
  Optional<BookingLookupToken> lockByTokenHash(@Param("tokenHash") String tokenHash);
}
