package com.nitditto.payload.request;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SeatMapRequest {

    @NotBlank(message = "Seat map name is required")
    private String name;

    @Positive
    @NotNull(message = "Total rows is required")
    private Integer totalRows;

    @Positive
    @NotNull(message = "Left seats per row is required")
    private Integer leftSeatsPerRow;

    @Positive
    @NotNull(message = "Right seats per row is required")
    private Integer rightSeatsPerRow;

    @NotNull(message = "CabinClassId is required")
    private UUID cabinClassId;

    // Quy tắc phụ thu chọn ghế (tuỳ chọn). Bỏ trống hết = giữ phụ thu mặc định theo loại ghế trong cấu hình.
    @PositiveOrZero
    private Double windowSurcharge;

    @PositiveOrZero
    private Double aisleSurcharge;

    // Số hàng đầu tính phụ thu giảm dần: hàng 1 = frontRowSurcharge, hàng cuối của nhóm gần 0.
    @PositiveOrZero
    private Integer frontRows;

    @PositiveOrZero
    private Double frontRowSurcharge;
}
