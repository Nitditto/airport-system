package com.nitditto.payload.request;

import com.nitditto.embeddable.ContactInfo;
import com.nitditto.enums.CabinClassType;
import com.nitditto.enums.PaymentGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Đặt một hành trình nhiều chuyến (khứ hồi, nhiều chặng) và trả một lần cho cả hành trình. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripBookingRequest {

    @Valid
    @NotNull(message = "A trip needs its flights")
    @Size(min = 2, max = 4, message = "A trip has 2 to 4 flights")
    private List<Leg> legs;

    private ContactInfo contactInfo;

    @NotNull(message = "Payment gateway is required")
    private PaymentGateway paymentGateway;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Leg {
        @NotNull(message = "Flight ID is required")
        private UUID flightId;

        @NotNull(message = "Flight Instance ID is required")
        private UUID flightInstanceId;

        @NotNull(message = "Cabin class type is required")
        private CabinClassType cabinClassType;

        @NotNull(message = "Fare ID is required")
        private UUID fareId;

        @Valid
        @NotNull(message = "At least one passenger is required")
        @Size(min = 1, message = "At least one passenger is required")
        private List<PassengerRequest> passengers;

        private List<UUID> ancillaryIds;
        private List<UUID> mealIds;
    }

    /** Mỗi chặng thành một BookingRequest để đi qua đúng các bước kiểm tra của đơn một chuyến. */
    public List<BookingRequest> toBookingRequests() {
        return this.legs.stream().map(leg -> BookingRequest.builder()
                .flightId(leg.getFlightId()).flightInstanceId(leg.getFlightInstanceId())
                .cabinClassType(leg.getCabinClassType()).fareId(leg.getFareId()).passengers(leg.getPassengers())
                .ancillaryIds(leg.getAncillaryIds()).mealIds(leg.getMealIds())
                .contactInfo(this.contactInfo).paymentGateway(this.paymentGateway).build()).toList();
    }
}
