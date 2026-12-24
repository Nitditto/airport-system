package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** CSV một dòng một bản ghi, phân cách dấu phẩy, ô có thể bọc nháy kép ("" là một dấu nháy). Không hỗ trợ xuống dòng trong ô. */
final class CsvReader {

  /** Một dòng dữ liệu kèm số dòng trong file (tiêu đề là dòng 1). */
  record Row(int line, List<String> cells) {
  }

  private CsvReader() {
  }

  /** Đọc và kiểm tiêu đề đúng {@code header} (không phân biệt hoa thường, thứ tự cố định); bỏ dòng trống. */
  static List<Row> read(final InputStream input, final List<String> header, final int maxRows) {
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
      String first = reader.readLine();
      if (first == null) {
        throw new BusinessException("CSV file is empty");
      }
      // Excel lưu UTF-8 kèm BOM ở đầu file.
      if (first.startsWith("\uFEFF")) {
        first = first.substring(1);
      }
      final List<String> actual = parseLine(first).stream().map(c -> c.trim().toLowerCase(Locale.ROOT)).toList();
      if (!actual.equals(header)) {
        throw new BusinessException("CSV header must be: " + String.join(",", header));
      }
      final List<Row> rows = new ArrayList<>();
      int line = 1;
      for (String text = reader.readLine(); text != null; text = reader.readLine()) {
        line++;
        if (text.isBlank()) {
          continue;
        }
        if (rows.size() == maxRows) {
          throw new BusinessException("CSV file must not have more than " + maxRows + " rows");
        }
        rows.add(new Row(line, parseLine(text).stream().map(String::trim).toList()));
      }
      return rows;
    } catch (final IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  static List<String> parseLine(final String line) {
    final List<String> cells = new ArrayList<>();
    final StringBuilder cell = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      final char c = line.charAt(i);
      if (quoted) {
        if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
          cell.append('"');
          i++;
        } else if (c == '"') {
          quoted = false;
        } else {
          cell.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == ',') {
        cells.add(cell.toString());
        cell.setLength(0);
      } else {
        cell.append(c);
      }
    }
    cells.add(cell.toString());
    return cells;
  }
}
