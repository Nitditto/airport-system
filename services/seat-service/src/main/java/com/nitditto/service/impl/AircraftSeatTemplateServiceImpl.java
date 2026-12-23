package com.nitditto.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.CabinClassType;
import com.nitditto.enums.SeatType;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.CabinClassMapper;
import com.nitditto.model.CabinClass;
import com.nitditto.model.Seat;
import com.nitditto.model.SeatMap;
import com.nitditto.payload.request.ApplySeatTemplateRequest;
import com.nitditto.payload.response.AircraftSeatTemplateResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AircraftSeatTemplateService;
import com.nitditto.service.AircraftSeatTemplates;
import com.nitditto.service.AircraftSeatTemplates.AircraftSeatTemplate;
import com.nitditto.service.AircraftSeatTemplates.CabinSpec;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.SeatLayout;
import com.nitditto.service.SeatSurchargeRule;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AircraftSeatTemplateServiceImpl implements AircraftSeatTemplateService {

    private final CabinClassRepository cabinClassRepository;
    private final SeatMapRepository seatMapRepository;
    private final SeatRepository seatRepository;
    private final AirlineOwnershipGuard ownershipGuard;
    private final SeatPricingProperties pricingProperties;

    @Override
    public List<AircraftSeatTemplateResponse> getTemplates() {
        final List<AircraftSeatTemplateResponse> responses = new ArrayList<>();
        for (final AircraftSeatTemplate template : AircraftSeatTemplates.ALL) {
            final List<AircraftSeatTemplateResponse.Cabin> cabins = new ArrayList<>();
            for (final CabinSpec spec : template.cabins()) {
                cabins.add(new AircraftSeatTemplateResponse.Cabin(spec.type().name(), spec.layout(),
                        spec.rows().size(), spec.seats()));
            }
            responses.add(new AircraftSeatTemplateResponse(template.code(), template.name(), template.totalSeats(),
                    cabins));
        }
        return responses;
    }

    @Override
    @Transactional
    public List<CabinClassResponse> applyTemplate(final UUID userId, final ApplySeatTemplateRequest request) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        this.ownershipGuard.requireAircraftOwned(airlineId, request.aircraftId());
        final AircraftSeatTemplate template = AircraftSeatTemplates.find(request.templateCode()).orElseThrow(
                () -> new ResourceNotFoundException("AircraftSeatTemplate", "code", request.templateCode()));
        // Mẫu dựng cả máy bay một lần; máy bay đã có hạng ghế thì không ghi đè (xoá hạng cũ trước nếu muốn đổi).
        if (this.cabinClassRepository.existsByAircraftId(request.aircraftId())) {
            throw new BusinessException("Aircraft already has cabin classes; remove them before applying a template");
        }

        final List<CabinSpec> specs = template.cabins();
        final List<CabinClass> cabins = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            cabins.add(this.buildCabin(request.aircraftId(), specs.get(i), i + 1));
        }
        this.cabinClassRepository.saveAll(cabins);

        final List<SeatMap> seatMaps = new ArrayList<>();
        final List<Map<Integer, String>> rowsBySpec = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            final Map<Integer, String> rows = specs.get(i).rows();
            rowsBySpec.add(rows);
            seatMaps.add(this.buildSeatMap(template, specs.get(i), cabins.get(i), airlineId, rows));
        }
        this.seatMapRepository.saveAll(seatMaps);

        final List<Seat> seats = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            seats.addAll(this.buildSeats(specs.get(i), seatMaps.get(i), cabins.get(i), rowsBySpec.get(i)));
        }
        this.seatRepository.saveAll(seats);

        log.info("Applied seat template templateCode={} aircraftId={} airlineId={} seats={}", template.code(),
                request.aircraftId(), airlineId, seats.size());
        final List<CabinClassResponse> responses = new ArrayList<>();
        for (int i = 0; i < cabins.size(); i++) {
            responses.add(CabinClassMapper.toResponse(cabins.get(i), seatMaps.get(i)));
        }
        return responses;
    }

    private CabinClass buildCabin(final UUID aircraftId, final CabinSpec spec, final int displayOrder) {
        return CabinClass.builder()
                .name(spec.type())
                .code(codeOf(spec.type()))
                .description(labelOf(spec.type()))
                .aircraftId(aircraftId)
                .displayOrder(displayOrder)
                .typicalSeatPitch(spec.pitchInches())
                .typicalSeatWidth(spec.widthInches())
                .build();
    }

    private SeatMap buildSeatMap(final AircraftSeatTemplate template, final CabinSpec spec, final CabinClass cabin,
            final UUID airlineId, final Map<Integer, String> rows) {
        final SeatLayout layout = SeatLayout.parse(spec.layout());
        return SeatMap.builder()
                .name(template.name() + " - " + labelOf(spec.type()))
                .totalRows(rows.size())
                .leftSeatsPerRow(layout.firstGroupSize())
                .rightSeatsPerRow(layout.perRow() - layout.firstGroupSize())
                .layout(layout.asText())
                .startRow(spec.startRow())
                .totalSeats(spec.seats())
                .airlineId(airlineId)
                .cabinClassId(cabin.getId())
                .build();
    }

    private List<Seat> buildSeats(final CabinSpec spec, final SeatMap seatMap, final CabinClass cabin,
            final Map<Integer, String> rows) {
        final SeatLayout layout = SeatLayout.parse(spec.layout());
        final List<Seat> seats = new ArrayList<>();
        for (final Map.Entry<Integer, String> entry : rows.entrySet()) {
            final int row = entry.getKey();
            for (final char letter : entry.getValue().toCharArray()) {
                final SeatType type = layout.typeOf(letter);
                seats.add(Seat.builder()
                        .seatNumber(row + String.valueOf(letter))
                        .seatRow(row)
                        .columnLetter(letter)
                        .seatType(type)
                        .seatMapId(seatMap.getId())
                        .cabinClassId(cabin.getId())
                        .premiumSuperCharge(SeatSurchargeRule.forNewSeat(seatMap, type, row, this.pricingProperties))
                        .isEmergencyExit(spec.isExitRow(row))
                        .hasExtraLegroom(spec.hasExtraLegroom(row, letter))
                        .seatPitch(spec.pitchInches())
                        .seatWidth(spec.widthInches())
                        .build());
            }
        }
        return seats;
    }

    private static String codeOf(final CabinClassType type) {
        return switch (type) {
            case FIRST -> "F";
            case BUSINESS -> "J";
            case PREMIUM_ECONOMY -> "W";
            case ECONOMY -> "Y";
        };
    }

    private static String labelOf(final CabinClassType type) {
        return switch (type) {
            case FIRST -> "Hạng nhất";
            case BUSINESS -> "Thương gia";
            case PREMIUM_ECONOMY -> "Phổ thông đặc biệt";
            case ECONOMY -> "Phổ thông";
        };
    }
}
