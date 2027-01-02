package com.nitditto.testsupport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * So schema do Flyway tạo với schema Hibernate sinh từ entity. ddl-auto=validate không thấy thiếu giá trị enum hay
 * index, nên đổi entity mà quên viết migration chỉ bị bắt ở đây.
 */
public final class SchemaParity {

  private static final String SERVER = "jdbc:mysql://localhost:3306/";
  private static final String USER = "root";
  private static final String PASSWORD = "123456";

  private SchemaParity() {
  }

  /** Xoá database để Flyway chạy lại từ đầu, và xoá script cũ vì Hibernate ghi nối vào file. */
  public static void reset(final String database, final String script) {
    try (Connection connection = DriverManager.getConnection(SERVER, USER, PASSWORD);
        Statement statement = connection.createStatement()) {
      statement.execute("drop database if exists " + database);
      Files.deleteIfExists(Path.of(script));
    } catch (final SQLException | IOException ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** Dựng database tham chiếu từ script của Hibernate rồi trả về cột và index của database chỉ định. */
  public static List<String> expected(final String referenceDatabase, final String script)
      throws SQLException, IOException {
    reset(referenceDatabase, "unused");
    try (Connection connection = DriverManager.getConnection(SERVER, USER, PASSWORD);
        Statement statement = connection.createStatement()) {
      statement.execute("create database " + referenceDatabase);
      statement.execute("use " + referenceDatabase);
      for (final String sql : Files.readString(Path.of(script)).split(";\\s*\\R")) {
        if (!sql.isBlank()) {
          statement.execute(sql);
        }
      }
    }
    return describe(referenceDatabase);
  }

  public static List<String> describe(final String database) throws SQLException {
    final List<String> lines = new ArrayList<>();
    try (Connection connection = DriverManager.getConnection(SERVER, USER, PASSWORD);
        Statement statement = connection.createStatement()) {
      for (final String query : List.of(
          "select table_name, column_name, column_type, is_nullable from information_schema.columns "
              + "where table_schema = '%s' and table_name <> 'flyway_schema_history' order by 1, 2",
          "select table_name, index_name, non_unique, concat(seq_in_index, ':', column_name) "
              + "from information_schema.statistics "
              + "where table_schema = '%s' and table_name <> 'flyway_schema_history' order by 1, 2, 4")) {
        try (var rows = statement.executeQuery(query.formatted(database))) {
          while (rows.next()) {
            lines.add(String.join(" ", rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4))
                .toLowerCase(java.util.Locale.ROOT));
          }
        }
      }
    }
    return lines;
  }
}
