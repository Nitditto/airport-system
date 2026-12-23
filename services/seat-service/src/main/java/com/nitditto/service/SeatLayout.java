package com.nitditto.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.nitditto.enums.SeatType;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.SeatMap;

/**
 * Bố cục ghế của một hàng: số ghế mỗi nhóm, ngăn nhau bởi lối đi, vd. "3-3-3", "1-2-1", "2-2".
 * Chữ cột đánh liên tiếp từ A, từ trái sang phải xuyên qua các nhóm ("1-2-1" -> A | BC | D), nên mã ghế luôn
 * là số hàng + chữ ("12C"). Thuần tính toán, không IO.
 */
public final class SeatLayout {

    private static final Pattern FORMAT = Pattern.compile("[1-9][0-9]?(-[1-9][0-9]?)*");
    private static final int MAX_SEATS_PER_ROW = 12;
    private static final int MAX_LEGACY_SEATS_PER_ROW = 26;

    private final List<Integer> sizes;
    private final List<String> groups;
    private final String letters;

    private SeatLayout(final List<Integer> sizes) {
        this.sizes = sizes;
        final List<String> groups = new ArrayList<>();
        final StringBuilder all = new StringBuilder();
        for (final int size : sizes) {
            final StringBuilder group = new StringBuilder();
            for (int i = 0; i < size; i++) {
                group.append((char) ('A' + all.length()));
                all.append(group.charAt(i));
            }
            groups.add(group.toString());
        }
        this.groups = groups;
        this.letters = all.toString();
    }

    public static SeatLayout parse(final String layout) {
        if (layout == null || !FORMAT.matcher(layout).matches()) {
            throw new BusinessException("Invalid seat layout: use seats per group separated by '-', e.g. 3-3-3");
        }
        final List<Integer> sizes = new ArrayList<>();
        int total = 0;
        for (final String part : layout.split("-")) {
            sizes.add(Integer.parseInt(part));
            total += Integer.parseInt(part);
        }
        if (total > MAX_SEATS_PER_ROW) {
            throw new BusinessException("Invalid seat layout: at most " + MAX_SEATS_PER_ROW + " seats per row");
        }
        return new SeatLayout(sizes);
    }

    /** Bố cục cũ trái/phải: giống "left-right" (vd. 3 và 3 -> "3-3"). */
    public static SeatLayout ofSides(final int left, final int right) {
        if (left + right > MAX_LEGACY_SEATS_PER_ROW) {
            throw new BusinessException("Seats per row cannot exceed " + MAX_LEGACY_SEATS_PER_ROW);
        }
        return new SeatLayout(right > 0 ? List.of(left, right) : List.of(left));
    }

    public static SeatLayout of(final SeatMap seatMap) {
        return seatMap.getLayout() != null
                ? parse(seatMap.getLayout())
                : ofSides(seatMap.getLeftSeatsPerRow(), seatMap.getRightSeatsPerRow());
    }

    /** Chữ cột theo nhóm, vd. "1-2-1" -> [A, BC, D]. */
    public List<String> groups() {
        return this.groups;
    }

    /** Mọi chữ cột của hàng đầy đủ, từ trái sang phải. */
    public String letters() {
        return this.letters;
    }

    public int perRow() {
        return this.letters.length();
    }

    /** Số ghế nhóm đầu tiên, lưu vào leftSeatsPerRow để API cũ vẫn có số. */
    public int firstGroupSize() {
        return this.sizes.get(0);
    }

    /** Chuỗi lưu vào SeatMap.layout, vd. "3-3-3". */
    public String asText() {
        final List<String> parts = new ArrayList<>();
        for (final int size : this.sizes) {
            parts.add(String.valueOf(size));
        }
        return String.join("-", parts);
    }

    /** Cửa sổ ở hai mép ngoài, lối đi là ghế sát một lối đi, còn lại là giữa; ghế mép ngoài luôn là cửa sổ. */
    public SeatType typeOf(final char letter) {
        if (letter == this.letters.charAt(0) || letter == this.letters.charAt(this.letters.length() - 1)) {
            return SeatType.WINDOW;
        }
        for (int g = 0; g < this.groups.size(); g++) {
            final String group = this.groups.get(g);
            if (group.indexOf(letter) < 0) {
                continue;
            }
            final boolean nextToAisle = (g > 0 && letter == group.charAt(0))
                    || (g < this.groups.size() - 1 && letter == group.charAt(group.length() - 1));
            return nextToAisle ? SeatType.AISLE : SeatType.MIDDLE;
        }
        throw new IllegalArgumentException("Letter " + letter + " is not in layout " + this.letters);
    }
}
