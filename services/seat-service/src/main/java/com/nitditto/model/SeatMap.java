package com.nitditto.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.util.UUID;

import com.nitditto.entity.BaseEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "seat_maps",
        indexes = {
                @Index(name = "idx_seat_map_cabin", columnList = "cabin_class_id"),
                @Index(name = "idx_seat_map_airline", columnList = "airline_id")
})
public class SeatMap extends BaseEntity {

    @Column(nullable = false)
    private String name;

    private int totalRows;

    @Column(nullable = false)
    private int rightSeatsPerRow;

    @Column(nullable = false)
    private int leftSeatsPerRow;

    @Column(name = "airline_id", columnDefinition = "binary(16)", nullable = false)
    private UUID airlineId;

    @Column(name = "cabin_class_id", columnDefinition = "binary(16)", nullable = false, unique = true)
    private UUID cabinClassId;

    // Quy tắc phụ thu chọn ghế; cả bốn null = không khai, dùng phụ thu mặc định theo loại ghế (seat.pricing.*).
    private Double windowSurcharge;

    private Double aisleSurcharge;

    private Integer frontRows;

    private Double frontRowSurcharge;

    // Số ghế mỗi nhóm ngăn bởi lối đi, vd. "3-3-3", "1-2-1"; chữ cột tự sinh từ A, trái sang phải.
    // null = bố cục cũ trái/phải theo leftSeatsPerRow/rightSeatsPerRow.
    @Column(length = 32)
    private String layout;

    // Số hàng đầu tiên của khoang để đánh số liên tục giữa các khoang (thương gia 1-8, phổ thông bắt đầu 10...); null = 1.
    private Integer startRow;

    // Số ghế thực tế (hàng cuối hoặc hàng thoát hiểm có thể thiếu ghế); null = totalRows x (left + right).
    private Integer totalSeats;

}
