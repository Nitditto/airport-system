package com.nitditto.service.impl;

import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.SeatType;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.SeatMapper;
import com.nitditto.model.CabinClass;
import com.nitditto.model.Seat;
import com.nitditto.model.SeatMap;
import com.nitditto.payload.request.SeatRequest;
import com.nitditto.payload.response.SeatResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.SeatLayout;
import com.nitditto.service.SeatService;
import com.nitditto.service.SeatSurchargeRule;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SeatServiceImpl implements SeatService {

    private final SeatRepository seatRepository;
    private final SeatMapRepository seatMapRepository;
    private final CabinClassRepository cabinClassRepository;
    private final AirlineOwnershipGuard ownershipGuard;
    private final SeatPricingProperties pricingProperties;

    @Override
    @Transactional
    public void generateSeatsForOwner(final UUID userId, final UUID seatMapId) {
        final SeatMap seatMap = this.seatMapRepository.findById(seatMapId).orElseThrow(
                () -> new ResourceNotFoundException("SeatMap", "id", seatMapId));
        this.ownershipGuard.requireSameAirline(this.ownershipGuard.writableAirlineIdOf(userId), seatMap.getAirlineId(),
                "SeatMap", seatMapId);
        this.generateSeats(seatMapId);
    }

    @Override
    @Transactional
    public void generateSeats(final UUID seatMapId) {
        if (this.seatRepository.existsBySeatMapId(seatMapId)) {
            throw new BusinessException("Seats already generated for this seat map");
        }
        final SeatMap seatMap = this.seatMapRepository.findById(seatMapId).orElseThrow(
                () -> new ResourceNotFoundException("SeatMap", "id", seatMapId));

        final SeatLayout layout = SeatLayout.of(seatMap);
        final int startRow = seatMap.getStartRow() != null ? seatMap.getStartRow() : 1;

        final List<Seat> seats = new ArrayList<>();
        for (int i = 0; i < seatMap.getTotalRows(); i++) {
            final int row = startRow + i;
            for (final char letter : layout.letters().toCharArray()) {
                final SeatType type = layout.typeOf(letter);
                final Seat seat = Seat.builder()
                        .seatNumber(row + String.valueOf(letter))
                        .seatRow(row)
                        .columnLetter(letter)
                        .seatType(type)
                        .seatMapId(seatMapId)
                        .cabinClassId(seatMap.getCabinClassId())
                        .premiumSuperCharge(SeatSurchargeRule.forNewSeat(seatMap, type, row, this.pricingProperties))
                        .build();

                seats.add(seat);
            }
        }
        seatMap.setTotalSeats(seats.size());
        this.seatRepository.saveAll(seats);
    }

    @Override
    public Page<SeatResponse> getSeatsBySeatMapId(final UUID seatMapId, final Pageable pageable) {
        final SeatMap seatMap = this.seatMapRepository.findById(seatMapId).orElseThrow(
                () -> new ResourceNotFoundException("SeatMap", "id", seatMapId));
        final CabinClass cabinClass = this.cabinClassRepository.findById(seatMap.getCabinClassId()).orElseThrow(
                () -> new ResourceNotFoundException("CabinClass", "id", seatMap.getCabinClassId()));

        // Toàn bộ trang seats đều thuộc đúng 1 seatMapId -> chỉ cần 1 SeatMap + 1 CabinClass
        // load sẵn ở trên, KHÔNG query lại trong loop. Tổng cộng luôn là 3 query, không phụ
        // thuộc page size (không cần Map<UUID,...> batch vì không có nhiều "cha" khác nhau).
        final Page<Seat> page = this.seatRepository.findBySeatMapId(seatMapId, pageable);
        return page.map(seat -> SeatMapper.toResponse(seat, seatMap, cabinClass));
    }

    @Override
    public SeatResponse getSeatById(final UUID seatId) {
        final Seat seat = this.seatRepository.findById(seatId).orElseThrow(
                () -> new ResourceNotFoundException("Seat", "id", seatId));
        final SeatMap seatMap = this.seatMapRepository.findById(seat.getSeatMapId()).orElseThrow(
                () -> new ResourceNotFoundException("SeatMap", "id", seat.getSeatMapId()));
        final CabinClass cabinClass = this.cabinClassRepository.findById(seat.getCabinClassId()).orElseThrow(
                () -> new ResourceNotFoundException("CabinClass", "id", seat.getCabinClassId()));
        return SeatMapper.toResponse(seat, seatMap, cabinClass);
    }

    @Override
    @Transactional
    public SeatResponse updateSeat(final UUID userId, final UUID seatId, final SeatRequest seatRequest) {
        final Seat seat = this.seatRepository.findById(seatId).orElseThrow(
                () -> new ResourceNotFoundException("Seat", "id", seatId));
        final SeatMap seatMap = this.seatMapRepository.findById(seat.getSeatMapId()).orElseThrow(
                () -> new ResourceNotFoundException("SeatMap", "id", seat.getSeatMapId()));
        this.ownershipGuard.requireSameAirline(this.ownershipGuard.writableAirlineIdOf(userId), seatMap.getAirlineId(),
                "Seat", seatId);
        SeatMapper.updateEntity(seatRequest, seat);
        final Seat updatedSeat = this.seatRepository.save(seat);

        final CabinClass cabinClass = this.cabinClassRepository.findById(updatedSeat.getCabinClassId()).orElseThrow(
                () -> new ResourceNotFoundException("CabinClass", "id", updatedSeat.getCabinClassId()));
        return SeatMapper.toResponse(updatedSeat, seatMap, cabinClass);
    }
}
