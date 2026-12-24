package com.nitditto.repository;

import com.nitditto.model.Airport;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AirportRepository extends JpaRepository<Airport, UUID> {

  Optional<Airport> findByIataCode(String iataCode);

  List<Airport> findByCityId(UUID cityId);

  List<Airport> findByIataCodeIn(Collection<String> iataCodes);

  List<Airport> findByActiveTrue();

  List<Airport> findByCityIdAndActiveTrue(UUID cityId);

  // shortcut: LIKE '%q%' không dùng được index; bảng sân bay chỉ vài nghìn dòng. Lớn hơn thì thêm full-text.
  @Query("""
      select a from Airport a
      where (:q is null or lower(a.iataCode) like lower(concat('%', :q, '%'))
             or lower(a.name) like lower(concat('%', :q, '%')))
        and (:active is null or a.active = :active)
      """)
  Page<Airport> searchForAdmin(@Param("q") String q, @Param("active") Boolean active, Pageable pageable);

  @Modifying
  @Query("update Airport a set a.active = false where a.id = :id")
  int deactivate(@Param("id") UUID id);
}
