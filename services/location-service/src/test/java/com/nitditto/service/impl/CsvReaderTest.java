package com.nitditto.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.nitditto.exception.BusinessException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvReaderTest {

  private static final List<String> HEADER = List.of("code", "name");

  private static InputStream csv(final String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void parsesQuotedCellsWithCommasAndEscapedQuotes() {
    assertEquals(List.of("HAN", "Nội Bài, Hà Nội", "say \"hi\"", ""),
        CsvReader.parseLine("HAN,\"Nội Bài, Hà Nội\",\"say \"\"hi\"\"\","));
  }

  @Test
  void skipsBomAndBlankLines_andKeepsFileLineNumbers() {
    final List<CsvReader.Row> rows = CsvReader.read(csv("\uFEFFCode, Name\r\nHAN,Hà Nội\r\n\r\nSGN,Sài Gòn\r\n"),
        HEADER, 10);

    assertEquals(2, rows.size());
    assertEquals(2, rows.get(0).line());
    assertEquals(4, rows.get(1).line());
    assertEquals(List.of("SGN", "Sài Gòn"), rows.get(1).cells());
  }

  @Test
  void rejectsWrongHeader_emptyFile_andTooManyRows() {
    assertThrows(BusinessException.class, () -> CsvReader.read(csv("name,code\nHAN,x\n"), HEADER, 10));
    assertThrows(BusinessException.class, () -> CsvReader.read(csv(""), HEADER, 10));
    assertThrows(BusinessException.class, () -> CsvReader.read(csv("code,name\nA,a\nB,b\nC,c\n"), HEADER, 2));
  }
}
