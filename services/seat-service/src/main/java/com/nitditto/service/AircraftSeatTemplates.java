package com.nitditto.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.nitditto.enums.CabinClassType;

/**
 * Mẫu sơ đồ ghế theo loại máy bay (cấu hình phổ biến của Vietnam Airlines). Số ghế mỗi khoang lấy theo
 * seatmap.org; bố cục mỗi hàng và vị trí ghế bị bỏ là suy ra để tổng khớp, owner chỉnh lại được sau khi áp.
 * Chữ cột luôn từ A, trái sang phải (xem {@link SeatLayout}).
 */
public final class AircraftSeatTemplates {

    private static final String ECO_3_3 = "3-3";
    private static final String ECO_3_3_3 = "3-3-3";
    private static final String BIZ_2_2 = "2-2";
    private static final String BIZ_1_2_1 = "1-2-1";
    private static final String PREMIUM_2_3_2 = "2-3-2";
    // Chặn vòng lặp khi spec sai (vd. xoá hết ghế của mọi hàng).
    private static final int MAX_ROWS = 200;

    public static final List<AircraftSeatTemplate> ALL = List.of(
            template("A320-200", "Airbus A320-200",
                    cabin(CabinClassType.ECONOMY, ECO_3_3, 1, 180)),
            template("A320NEO", "Airbus A320neo",
                    cabin(CabinClassType.ECONOMY, ECO_3_3, 1, 186)),
            template("A321", "Airbus A321",
                    cabin(CabinClassType.BUSINESS, BIZ_2_2, 1, 16),
                    cabin(CabinClassType.ECONOMY, ECO_3_3, 5, 169)),
            template("A321-200", "Airbus A321-200",
                    cabin(CabinClassType.BUSINESS, BIZ_2_2, 1, 16),
                    cabin(CabinClassType.ECONOMY, ECO_3_3, 5, 162)),
            template("A321NEO", "Airbus A321neo",
                    cabin(CabinClassType.BUSINESS, BIZ_2_2, 1, 8),
                    cabin(CabinClassType.ECONOMY, ECO_3_3, 3, 195)),
            // A350: hàng 13 không có; hàng 28 là hàng thoát hiểm, không có dãy giữa (theo seatmap.org).
            template("A350-900", "Airbus A350-900",
                    cabin(CabinClassType.BUSINESS, BIZ_1_2_1, 1, 29).size(78, 22),
                    cabin(CabinClassType.PREMIUM_ECONOMY, ECO_3_3_3, 10, 45)
                            .skipRow(13).legroom(10, "ACI").size(38, 18),
                    cabin(CabinClassType.ECONOMY, ECO_3_3_3, 16, 231)
                            .removeSeats(28, "DEF").exitRow(28).size(32, 18)),
            template("ATR72-500", "ATR 72-500",
                    cabin(CabinClassType.ECONOMY, "2-2", 1, 72).exitRow(1).size(29, 18)),
            template("B787-10", "Boeing 787-10",
                    cabin(CabinClassType.BUSINESS, BIZ_1_2_1, 1, 24),
                    cabin(CabinClassType.PREMIUM_ECONOMY, PREMIUM_2_3_2, 7, 3),
                    cabin(CabinClassType.ECONOMY, ECO_3_3_3, 8, 340)),
            template("B787-9", "Boeing 787-9",
                    cabin(CabinClassType.BUSINESS, BIZ_1_2_1, 1, 28),
                    cabin(CabinClassType.PREMIUM_ECONOMY, PREMIUM_2_3_2, 8, 35),
                    cabin(CabinClassType.ECONOMY, ECO_3_3_3, 13, 211)));

    private AircraftSeatTemplates() {
    }

    public static Optional<AircraftSeatTemplate> find(final String code) {
        return ALL.stream().filter(t -> t.code().equalsIgnoreCase(code)).findFirst();
    }

    private static AircraftSeatTemplate template(final String code, final String name, final CabinSpec... cabins) {
        return new AircraftSeatTemplate(code, name, List.of(cabins));
    }

    private static CabinSpec cabin(final CabinClassType type, final String layout, final int startRow,
            final int seats) {
        return new CabinSpec(type, layout, startRow, seats);
    }

    public record AircraftSeatTemplate(String code, String name, List<CabinSpec> cabins) {
        public int totalSeats() {
            return this.cabins.stream().mapToInt(CabinSpec::seats).sum();
        }
    }

    /**
     * Một khoang: {@code seats} ghế đặt lần lượt từ hàng {@code startRow}; hàng cuối thiếu ghế thì lấy các chữ đầu
     * (A, B, ...). Các setter chỉ dùng lúc khai báo mẫu ở trên.
     */
    public static final class CabinSpec {
        private final CabinClassType type;
        private final String layout;
        private final int startRow;
        private final int seats;
        private final Set<Integer> skipRows = new HashSet<>();
        private final Map<Integer, String> removed = new HashMap<>();
        private final Set<Integer> exitRows = new HashSet<>();
        private final Map<Integer, String> legroom = new HashMap<>();
        private Integer pitchInches;
        private Integer widthInches;

        private CabinSpec(final CabinClassType type, final String layout, final int startRow, final int seats) {
            this.type = type;
            this.layout = layout;
            this.startRow = startRow;
            this.seats = seats;
        }

        CabinSpec skipRow(final int row) {
            this.skipRows.add(row);
            return this;
        }

        CabinSpec removeSeats(final int row, final String letters) {
            this.removed.put(row, letters);
            return this;
        }

        CabinSpec exitRow(final int row) {
            this.exitRows.add(row);
            return this;
        }

        CabinSpec legroom(final int row, final String letters) {
            this.legroom.put(row, letters);
            return this;
        }

        CabinSpec size(final int pitchInches, final int widthInches) {
            this.pitchInches = pitchInches;
            this.widthInches = widthInches;
            return this;
        }

        public CabinClassType type() {
            return this.type;
        }

        public String layout() {
            return this.layout;
        }

        public int startRow() {
            return this.startRow;
        }

        public int seats() {
            return this.seats;
        }

        public Integer pitchInches() {
            return this.pitchInches;
        }

        public Integer widthInches() {
            return this.widthInches;
        }

        public boolean isExitRow(final int row) {
            return this.exitRows.contains(row);
        }

        /** Hàng thoát hiểm luôn rộng chân; ngoài ra chỉ các ghế được liệt kê. */
        public boolean hasExtraLegroom(final int row, final char letter) {
            return this.exitRows.contains(row) || this.legroom.getOrDefault(row, "").indexOf(letter) >= 0;
        }

        /** Hàng -> các chữ cột có ghế (theo thứ tự trái sang phải), tăng dần theo số hàng. */
        public Map<Integer, String> rows() {
            final String letters = SeatLayout.parse(this.layout).letters();
            final Map<Integer, String> rows = new LinkedHashMap<>();
            int remaining = this.seats;
            for (int row = this.startRow; remaining > 0 && row < this.startRow + MAX_ROWS; row++) {
                if (this.skipRows.contains(row)) {
                    continue;
                }
                final String gone = this.removed.getOrDefault(row, "");
                final StringBuilder present = new StringBuilder();
                for (final char letter : letters.toCharArray()) {
                    if (gone.indexOf(letter) < 0 && present.length() < remaining) {
                        present.append(letter);
                    }
                }
                if (present.length() > 0) {
                    rows.put(row, present.toString());
                    remaining -= present.length();
                }
            }
            return rows;
        }
    }
}
