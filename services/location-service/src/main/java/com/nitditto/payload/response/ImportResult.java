package com.nitditto.payload.response;

import java.util.List;

/**
 * Kết quả nhập CSV. Có lỗi thì không dòng nào được ghi ({@code created = 0}); {@code line} đếm cả dòng tiêu đề (dòng 1).
 */
public record ImportResult(int rows, int created, List<RowError> errors) {

  public record RowError(int line, String message) {
  }
}
